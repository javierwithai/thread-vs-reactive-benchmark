package org.example.bench.runner;

import org.HdrHistogram.Histogram;
import org.example.bench.model.Aggregator;
import org.example.bench.model.CalibrationDetail;
import org.example.bench.model.CalibrationResult;
import org.example.bench.model.Environment;
import org.example.bench.model.Json;
import org.example.bench.model.Latency;
import org.example.bench.model.OptionId;
import org.example.bench.model.OptionSummary;
import org.example.bench.model.Plan;
import org.example.bench.model.PlanBuilder;
import org.example.bench.model.OutStore;
import org.example.bench.model.RepetitionResult;
import org.example.bench.model.RequestCounts;
import org.example.bench.model.RunConfig;
import org.example.bench.model.RunInfo;
import org.example.bench.model.ScenarioConfig;
import org.example.bench.model.ServerConfig;
import org.example.bench.model.StepMetrics;
import org.example.bench.model.StepResult;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Runs one execution instance: calibration, then for every scenario and repetition every option in its own fresh
 * JVM (server and mock), writing results under out/&lt;runId&gt;.
 */
public final class BenchmarkRunner {

    private final BenchHome home;
    private final OutStore store;
    private volatile boolean cancelled;

    private RunInfo info;
    private boolean finalized;
    private boolean hadFailure;
    private boolean hadInvalid;
    private volatile ProgressTracker tracker;
    private Path extraProgressFile;

    public BenchmarkRunner(BenchHome home, OutStore store) {
        this.home = home;
        this.store = store;
    }

    /** Also writes the progress file here (the UI reads it); it is always written to the run directory as well. */
    public BenchmarkRunner withProgressFile(Path file) {
        this.extraProgressFile = file;
        return this;
    }

