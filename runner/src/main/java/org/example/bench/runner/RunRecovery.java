package org.example.bench.runner;

import org.example.bench.model.Json;
import org.example.bench.model.OptionId;
import org.example.bench.model.OutStore;
import org.example.bench.model.Progress;
import org.example.bench.model.RunConfig;
import org.example.bench.model.RunInfo;
import org.example.bench.model.ScenarioConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What to do when the runner process dies without finishing (out of memory, killed, crashed): it cannot write its own
 * failure, so the parent (the UI) records it. Finds the run, explains why it stopped and how to fix it, marks it
 * CRASHED and stops the mock/server JVMs the dead runner left behind.
 */
public final class RunRecovery {

    private static final Pattern RUN_LINE = Pattern.compile("\\brun (\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}\\S*) ->");
    private static final Pattern HEAP_LINE = Pattern.compile("runner JVM heap limit (\\d+) MB");
    private static final Pattern OOM_THREAD = Pattern.compile("OutOfMemoryError[^\\n]*thread \"([^\"]+)\"");

    private RunRecovery() { }

    /** Id of the last run the log mentions, or null. */
    static String lastRunId(String log) {
        String id = null;
        Matcher m = RUN_LINE.matcher(log);
        while (m.find()) id = m.group(1);
        return id;
    }

    /**
     * Why the runner stopped, how to fix it, and (when known) the memory it had. Never null.
     *
     * @param config the run's configuration, or null when unknown
     * @param exitCode the runner's exit code, or null when unknown
     */
    static String explainRunnerDeath(String log, RunConfig config, Integer exitCode) {
        Matcher heap = HEAP_LINE.matcher(log);
        String heapText = heap.find() ? "its heap limit was " + heap.group(1) + " MB" : "its heap limit was the old fixed 256 MB or unknown";
        long machineMb = org.example.bench.model.Environment.detect(-1).memoryMb();
        if (log.contains("OutOfMemoryError")) {
            Matcher t = OOM_THREAD.matcher(log);
            String thread = t.find() ? t.group(1) : "an internal thread";
            StringBuilder b = new StringBuilder();
            b.append("The runner process (the load generator, not the server under test) ran out of memory in thread \"")
                    .append(thread).append("\" and died, so the run stopped without finishing; ").append(heapText)
                    .append(", machine memory ").append(machineMb).append(" MB. ");
            if (config != null) {
                int maxRate = config.maxRate();
                int timeoutS = Math.max(1, config.server().requestTimeoutMs() / 1000);
                b.append("Why: when the server cannot keep up, every request stays in memory until it is answered or reaches the request timeout ")
                        .append("(").append(timeoutS).append(" s), so up to rate x request timeout = ").append(maxRate).append(" x ")
                        .append(timeoutS).append(" = ").append((long) maxRate * timeoutS).append(" requests can be held at once. ");
                ScenarioConfig worst = config.scenarios().stream().max(java.util.Comparator.comparingInt(ScenarioConfig::maxRate)).orElse(null);
                boolean platform = config.options().stream().anyMatch(o -> o == OptionId.IMPERATIVE_PLATFORM
                        || o == OptionId.COMPLETABLEFUTURE_PLATFORM);
                if (worst != null && worst.mockDelayMs() > 0 && platform) {
                    long capacity = (long) config.server().maxThreads() * 1000 / worst.mockDelayMs();
                    b.append("A platform-thread option with ").append(config.server().maxThreads()).append(" threads and a ")
                            .append(worst.mockDelayMs()).append(" ms mock delay can serve only about ").append(capacity)
                            .append(" req/s, but the scenario asks for ").append(worst.maxRate()).append(" req/s. ");
                }
            }
            b.append("How to fix: raise \"Runner heap\" (server.runnerHeap, default 2g), or lower the rate, or lower the request")
                    .append(" timeout, or raise max threads if the server is the limit.");
            return b.toString();
        }
        String last = lastLine(log);
        return "The runner process stopped without finishing the run" + (exitCode == null ? "" : " (exit code " + exitCode + ")")
                + "; " + heapText + ", machine memory " + machineMb + " MB. "
                + (exitCode != null && exitCode == 137 ? "Exit 137 means it was killed with SIGKILL (by the OS, typically out of memory, or by kill -9). " : "")
                + (last.isEmpty() ? "" : "Last log line: " + last + ". ")
                + "How to fix: read the runner log (out/.ui/runner.log) for the cause.";
    }

    private static String lastLine(String log) {
        String last = "";
        for (String line : log.split("\\R")) if (!line.isBlank()) last = line.strip();
        return last.length() > 300 ? last.substring(0, 300) : last;
    }

