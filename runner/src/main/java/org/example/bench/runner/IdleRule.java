package org.example.bench.runner;

/**
 * Decides when the server has finished whatever was left of the warm-up: neither the server's nor the mock's request
 * count has changed for the idle window (longer than the mock delay, so anything in progress would have shown up).
 */
final class IdleRule {

    private final double windowSeconds;
    private long server = -1;
    private long mock = -1;
    private double unchangedSince;

    /** The warning for a server that is still busy when the longest wait is over, else null. */
    static String giveUp(double waitedSeconds, int limitSeconds) {
        if (waitedSeconds < limitSeconds) return null;
        return "WARNING: the server was still busy " + limitSeconds + " s after warm-up (settleMaxSeconds); measuring started"
                + " anyway, so the first seconds may be affected by warm-up requests.";
    }

    IdleRule(double windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    /** Feeds one sample; a count of -1 (unknown) restarts the window. True once idle. */
    boolean idle(double seconds, long serverCount, long mockCount) {
        if (serverCount < 0 || mockCount < 0 || serverCount != server || mockCount != mock) {
            server = serverCount;
            mock = mockCount;
            unchangedSince = seconds;
            return false;
        }
        return seconds - unchangedSince >= windowSeconds;
    }
}
