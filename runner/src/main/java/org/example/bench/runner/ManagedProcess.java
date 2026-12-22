package org.example.bench.runner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** A child JVM whose output goes to a log file; every instance is killed if the runner is cancelled. */
final class ManagedProcess implements AutoCloseable {

    private static final Set<ManagedProcess> ALL = ConcurrentHashMap.newKeySet();
    private static volatile Path pidFile;

    /**
     * Child process ids are appended to this file ("+pid" when started, "-pid" when stopped) so that
     * {@link RunRecovery} can stop leftovers if the runner itself dies without cleaning up.
     */
    static void trackPids(Path file) { pidFile = file; }

    private static synchronized void recordPid(String sign, long pid) {
        Path f = pidFile;
        if (f == null) return;
        try {
            java.nio.file.Files.writeString(f, sign + pid + "\n", java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) {
            // bookkeeping only
        }
    }

    private final String name;
    private final Process process;
    private final Path log;

    private ManagedProcess(String name, Process process, Path log) {
        this.name = name;
        this.process = process;
        this.log = log;
    }

    static ManagedProcess start(String name, List<String> command, Path log) {
        try {
            java.nio.file.Files.createDirectories(log.getParent());
            ProcessBuilder pb = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.to(log.toFile()));
            ManagedProcess mp = new ManagedProcess(name, pb.start(), log);
            ALL.add(mp);
            recordPid("+", mp.process.pid());
            return mp;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot start " + name, e);
        }
    }

    static String javaBinary() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    /**
     * Explains why this process is gone: exit code, the most telling line of its log, the likely cause and
     * what to change. Returns a short note when the process is still alive.
     */
    String explainDeath(String heap, double peakHeapMb, long machineMemoryMb) {
        if (process.isAlive()) return name + " is still running";
        int code = process.exitValue();
        String tail = logTail(60);
        String cause;
        String fix;
        if (tail.contains("java.lang.OutOfMemoryError: Java heap space") || tail.contains("GC overhead limit exceeded")) {
            cause = "it ran out of Java heap (-Xmx" + heap + ")";
            fix = "raise the heap for this process (server.heap / server.mockHeap, e.g. double it), or lower the load";
        } else if (tail.contains("unable to create native thread")) {
            cause = "the OS refused to create another thread (too many platform threads)";
            fix = "lower server.maxThreads, raise the OS thread/process limit (ulimit -u), or leave more memory for thread stacks";
        } else if (tail.contains("Metaspace")) {
            cause = "it ran out of Metaspace";
            fix = "add \"-XX:MaxMetaspaceSize=512m\" to server.jvmArgs";
        } else if (tail.contains("Direct buffer memory")) {
            cause = "it ran out of direct (off-heap) buffer memory, typical for Netty under load";
            fix = "add \"-XX:MaxDirectMemorySize=1g\" to server.jvmArgs or lower the load";
        } else if (tail.contains("Address already in use") || tail.contains("BindException")) {
            cause = "its port is already used by another process, probably a JVM left over from an earlier run";
            fix = "stop the old java processes (pkill -f bench) or change basePort";
        } else if (code == 137) {
            cause = "it was killed with SIGKILL (exit 137): by the OS, typically because the machine ran out of memory, or by someone running kill -9";
            fix = "if it was not a manual kill, reduce server.heap/mockHeap so all JVMs fit in physical memory (" + machineMemoryMb + " MB) and close other applications";
        } else if (code == 143) {
            cause = "it was terminated with SIGTERM (exit 143), someone or something stopped it";
            fix = "check whether another run or a manual kill stopped it";
        } else if (code == 134) {
            cause = "the JVM crashed (exit 134, SIGABRT)";
            fix = "look for an hs_err_pid*.log file in the working directory and in the process log";
        } else {
            cause = "unknown, see the log";
            fix = "read the end of the log";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(" died (exit code ").append(code).append("): ").append(cause).append(". ");
        sb.append("Heap limit ").append(heap);
        if (peakHeapMb > 0) sb.append(", last sampled heap use ").append(Math.round(peakHeapMb)).append(" MB (peak)");
        if (machineMemoryMb > 0) sb.append(", machine memory ").append(machineMemoryMb).append(" MB");
        sb.append(". How to fix: ").append(fix).append(". Log: ").append(log);
        String key = keyLine(tail);
        if (!key.isEmpty()) sb.append(". Last relevant log line: ").append(key);
        return sb.toString();
    }

    private String logTail(int lines) {
        try {
            List<String> all = java.nio.file.Files.readAllLines(log, java.nio.charset.StandardCharsets.UTF_8);
            return String.join("\n", all.subList(Math.max(0, all.size() - lines), all.size()));
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private static String keyLine(String tail) {
        String found = "";
        for (String line : tail.split("\n")) {
            if (line.contains("Exception") || line.contains("Error") || line.contains("Killed")) found = line.strip();
        }
        return found.length() > 300 ? found.substring(0, 300) : found;
    }

    boolean isAlive() { return process.isAlive(); }

    String name() { return name; }

    long pid() { return process.pid(); }

    void stop() {
        ALL.remove(this);
        recordPid("-", process.pid());
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
        try {
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    @Override
    public void close() { stop(); }

    static void killAll() {
        for (ManagedProcess p : List.copyOf(ALL)) {
            p.process.descendants().forEach(ProcessHandle::destroyForcibly);
            p.process.destroyForcibly();
            ALL.remove(p);
        }
    }
}
