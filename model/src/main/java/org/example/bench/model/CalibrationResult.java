package org.example.bench.model;

/** Result of the check "load generator -> mock server directly". */
public record CalibrationResult(
        int targetRate,
        int mockDelayMs,
        double achievedRate,
        double p99Ms,
        double maxLagMs,
        long errors,
        boolean ok,
        String message,
        CalibrationDetail detail) {    // null in results written before it was recorded

    public CalibrationResult(int targetRate, int mockDelayMs, double achievedRate, double p99Ms, double maxLagMs,
                             long errors, boolean ok, String message) {
        this(targetRate, mockDelayMs, achievedRate, p99Ms, maxLagMs, errors, ok, message, null);
    }
}