    /**
     * Records that the runner died: marks the run CRASHED with the explanation, closes its progress files and stops
     * the child JVMs it left behind. Returns the explanation (also when no run could be found).
     *
     * @param extraProgress the progress file the UI reads (may be null)
     */
    public static String recordCrash(OutStore store, Path runnerLog, Path extraProgress, Integer exitCode) {
        String log = read(runnerLog);
        String runId = lastRunId(log);
        RunInfo info = runId == null ? null : readRun(store, runId);
        String message = explainRunnerDeath(log, info == null ? null : info.config(), exitCode);
        if (info != null && info.status() == RunInfo.Status.RUNNING) mark(store, info, message, extraProgress);
        return message;
    }

    /**
     * Marks runs that say RUNNING although no runner process exists (an earlier crash nobody recorded) as CRASHED.
     * Returns how many were repaired.
     */
    public static int repairStale(OutStore store, Path runnerLog, Path extraProgress) {
        List<RunInfo> running = new ArrayList<>();
        for (String id : store.listRunIds()) {
            RunInfo info = readRun(store, id);
            if (info != null && info.status() == RunInfo.Status.RUNNING) running.add(info);
        }
        if (running.isEmpty() || runnerAlive()) return 0;
        String log = read(runnerLog);
        String logRun = lastRunId(log);
        for (RunInfo info : running) {
            String message = info.id().equals(logRun)
                    ? explainRunnerDeath(log, info.config(), null)
                    : "The runner process is gone and the run never finished (no log of the cause for this run). "
                    + "How to fix: start it again; if it repeats, check out/.ui/runner.log and the Runner heap setting.";
            mark(store, info, message, info.id().equals(logRun) ? extraProgress : null);
        }
        return running.size();
    }

    private static void mark(OutStore store, RunInfo info, String message, Path extraProgress) {
        List<String> problems = new ArrayList<>(info.problems());
        problems.add(message);
        store.writeRun(info.withStatus(RunInfo.Status.CRASHED, Instant.now().toString(), problems));
        closeProgress(store.runDir(info.id()).resolve("progress.json"), message);
        if (extraProgress != null) closeProgress(extraProgress, message);
        killLeftovers(store.runDir(info.id()));
    }

    private static void closeProgress(Path file, String message) {
        try {
            if (!Files.exists(file)) return;
            Progress p = Json.read(file, Progress.class);
            if (p.finished()) return;
            List<Progress.PhaseState> phases = new ArrayList<>();
            for (Progress.PhaseState s : p.phases()) {
                phases.add(switch (s.state()) {
                    case IN_PROGRESS -> new Progress.PhaseState(s.id(), s.label(), Progress.State.FAILED, s.plannedSeconds(),
                            null, 0, s.startedEpochMs(), 0, (System.currentTimeMillis() - s.startedEpochMs()) / 1000.0,
                            "the runner process died: " + message);
                    case NOT_STARTED -> new Progress.PhaseState(s.id(), s.label(), Progress.State.SKIPPED, s.plannedSeconds(),
                            null, 0, 0, 0, 0, null);
                    default -> s;
                });
            }
            Json.write(file, new Progress(p.runId(), Instant.now().toString(), p.runStartedEpochMs(), true, p.monitorInPath(), phases));
        } catch (RuntimeException ignored) {
            // informational only
        }
    }

    /**
     * Stops the mock/server JVMs recorded in {@code <runDir>/children.pids} that are still alive and really are ours
     * (their command line names a benchmark jar). Returns how many were stopped.
     */
    public static int killLeftovers(Path runDir) {
        Path file = runDir.resolve("children.pids");
        if (!Files.exists(file)) return 0;
        Set<Long> alive = new HashSet<>();
        try {
            for (String line : Files.readAllLines(file)) {
                if (line.length() < 2) continue;
                long pid = Long.parseLong(line.substring(1).trim());
                if (line.startsWith("+")) alive.add(pid);
                else alive.remove(pid);
            }
        } catch (IOException | RuntimeException e) {
            return 0;
        }
        int stopped = 0;
        for (long pid : alive) {
            var handle = ProcessHandle.of(pid);
            if (handle.isEmpty() || !handle.get().isAlive()) continue;
            String cmd = handle.get().info().commandLine().orElse("");
            if (cmd.contains("MockMain") || cmd.contains("server-mvc-") || cmd.contains("server-webflux-")) {
                handle.get().descendants().forEach(ProcessHandle::destroyForcibly);
                handle.get().destroyForcibly();
                stopped++;
            }
        }
        return stopped;
    }

    private static boolean runnerAlive() {
        return ProcessHandle.allProcesses().anyMatch(h -> h.isAlive()
                && h.info().command().map(c -> c.endsWith("/java") || c.endsWith("\\java.exe")).orElse(false)
                && h.info().commandLine().orElse("").contains("org.example.bench.runner.RunnerMain"));
    }

    private static RunInfo readRun(OutStore store, String id) {
        try {
            return store.readRun(id);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String read(Path file) {
        try {
            return file == null || !Files.exists(file) ? "" : Files.readString(file);
        } catch (IOException e) {
            return "";
        }
    }
}
