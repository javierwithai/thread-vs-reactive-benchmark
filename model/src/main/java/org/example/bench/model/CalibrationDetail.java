package org.example.bench.model;

import java.util.List;
import java.util.Locale;

/** What else was observed during the measured part of a calibration, to tell where extra latency comes from. */
public record CalibrationDetail(
        int warmupSeconds,
        int measuredSeconds,
        double p50Ms,
        double p95Ms,
        double maxMs,
        double meanMs,
        double overLimitPercent,       // successful requests slower than mock delay + allowed p99 overhead
        List<Double> p99BySecondMs,    // p99 of the requests sent in each measured second
        double machineCpuPercent,      // CPU use of the whole machine, -1 if unknown
        double generatorCpuCores,      // runner process (the load generator), -1 if unknown
        double mockCpuCores,           // mock process, -1 if unknown
        double generatorGcMs,          // total GC time of the runner
        double mockGcTotalMs,          // total GC pause time of the mock
        double mockGcMaxPauseMs,
        double loadAverage) {          // 1 minute system load average at the end, -1 if unknown

    public CalibrationDetail {
        p99BySecondMs = p99BySecondMs == null ? List.of() : List.copyOf(p99BySecondMs);
    }

    /**
     * The most likely reason for slow requests, judged from the recorded data. A hint, not a proof.
     *
     * @param limitMs the highest p99 calibration accepts (mock delay + allowed overhead)
     */
    public String likelyCause(double p99Ms, double limitMs) {
        int slow = 0;
        int lastSlow = -1;
        for (int i = 0; i < p99BySecondMs.size(); i++) {
            if (p99BySecondMs.get(i) > limitMs) {
                slow++;
                lastSlow = i;
            }
        }
        if (slow > 0 && lastSlow < Math.max(1, p99BySecondMs.size() / 3)) {
            return "slow seconds only at the start (" + slow + " of " + p99BySecondMs.size() + "): the mock or generator were"
                    + " still warming up; raise calibrationWarmupSeconds";
        }
        double excess = p99Ms - limitMs;
        if (machineCpuPercent >= 85) {
            return String.format(Locale.ROOT, "the machine's CPU was %.0f%% busy: close other applications or lower the rate", machineCpuPercent);
        }
        if (mockGcMaxPauseMs >= Math.max(100, excess)) {
            return String.format(Locale.ROOT, "the mock paused up to %.0f ms for garbage collection: raise server.mockHeap", mockGcMaxPauseMs);
        }
        if (measuredSeconds > 0 && generatorGcMs >= measuredSeconds * 100.0) {
            return String.format(Locale.ROOT, "the load generator spent %.0f ms in garbage collection: raise server.runnerHeap", generatorGcMs);
        }
        return "not explained by warm-up, machine CPU or garbage collection (" + slow + " of " + p99BySecondMs.size()
                + " seconds slow); network retries or short bursts from other applications are possible";
    }

    /** Readable lines for the log and the results screen. */
    public List<String> lines() {
        StringBuilder seconds = new StringBuilder();
        for (Double d : p99BySecondMs) seconds.append(seconds.length() == 0 ? "" : " ").append(Math.round(d));
        return List.of(
                String.format(Locale.ROOT, "warm-up %d s, measured %d s; latency ms: p50 %.0f, p95 %.0f, max %.0f, mean %.0f; %.2f%% over the limit",
                        warmupSeconds, measuredSeconds, p50Ms, p95Ms, maxMs, meanMs, overLimitPercent),
                "p99 ms by second: " + seconds,
                String.format(Locale.ROOT, "CPU: machine %s, generator %s cores, mock %s cores, load average %s",
                        machineCpuPercent < 0 ? "?" : Math.round(machineCpuPercent) + "%", cores(generatorCpuCores), cores(mockCpuCores),
                        loadAverage < 0 ? "?" : String.format(Locale.ROOT, "%.1f", loadAverage)),
                String.format(Locale.ROOT, "garbage collection: generator %.0f ms in total, mock %.0f ms in total (longest pause %.0f ms)",
                        generatorGcMs, mockGcTotalMs, mockGcMaxPauseMs));
    }

    private static String cores(double c) {
        return c < 0 ? "?" : String.format(Locale.ROOT, "%.1f", c);
    }
}
