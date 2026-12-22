package org.example.bench.runner;

import com.sun.management.OperatingSystemMXBean;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Observes CPU and garbage collection around the measured part of a calibration. It only reads counters before and
 * after (plus the mock's GC log), so it adds no load while measuring.
 */
final class CalibrationProbe {

    private static final Pattern PAUSE = Pattern.compile("\\[gc[^\\]]*\\].*Pause.*?(\\d+(?:[.,]\\d+)?)ms");

    record Observed(double machineCpuPercent, double generatorCpuCores, double mockCpuCores, double generatorGcMs,
                    double mockGcTotalMs, double mockGcMaxPauseMs, double loadAverage) { }

    private final OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private final long mockPid;
    private final Path mockLog;
    private final long startNanos;
    private final long runnerCpu;
    private final Duration mockCpu;
    private final long runnerGc;
    private final long logOffset;

    CalibrationProbe(long mockPid, Path mockLog) {
        this.mockPid = mockPid;
        this.mockLog = mockLog;
        os.getCpuLoad(); // starts the interval that finish() reads
        this.runnerCpu = os.getProcessCpuTime();
        this.mockCpu = cpuOf(mockPid);
        this.runnerGc = gcMillis();
        this.logOffset = size(mockLog);
        this.startNanos = System.nanoTime();
    }

    Observed finish() {
        double wall = System.nanoTime() - startNanos;
        double machine = os.getCpuLoad();
        long runnerNow = os.getProcessCpuTime();
        Duration mockNow = cpuOf(mockPid);
        double total = 0;
        double max = 0;
        for (String line : tail(mockLog, logOffset).split("\\R")) {
            double ms = pauseMs(line);
            total += ms;
            max = Math.max(max, ms);
        }
        return new Observed(machine < 0 ? -1 : machine * 100,
                runnerCpu < 0 || wall <= 0 ? -1 : (runnerNow - runnerCpu) / wall,
                mockCpu == null || mockNow == null || wall <= 0 ? -1 : mockNow.minus(mockCpu).toNanos() / wall,
                gcMillis() - runnerGc, total, max, os.getSystemLoadAverage());
    }

    /** Milliseconds of a GC pause line of {@code -Xlog:gc}, 0 for any other line. */
    static double pauseMs(String line) {
        Matcher m = PAUSE.matcher(line);
        return m.find() ? Double.parseDouble(m.group(1).replace(',', '.')) : 0;
    }

    private static Duration cpuOf(long pid) {
        Duration known = ProcessHandle.of(pid).flatMap(h -> h.info().totalCpuDuration()).orElse(null);
        return known != null ? known : cpuFromPs(pid);   // macOS often does not report it through ProcessHandle
    }

    private static Duration cpuFromPs(long pid) {
        try {
            Process p = new ProcessBuilder("ps", "-o", "time=", "-p", String.valueOf(pid)).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            p.waitFor();
            return parsePsTime(out);
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** CPU time as printed by ps: [[days-]hours:]minutes:seconds[.fraction]; null if it is something else. */
    static Duration parsePsTime(String text) {
        if (!text.matches("(\\d+-)?(\\d+:){1,2}\\d+([.,]\\d+)?")) return null;
        long days = 0;
        int dash = text.indexOf('-');
        if (dash >= 0) {
            days = Long.parseLong(text.substring(0, dash));
            text = text.substring(dash + 1);
        }
        double seconds = 0;
        for (String part : text.replace(',', '.').split(":")) seconds = seconds * 60 + Double.parseDouble(part);
        return Duration.ofMillis(days * 86_400_000 + Math.round(seconds * 1000));
    }

    private static long gcMillis() {
        long t = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) t += Math.max(0, gc.getCollectionTime());
        return t;
    }

    private static long size(Path file) {
        try {
            return Files.exists(file) ? Files.size(file) : 0;
        } catch (IOException e) {
            return 0;
        }
    }

    private static String tail(Path file, long offset) {
        try {
            byte[] all = Files.readAllBytes(file);
            int from = (int) Math.min(offset, all.length);
            return new String(all, from, all.length - from, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
