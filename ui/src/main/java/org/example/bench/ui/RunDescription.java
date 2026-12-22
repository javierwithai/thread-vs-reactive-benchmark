package org.example.bench.ui;

import org.example.bench.model.CalibrationResult;
import org.example.bench.model.RunInfo;
import org.example.bench.model.ScenarioConfig;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Text shown for a run: the label in the list and the configuration/environment block. */
final class RunDescription {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    private RunDescription() { }

    /** e.g. "Dec 1, 2026 21:16 - smoke - COMPLETE". */
    static String label(RunInfo run) {
        String when;
        try {
            when = WHEN.format(Instant.parse(run.startedAt()));
        } catch (RuntimeException e) {
            when = run.id();
        }
        return when + " - " + run.config().name() + " - " + run.status() + (run.config().monitorEnabled() ? " [monitor]" : "");
    }

    static String scenario(ScenarioConfig s) {
        if (s.type() == ScenarioConfig.Type.STATIC) {
            return s.name() + ": static " + s.rate() + " req/s for " + s.durationSeconds() + " s, mock delay " + s.mockDelayMs() + " ms";
        }
        return s.name() + ": sweep " + s.startRate() + " to " + s.endRate() + " req/s in steps of " + s.step()
                + ", " + s.stepDurationSeconds() + " s per step, mock delay " + s.mockDelayMs() + " ms";
    }

    static String details(RunInfo run) {
        var c = run.config();
        var s = c.server();
        var u = c.sustainable();
        StringBuilder b = new StringBuilder();
        b.append("Run:           ").append(run.id()).append("  (").append(run.status()).append(")\n");
        b.append("Name:          ").append(c.name()).append('\n');
        b.append("Started/ended: ").append(run.startedAt()).append(" / ").append(run.endedAt() == null ? "-" : run.endedAt()).append('\n');
        if (run.environment() != null) {
            var e = run.environment();
            b.append("Environment:   Java ").append(e.javaVersion()).append(", ").append(e.os()).append(' ').append(e.arch())
                    .append(", ").append(e.cpus()).append(" CPUs, ").append(e.memoryMb()).append(" MB RAM, open files limit ")
                    .append(e.openFilesLimit()).append('\n');
        }
        b.append("Options:       ").append(c.options().stream().map(Object::toString).toList()).append('\n');
        b.append("Repetitions:   ").append(c.repetitions()).append(", warm-up ").append(c.warmupSeconds())
                .append(" s, seed ").append(c.seed()).append(", generator threads ").append(c.generatorThreads()).append('\n');
        b.append("After warm-up: ").append(c.warmupSeconds() <= 0 ? "no warm-up, so no wait"
                : c.settleMaxSeconds() == null ? "not recorded (run made before the wait for an idle server existed)"
                : c.settleMaxSeconds() == 0 ? "no wait for an idle server (settleMaxSeconds 0)"
                : "wait for an idle server (counts unchanged for mock delay + 2 s), at most " + c.settleMaxSeconds() + " s").append('\n');
        b.append("Server:        max threads ").append(s.maxThreads()).append(", client max connections ").append(s.clientMaxConnections())
                .append(", request timeout ").append(s.requestTimeoutMs()).append(" ms, connect timeout ").append(s.connectTimeoutMs()).append(" ms, heap ").append(s.heap())
                .append(", tomcat max connections ").append(s.tomcatMaxConnections())
                .append(", accept count ").append(s.tomcatAcceptCount()).append('\n');
        if (c.monitorEnabled()) {
            b.append("VERIFICATION RUN: monitor server on port ").append(c.monitorPort())
                    .append(" is in the request path (generator -> monitor -> server); latency and CPU are not comparable with runs without it\n");
        }
        b.append("Sustained if:  error rate <= ").append(u.maxErrorRate()).append(", p99 <= mock delay + ").append(u.maxP99OverheadMs())
                .append(" ms, achieved >= ").append(Math.round(u.minAchievedRatio() * 100)).append("% of target\n");
        b.append("Scenarios:\n");
        for (ScenarioConfig sc : c.scenarios()) b.append("  - ").append(scenario(sc)).append('\n');
        if (run.calibrations() != null && !run.calibrations().isEmpty()) {
            b.append("Calibration:\n");
            for (CalibrationResult r : run.calibrations()) {
                b.append("  - ").append(r.ok() ? "OK" : "FAILED").append(": ").append(r.message()).append('\n');
                if (r.detail() != null) r.detail().lines().forEach(line -> b.append("      ").append(line).append('\n'));
            }
        }
        return b.toString();
    }
}