    /** Executes the whole run; returns the final run description (also written to run.json). */
    public RunInfo execute(RunConfig config) {
        List<String> errors = config.validate();
        if (!errors.isEmpty()) throw new IllegalArgumentException("Invalid configuration: " + String.join("; ", errors));

        config = config.withExplicitSettle();
        String runId = store.createRun();
        log("run " + runId + " -> " + store.runDir(runId));
        log("runner JVM heap limit " + Runtime.getRuntime().maxMemory() / (1024 * 1024) + " MB");
        ManagedProcess.trackPids(store.runDir(runId).resolve("children.pids"));
        List<String> problems = new ArrayList<>();
        info = new RunInfo(runId, RunInfo.Status.RUNNING, Instant.now().toString(), null, config,
                Environment.detect(Preflight.openFilesLimit()), new ArrayList<>(), problems);
        Json.write(store.runDir(runId).resolve("config.json"), config);
        persist();

        Preflight.Result pre = Preflight.check(config);
        problems.addAll(pre.warnings());
        pre.warnings().forEach(w -> log("WARNING: " + w));
        if (!pre.errors().isEmpty()) {
            hadFailure = true;
            problems.addAll(pre.errors());
            pre.errors().forEach(e -> log("run aborted: " + e));
            finish(RunInfo.Status.PARTIAL);
            return info;
        }
        Plan plan = PlanBuilder.build(config);
        Json.write(store.runDir(runId).resolve("plan.json"), plan);
        List<Path> progressFiles = new ArrayList<>(List.of(store.runDir(runId).resolve("progress.json")));
        if (extraProgressFile != null) progressFiles.add(extraProgressFile);
        tracker = new ProgressTracker(plan, runId, progressFiles);
        tracker.start("preparation");
        tracker.finish("preparation", null);
        persist();

        Thread hook = new Thread(() -> {
            cancelled = true;
            ManagedProcess.killAll();
            finish(RunInfo.Status.CANCELLED);
        }, "runner-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
        keepAwake();
        try {
            calibrate(config);
            runScenarios(config);
            if (!cancelled) {
                tracker.start("summary");
                tracker.finish("summary", null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelled = true;
        } catch (RuntimeException e) {
            hadFailure = true;
            synchronized (this) { info.problems().add("run aborted: " + e); }
            log("run aborted: " + e);
        } catch (OutOfMemoryError e) {
            hadFailure = true;
            String msg = RunRecovery.explainRunnerDeath("OutOfMemoryError in thread \"" + Thread.currentThread().getName() + "\"\nrunner JVM heap limit "
                    + Runtime.getRuntime().maxMemory() / (1024 * 1024) + " MB", config, null);
            synchronized (this) { info.problems().add(msg); }
            log("run aborted: " + msg);
        }
        RunInfo.Status status = cancelled ? RunInfo.Status.CANCELLED
                : hadFailure ? RunInfo.Status.PARTIAL
                : hadInvalid ? RunInfo.Status.INVALID : RunInfo.Status.COMPLETE;
        finish(status);
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException ignored) {
            // already shutting down
        }
        return info;
    }

    // ---------------------------------------------------------------- calibration

    private void calibrate(RunConfig config) throws InterruptedException {
        for (int delay : new TreeSet<>(config.scenarios().stream().map(ScenarioConfig::mockDelayMs).toList())) {
            if (cancelled) return;
            int rate = config.scenarios().stream().filter(s -> s.mockDelayMs() == delay)
                    .mapToInt(ScenarioConfig::maxRate).max().orElse(0);
            tracker.start(PlanBuilder.calibrationId(delay));
            log("calibration: generator -> mock directly, " + rate + " req/s, mock delay " + delay + " ms");
            CalibrationResult result;
            Path mockLog = store.runDir(info.id()).resolve("logs").resolve("calibration-" + delay + "ms-mock.log");
            try (ManagedProcess mock = startMock(config, delay, mockLog, "-Xlog:gc");
                 LoadGenerator gen = new LoadGenerator(URI.create("http://127.0.0.1:" + config.mockPort() + "/mock"),
                         config.generatorThreads(), Duration.ofMillis(config.server().requestTimeoutMs()),
                         Duration.ofMillis(config.server().connectTimeoutMs()), LoadGenerator.DEFAULT_REJECTED_STATUSES)) {
                waitForMock(config, mock);
                tracker.sub(PlanBuilder.calibrationId(delay), PlanBuilder.SUB_WARMUP, config.calibrationWarmupSeconds());
                gen.run(List.of(new ScenarioConfig.Step(rate, config.calibrationWarmupSeconds())), () -> cancelled);
                tracker.sub(PlanBuilder.calibrationId(delay), PlanBuilder.SUB_MEASURE, config.calibrationSeconds() + PlanBuilder.DRAIN_SECONDS);
                CalibrationProbe probe = new CalibrationProbe(mock.pid(), mockLog);
                // one step per second, so that slowness can be located in time
                List<LoadGenerator.StepStats> seconds = gen.run(
                        Collections.nCopies(config.calibrationSeconds(), new ScenarioConfig.Step(rate, 1)), () -> cancelled);
                result = evaluateCalibration(config, delay, rate, seconds, probe.finish());
            }
            log("calibration " + (result.ok() ? "ok" : "FAILED") + ": " + result.message());
            result.detail().lines().forEach(line -> log("  " + line));
            if (result.ok()) tracker.finish(PlanBuilder.calibrationId(delay), result.message());
            else tracker.fail(PlanBuilder.calibrationId(delay), result.message());
            synchronized (this) {
                info.calibrations().add(result);
                if (!result.ok()) {
                    hadInvalid = true;
                    info.problems().add("calibration failed for mock delay " + delay + " ms: " + result.message());
                }
            }
            persist();
        }
    }

    private static CalibrationResult evaluateCalibration(RunConfig c, int delay, int rate, List<LoadGenerator.StepStats> seconds,
                                                         CalibrationProbe.Observed seen) {
        Histogram h = Latency.newHistogram();
        List<Double> p99BySecond = new ArrayList<>();
        long ok = 0;
        long errors = 0;
        long rejected = 0;
        long connectTimeouts = 0;
        long toolErrors = 0;
        double maxLag = 0;
        for (LoadGenerator.StepStats st : seconds) {
            Histogram one = st.histogram();
            h.add(one);
            p99BySecond.add(one.getTotalCount() == 0 ? 0 : Latency.ms(one, 99));
            ok += st.ok.sum();
            errors += st.errors();
            rejected += st.rejected.sum();
            connectTimeouts += st.connectTimeouts.sum();
            toolErrors += st.toolErrors.sum();
            maxLag = Math.max(maxLag, st.maxLagMs());
        }
        boolean has = h.getTotalCount() > 0;
        double achieved = (double) ok / seconds.size();
        double p99 = has ? Latency.ms(h, 99) : 0;
        double limit = delay + c.sustainable().maxP99OverheadMs();
        double over = has ? 100.0 * (h.getTotalCount() - h.getCountBetweenValues(0, (long) (limit * 1000))) / h.getTotalCount() : 0;
        CalibrationDetail detail = new CalibrationDetail(c.calibrationWarmupSeconds(), seconds.size(),
                has ? Latency.ms(h, 50) : 0, has ? Latency.ms(h, 95) : 0, has ? h.getMaxValue() / 1000.0 : 0,
                has ? h.getMean() / 1000.0 : 0, Math.max(0, over), p99BySecond, seen.machineCpuPercent(),
                seen.generatorCpuCores(), seen.mockCpuCores(), seen.generatorGcMs(), seen.mockGcTotalMs(),
                seen.mockGcMaxPauseMs(), seen.loadAverage());
        List<String> why = new ArrayList<>();
        if (errors > 0) why.add(errors + " errors (request timeouts, HTTP or other)");
        if (connectTimeouts > 0) why.add(connectTimeouts + " connect timeouts");
        if (rejected > 0) why.add(rejected + " requests rejected by the mock");
        if (toolErrors > 0) why.add(toolErrors + " tool errors (runner out of open files or local ports)");
        if (achieved < c.sustainable().minAchievedRatio() * rate) why.add("achieved only " + Math.round(achieved) + " req/s");
        if (p99 > limit) why.add("p99 " + Math.round(p99) + " ms is far above the mock delay (limit " + Math.round(limit) + " ms)");
        if (maxLag > c.maxScheduleLagMs()) why.add("generator lag " + Math.round(maxLag) + " ms");
        boolean passed = why.isEmpty();
        String msg = passed ? "mock and generator sustain " + rate + " req/s (p99 " + Math.round(p99) + " ms)"
                : "tooling limit reached at " + rate + " req/s: " + String.join(", ", why)
                        + (p99 > limit ? ". Likely cause: " + detail.likelyCause(p99, limit) : "");
        return new CalibrationResult(rate, delay, achieved, p99, maxLag, errors, passed, msg, detail);
    }

    // ---------------------------------------------------------------- scenarios

    private void runScenarios(RunConfig config) throws InterruptedException {
        for (int si = 0; si < config.scenarios().size() && !cancelled; si++) {
            ScenarioConfig sc = config.scenarios().get(si);
            java.util.Map<OptionId, List<RepetitionResult>> results = new java.util.EnumMap<>(OptionId.class);
            for (int rep = 1; rep <= config.repetitions() && !cancelled; rep++) {
                List<OptionId> order = PlanBuilder.optionOrder(config, si, rep);
                for (OptionId option : order) {
                    if (cancelled) break;
                    String phaseId = PlanBuilder.runId(sc.name(), rep, option);
                    tracker.start(phaseId);
                    log("scenario " + sc.name() + " repetition " + rep + "/" + config.repetitions() + " option " + option);
                    try {
                        RepetitionResult r = runOption(config, sc, option, rep, phaseId);
                        Json.write(store.repetitionFile(info.id(), sc.name(), option, rep), r);
                        results.computeIfAbsent(option, k -> new ArrayList<>()).add(r);
                        if (!r.valid()) hadInvalid = true;
                        tracker.finish(phaseId, r.valid() ? null : "INVALID: " + String.join("; ", r.problems()));
                    } catch (InterruptedException e) {
                        throw e;
                    } catch (Exception e) {
                        if (cancelled) break;
                        tracker.fail(phaseId, String.valueOf(e.getMessage()));
                        hadFailure = true;
                        String msg = sc.name() + "/" + option + " repetition " + rep + " failed: " + e;
                        log(msg);
                        synchronized (this) { info.problems().add(msg); }
                    }
                    persist();
                }
            }
            for (var entry : results.entrySet()) {
                OptionSummary summary = Aggregator.summarize(entry.getKey(), sc, entry.getValue(),
                        config.repetitions(), config.sustainable());
                store.writeSummary(info.id(), summary);
            }
        }
    }

    private RepetitionResult runOption(RunConfig config, ScenarioConfig sc, OptionId option, int rep, String phaseId) throws Exception {
        Path logDir = store.optionDir(info.id(), sc.name(), option).resolve("logs");
        StatsClient stats = new StatsClient(config.statsPort(), config.mockCountPort());
        List<ScenarioConfig.Step> steps = sc.steps();
        MonitorClient monitor = config.monitorEnabled() ? new MonitorClient(config.monitorPort()) : null;
        double measureSeconds = steps.stream().mapToDouble(ScenarioConfig.Step::durationSeconds).sum();
        tracker.sub(phaseId, PlanBuilder.SUB_START, PlanBuilder.START_SECONDS);
        try (ManagedProcess mock = startMock(config, sc.mockDelayMs(), logDir.resolve("rep-" + rep + "-mock.log"));
             ManagedProcess server = startServer(config, option, logDir.resolve("rep-" + rep + "-server.log"));
             LoadGenerator gen = new LoadGenerator(URI.create("http://127.0.0.1:" + config.generatorTargetPort() + "/forward"),
                     config.generatorThreads(), Duration.ofMillis(config.server().requestTimeoutMs()),
                     Duration.ofMillis(config.server().connectTimeoutMs()), rejectedStatuses(config))) {
            waitForMock(config, mock);
            waitForServer(config, stats, server);
            long mockBase = stats.mockCount();
            MonitorClient.Snapshot monitorBase = monitor == null ? null : monitor.snapshot();
            if (monitor != null && monitorBase == null) throw new IllegalStateException("the monitor server stopped answering on port " + config.monitorPort());

            RequestCounts warmup = RequestCounts.NONE;
            if (config.warmupSeconds() > 0) {
                tracker.sub(phaseId, PlanBuilder.SUB_WARMUP, config.warmupSeconds());
                warmup = counts(gen.run(List.of(new ScenarioConfig.Step(steps.get(0).rate(), config.warmupSeconds())), () -> cancelled || !server.isAlive()));
                if (!cancelled && !server.isAlive()) throw new IllegalStateException("server died during warm-up: " + explain(config, server, true, sampleHeap(stats)));
            }
            Settled settled = new Settled(0, null);
            if (config.settleLimitSeconds() > 0 && !cancelled) {
                tracker.sub(phaseId, PlanBuilder.SUB_SETTLE, PlanBuilder.plannedSettle(config, sc));
                settled = settle(config, sc, stats, server, mock);
            }
            tracker.sub(phaseId, PlanBuilder.SUB_MEASURE, measureSeconds + PlanBuilder.DRAIN_SECONDS);
            long wallStart = System.currentTimeMillis() + 200;
            long measureStartNanos = System.nanoTime();
            long measuredNanos = 0;
            List<LoadGenerator.StepStats> measured;
            ResourceSampler sampler = new ResourceSampler(stats);
            try {
                measured = gen.run(steps, () -> cancelled || !server.isAlive());
                measuredNanos = System.nanoTime() - measureStartNanos;
                Thread.sleep(700);
            } finally {
                sampler.close();
            }
            long wallEnd = wallStart + (long) (measureSeconds * 1000);
            double measuredWallSeconds = measuredNanos / 1e9;
            StatsClient.Snapshot end = stats.snapshot();
            MonitorClient.Snapshot monitorEnd = monitor == null ? null : monitor.snapshot();
            long mockEnd = stats.mockCount();
            if (!cancelled && !server.isAlive()) {
                throw new IllegalStateException("server died during the measured run: " + explain(config, server, true, sampler.peakHeapMb()));
            }
            if (!cancelled && !mock.isAlive()) {
                throw new IllegalStateException("mock died during the measured run: " + explain(config, mock, false, 0));
            }

            tracker.sub(phaseId, PlanBuilder.SUB_STOP, PlanBuilder.STOP_SECONDS);
            List<String> problems = new ArrayList<>();
            boolean valid = true;
            long totalSent = gen.totalSent();
            long serverReceived = end == null ? -1 : end.received();
            long mockReceived = (mockEnd < 0 || mockBase < 0) ? -1 : mockEnd - mockBase;

            List<StepResult> results = new ArrayList<>();
            for (LoadGenerator.StepStats st : measured) {
                ResourceSampler.Usage u = sampler.usage(st.startNanos, st.endNanos);
                Histogram h = st.histogram();
                boolean has = h.getTotalCount() > 0;
                double achieved = (double) st.ok.sum() / st.durationSeconds;
                long sent = st.sent.sum();
                double errorRate = sent == 0 ? 0 : (double) st.errors() / sent;
                if (st.toolErrors.sum() > 0) {
                    valid = false;
                    problems.add("INVALID: " + st.rate + " req/s: " + st.toolErrors.sum() + " tool errors: the load generator itself hit a limit"
                            + " of this machine (" + gen.toolErrorSample() + "), so these requests say nothing about the server."
                            + " How to fix: raise the open files limit before starting (ulimit -n 65536), lower the rate, the connect or"
                            + " request timeout, or tomcatMaxConnections / tomcatAcceptCount.");
                }
                StepMetrics m = new StepMetrics(st.rate, achieved, achieved, achieved, sent, st.ok.sum(),
                        st.requestTimeouts.sum(), st.httpErrors.sum(), st.otherErrors.sum(), errorRate,
                        has ? Latency.ms(h, 50) : 0, has ? Latency.ms(h, 95) : 0, has ? Latency.ms(h, 99) : 0,
                        has ? h.getMaxValue() / 1000.0 : 0, has ? h.getMean() / 1000.0 : 0, st.maxLagMs(),
                        u.cpuCores(), u.heapAvgMb(), u.heapMaxMb(), u.threadsAvg(), u.threadsMax(), u.gcCount(), u.gcTimeMs(),
                        st.rejected.sum(), st.connectTimeouts.sum(), st.connectionRefused.sum(), st.toolErrors.sum());
                results.add(new StepResult(st.rate, st.durationSeconds, m, has ? Latency.encode(h) : ""));
                if (st.maxLagMs() > config.maxScheduleLagMs()) {
                    valid = false;
                    problems.add("INVALID: load generator fell behind its schedule by " + Math.round(st.maxLagMs())
                            + " ms at " + st.rate + " req/s (limit " + config.maxScheduleLagMs() + " ms)");
                }
                if (st.connectTimeouts.sum() > 0) {
                    problems.add(st.rate + " req/s: " + st.connectTimeouts.sum() + " connect timeouts (not connected within the "
                            + config.server().connectTimeoutMs() + " ms connect timeout): the server's connection limit and accept queue"
                            + " were full. To reduce them: lower the rate, raise max threads, or raise tomcatMaxConnections /"
                            + " tomcatAcceptCount.");
                }
                if (st.rejected.sum() > 0) {
                    problems.add(st.rate + " req/s: " + st.rejected.sum() + " requests rejected: " + st.connectionRefused.sum()
                            + " connection refused and " + (st.rejected.sum() - st.connectionRefused.sum()) + " answered 503/429");
                }
                if (st.errors() > 0) {
                    problems.add(st.rate + " req/s: " + st.errors() + " errors (request timeouts " + st.requestTimeouts.sum()
                            + ", HTTP " + st.httpErrors.sum() + ", other " + st.otherErrors.sum() + ")");
                }
                if (achieved < config.sustainable().minAchievedRatio() * st.rate) {
                    problems.add(st.rate + " req/s: missed target rate, achieved " + Math.round(achieved) + " req/s");
                }
            }
            if (settled.warning() != null) problems.add(settled.warning());
            RequestCounts measuredCounts = counts(measured);
            RequestCounts all = warmup.plus(measuredCounts);
            String warning = CountCheck.warmupWarning(warmup);
            if (warning != null) problems.add(warning);
            if (all.notOk() > 0 && serverReceived >= 0 && serverReceived < totalSent - CountCheck.tolerance(totalSent)) {
                problems.add("server received " + serverReceived + " requests; generator " + CountCheck.sentText(warmup, measuredCounts)
                        + " (failed over both: " + all.failures() + ")");
            }
            long monitorRequests = -1;
            double monitorAvg = -1;
            double monitorPeak = -1;
            if (monitor != null) {
                if (monitorEnd == null) {
                    valid = false;
                    problems.add("INVALID: the monitor server did not answer at the end of the run");
                } else {
                    monitorRequests = monitorEnd.count() - monitorBase.count();
                    double[] w = monitorEnd.window(wallStart, wallEnd);
                    monitorAvg = w[0];
                    monitorPeak = w[1];
                    long monitorErrors = monitorEnd.errors() - monitorBase.errors();
                    if (monitorErrors > 0) {
                        problems.add("the monitor could not reach the server for " + monitorErrors + " requests (502/504)");
                    }
                }
            }
            if (!cancelled) {   // a cancelled run leaves requests unfinished
                List<String> unexplained = CountCheck.unexplained(warmup, measuredCounts, serverReceived, mockReceived, monitorRequests);
                if (!unexplained.isEmpty()) {
                    valid = false;
                    problems.addAll(unexplained);
                }
            }
            double heapLimit = end != null && end.heapMaxBytes() > 0 ? end.heapMaxBytes() / (1024.0 * 1024.0)
                    : ServerConfig.toMb(config.server().heap());
            return new RepetitionResult(rep, valid, problems, totalSent, serverReceived, mockReceived,
                    sampler.peakHeapMb(), results, heapLimit, monitorRequests, monitorAvg, monitorPeak, measuredWallSeconds, warmup, settled.seconds());
        }
    }

    private record Settled(double seconds, String warning) { }

    /** Waits until the server has nothing left to do from the warm-up, at most the configured limit. */
    private Settled settle(RunConfig config, ScenarioConfig sc, StatsClient stats, ManagedProcess server, ManagedProcess mock)
            throws InterruptedException {
        double window = RunConfig.idleWindowSeconds(sc.mockDelayMs());
        int limit = config.settleLimitSeconds();
        IdleRule rule = new IdleRule(window);
        long start = System.nanoTime();
        while (!cancelled) {
            StatsClient.Snapshot s = stats.snapshot();
            long mockCount = stats.mockCount();
            double waited = (System.nanoTime() - start) / 1e9;
            if (!server.isAlive()) throw new IllegalStateException("server died after warm-up: " + explain(config, server, true, sampleHeap(stats)));
            if (!mock.isAlive()) throw new IllegalStateException("mock died after warm-up: " + explain(config, mock, false, 0));
            if (rule.idle(waited, s == null ? -1 : s.received(), mockCount)) {
                log("  server idle after warm-up: waited " + Math.round(waited) + " s");
                return new Settled(waited, null);
            }
            String warning = IdleRule.giveUp(waited, limit);
            if (warning != null) {
                log("  " + warning);
                return new Settled(waited, warning);
            }
            Thread.sleep(Math.max(1, Math.min(1000, Math.round((limit - waited) * 1000))));
        }
        return new Settled((System.nanoTime() - start) / 1e9, null);
    }

    private static RequestCounts counts(List<LoadGenerator.StepStats> steps) {
        RequestCounts total = RequestCounts.NONE;
        for (LoadGenerator.StepStats st : steps) {
            total = total.plus(new RequestCounts(st.sent.sum(), st.ok.sum(), st.connectTimeouts.sum(), st.requestTimeouts.sum(),
                    st.connectionRefused.sum(), st.rejected.sum() - st.connectionRefused.sum(), st.httpErrors.sum(),
                    st.otherErrors.sum(), st.toolErrors.sum()));
        }
        return total;
    }

    // ---------------------------------------------------------------- processes

    private ManagedProcess startMock(RunConfig config, int delayMs, Path logFile, String... extraJvmArgs) {
        List<String> cmd = new ArrayList<>(List.of(ManagedProcess.javaBinary(), "-Xms" + halve(config.server().mockHeap()), "-Xmx" + config.server().mockHeap(),
                "-XX:+ExitOnOutOfMemoryError", "--enable-native-access=ALL-UNNAMED", "-cp", home.mockClasspath(), "org.example.bench.mock.MockMain",
                String.valueOf(config.mockPort()), String.valueOf(delayMs), String.valueOf(config.mockCountPort())));
        cmd.addAll(1, List.of(extraJvmArgs));
        return ManagedProcess.start("mock", cmd, logFile);
    }

    private ManagedProcess startServer(RunConfig config, OptionId option, Path logFile) {
        var s = config.server();
        List<String> cmd = new ArrayList<>(List.of(ManagedProcess.javaBinary(), "-Xms" + s.heap(), "-Xmx" + s.heap(),
                "-XX:+ExitOnOutOfMemoryError", "--enable-native-access=ALL-UNNAMED"));
        cmd.addAll(s.jvmArgs());
        cmd.addAll(List.of("-jar", home.serverJar(option.isWebFlux()).toString(),
                "--bench.option=" + option.propertyValue(),
                "--bench.mock-url=http://127.0.0.1:" + config.mockPort() + "/mock",
                "--bench.max-threads=" + s.maxThreads(),
                "--bench.request-timeout-ms=" + s.requestTimeoutMs(),
                "--bench.client-max-connections=" + s.clientMaxConnections(),
                "--bench.tomcat-max-connections=" + s.tomcatMaxConnections(),
                "--bench.tomcat-accept-count=" + s.tomcatAcceptCount(),
                "--bench.stats-port=" + config.statsPort(),
                "--server.port=" + config.serverPort()));
        return ManagedProcess.start("server-" + option.propertyValue(), cmd, logFile);
    }

    /** Half of a size like 1g, in the same unit family (1g -> 512m), never below 1m. */
    private static String halve(String size) {
        long n = Long.parseLong(size.substring(0, size.length() - 1));
        char unit = Character.toLowerCase(size.charAt(size.length() - 1));
        long bytes = n * switch (unit) { case 'k' -> 1024L; case 'm' -> 1024L * 1024; default -> 1024L * 1024 * 1024; };
        return Math.max(1, bytes / 2 / (1024 * 1024)) + "m";
    }

    private String explain(RunConfig config, ManagedProcess p, boolean isServer, double peakHeapMb) {
        String heap = isServer ? config.server().heap() : config.server().mockHeap();
        return p.explainDeath(heap, peakHeapMb, info.environment().memoryMb());
    }

    private static double sampleHeap(StatsClient stats) {
        StatsClient.Snapshot s = stats.snapshot();
        return s == null ? 0 : s.heapUsedBytes() / (1024.0 * 1024.0);
    }

    /** With the monitor in the path, a refused connection to the server shows up as the monitor's 502. */
    private static java.util.Set<Integer> rejectedStatuses(RunConfig config) {
        if (!config.monitorEnabled()) return LoadGenerator.DEFAULT_REJECTED_STATUSES;
        java.util.Set<Integer> s = new java.util.HashSet<>(LoadGenerator.DEFAULT_REJECTED_STATUSES);
        s.add(502);
        return s;
    }

    private void waitForMock(RunConfig config, ManagedProcess mock) throws InterruptedException {
        StatsClient c = new StatsClient(config.statsPort(), config.mockCountPort());
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        while (System.nanoTime() < deadline) {
            if (!mock.isAlive()) throw new IllegalStateException("startup failed: " + explain(config, mock, false, 0));
            if (c.mockCount() >= 0) return;
            Thread.sleep(250);
        }
        throw new IllegalStateException("mock did not become ready in 90 s");
    }

    private void waitForServer(RunConfig config, StatsClient stats, ManagedProcess server) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        while (System.nanoTime() < deadline) {
            if (!server.isAlive()) throw new IllegalStateException("startup failed: " + explain(config, server, true, 0));
            StatsClient.Snapshot s = stats.snapshot();
            if (s != null && s.ready()) return;
            Thread.sleep(250);
        }
        throw new IllegalStateException(server.name() + " did not become ready in 90 s");
    }

    // ---------------------------------------------------------------- bookkeeping

    private synchronized void persist() {
        if (!finalized) store.writeRun(info);
    }

    private synchronized void finish(RunInfo.Status status) {
        if (finalized) return;
        finalized = true;
        ProgressTracker t = tracker;
        if (t != null) t.close();
        info = info.withStatus(status, Instant.now().toString(), info.problems());
        store.writeRun(info);
        log("run " + info.id() + " finished with status " + status);
    }

    private static void keepAwake() {
        try {
            new ProcessBuilder("caffeinate", "-i", "-m", "-w", String.valueOf(ProcessHandle.current().pid()))
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (Exception ignored) {
            // not on macOS: nothing to do
        }
    }

    private static void log(String msg) {
        System.out.println(java.time.LocalTime.now().withNano(0) + " " + msg);
        System.out.flush();
    }
}
