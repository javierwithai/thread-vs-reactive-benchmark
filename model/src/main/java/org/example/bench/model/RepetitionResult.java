package org.example.bench.model;

import java.util.List;

/** Everything measured for one option in one repetition (one fresh JVM). */
public record RepetitionResult(
        int repetition,
        boolean valid,
        List<String> problems,
        long totalSent,            // including warm-up
        long serverReceived,       // -1 if unknown
        long mockReceived,         // -1 if unknown
        double peakHeapMb,
        List<StepResult> steps,
        double heapLimitMb,        // -Xmx of the server JVM, 0 if unknown
        long monitorRequests,      // requests counted by the monitor server during the run, -1 if no monitor
        double monitorAvgRps,      // average req/s seen by the monitor over the measured window, -1 if no monitor
        double monitorPeakRps,     // best single second seen by the monitor, -1 if no monitor
        double measuredWallSeconds,  // wall-clock time of the measured steps without warm-up, including the final wait
                                     // for in-flight responses; 0 in results written before this was recorded
        RequestCounts warmup,        // what happened to the warm-up requests; null in results written before
        double settleSeconds) {      // wait for an idle server after warm-up; 0 if none or not recorded

    /** Result without the settle time. */
    public RepetitionResult(int repetition, boolean valid, List<String> problems, long totalSent, long serverReceived,
                            long mockReceived, double peakHeapMb, List<StepResult> steps, double heapLimitMb,
                            long monitorRequests, double monitorAvgRps, double monitorPeakRps, double measuredWallSeconds,
                            RequestCounts warmup) {
        this(repetition, valid, problems, totalSent, serverReceived, mockReceived, peakHeapMb, steps, heapLimitMb,
                monitorRequests, monitorAvgRps, monitorPeakRps, measuredWallSeconds, warmup, 0);
    }

    /** Result without warm-up counts (as in files written before they were recorded). */
    public RepetitionResult(int repetition, boolean valid, List<String> problems, long totalSent, long serverReceived,
                            long mockReceived, double peakHeapMb, List<StepResult> steps, double heapLimitMb,
                            long monitorRequests, double monitorAvgRps, double monitorPeakRps, double measuredWallSeconds) {
        this(repetition, valid, problems, totalSent, serverReceived, mockReceived, peakHeapMb, steps, heapLimitMb,
                monitorRequests, monitorAvgRps, monitorPeakRps, measuredWallSeconds, null);
    }

    /** Result without the wall-clock time (as in files written before it was recorded). */
    public RepetitionResult(int repetition, boolean valid, List<String> problems, long totalSent, long serverReceived,
                            long mockReceived, double peakHeapMb, List<StepResult> steps, double heapLimitMb,
                            long monitorRequests, double monitorAvgRps, double monitorPeakRps) {
        this(repetition, valid, problems, totalSent, serverReceived, mockReceived, peakHeapMb, steps, heapLimitMb,
                monitorRequests, monitorAvgRps, monitorPeakRps, 0);
    }

    /** Result without memory limit and monitor data (also what older result files contain). */
    public RepetitionResult(int repetition, boolean valid, List<String> problems, long totalSent, long serverReceived,
                            long mockReceived, double peakHeapMb, List<StepResult> steps) {
        this(repetition, valid, problems, totalSent, serverReceived, mockReceived, peakHeapMb, steps, 0, -1, -1, -1, 0);
    }
}
