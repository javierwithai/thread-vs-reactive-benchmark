package org.example.bench.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * All scalar metrics of one load step, for one repetition or merged over repetitions. Every request sent is counted in
 * exactly one of: ok, connect timeouts, request timeouts, connection refused, rejected by answer, HTTP errors, other
 * errors, tool errors.
 */
public record StepMetrics(
        double targetRate,
        double achievedRate,      // successful responses per second (mean over repetitions when merged)
        double achievedRateMin,
        double achievedRateMax,
        long sent,
        long ok,
        @JsonAlias("timeouts") long requestTimeouts,   // connected, but no answer within the request timeout
        long httpErrors,
        long otherErrors,
        double errorRate,         // (requestTimeouts + httpErrors + otherErrors) / sent
        double p50Ms,
        double p95Ms,
        double p99Ms,
        double maxMs,
        double meanMs,
        double maxLagMs,          // worst delay of the load generator behind its schedule
        double cpuCores,          // server process CPU time / wall time
        double heapAvgMb,
        double heapMaxMb,
        double threadsAvg,        // live platform threads (virtual threads are not counted by the JVM here)
        double threadsMax,
        double gcCount,
        double gcTimeMs,
        long rejected,            // explicit refusals: connection refused or answered 503/429
        Long connectTimeouts,     // not connected within the connect timeout; null if an old result cannot tell
        Long connectionRefused,   // part of rejected; null if an old result cannot tell
        long toolErrors,          // failures of the runner itself (no more open files or local ports)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long unableToConnect) {   // only in results written before connect timeouts were counted apart; part of their rejected

    public StepMetrics {
        // an old result with nothing rejected (or nothing 'unable to connect') had neither
        boolean none = unableToConnect != null ? unableToConnect == 0 : rejected == 0;
        if (connectTimeouts == null && none) connectTimeouts = 0L;
        if (connectionRefused == null && none) connectionRefused = 0L;
    }

    public StepMetrics(double targetRate, double achievedRate, double achievedRateMin, double achievedRateMax, long sent,
                       long ok, long requestTimeouts, long httpErrors, long otherErrors, double errorRate, double p50Ms,
                       double p95Ms, double p99Ms, double maxMs, double meanMs, double maxLagMs, double cpuCores,
                       double heapAvgMb, double heapMaxMb, double threadsAvg, double threadsMax, double gcCount,
                       double gcTimeMs, long rejected, long connectTimeouts, long connectionRefused, long toolErrors) {
        this(targetRate, achievedRate, achievedRateMin, achievedRateMax, sent, ok, requestTimeouts, httpErrors, otherErrors,
                errorRate, p50Ms, p95Ms, p99Ms, maxMs, meanMs, maxLagMs, cpuCores, heapAvgMb, heapMaxMb, threadsAvg,
                threadsMax, gcCount, gcTimeMs, rejected, Long.valueOf(connectTimeouts), Long.valueOf(connectionRefused),
                toolErrors, null);
    }

    /** Metrics with a rejected count only, all of them rejected by an answer. */
    public StepMetrics(double targetRate, double achievedRate, double achievedRateMin, double achievedRateMax, long sent,
                       long ok, long requestTimeouts, long httpErrors, long otherErrors, double errorRate, double p50Ms,
                       double p95Ms, double p99Ms, double maxMs, double meanMs, double maxLagMs, double cpuCores,
                       double heapAvgMb, double heapMaxMb, double threadsAvg, double threadsMax, double gcCount,
                       double gcTimeMs, long rejected) {
        this(targetRate, achievedRate, achievedRateMin, achievedRateMax, sent, ok, requestTimeouts, httpErrors, otherErrors,
                errorRate, p50Ms, p95Ms, p99Ms, maxMs, meanMs, maxLagMs, cpuCores, heapAvgMb, heapMaxMb, threadsAvg,
                threadsMax, gcCount, gcTimeMs, rejected, 0, 0, 0);
    }

    /** Metrics with nothing rejected. */
    public StepMetrics(double targetRate, double achievedRate, double achievedRateMin, double achievedRateMax, long sent,
                       long ok, long requestTimeouts, long httpErrors, long otherErrors, double errorRate, double p50Ms,
                       double p95Ms, double p99Ms, double maxMs, double meanMs, double maxLagMs, double cpuCores,
                       double heapAvgMb, double heapMaxMb, double threadsAvg, double threadsMax, double gcCount,
                       double gcTimeMs) {
        this(targetRate, achievedRate, achievedRateMin, achievedRateMax, sent, ok, requestTimeouts, httpErrors, otherErrors,
                errorRate, p50Ms, p95Ms, p99Ms, maxMs, meanMs, maxLagMs, cpuCores, heapAvgMb, heapMaxMb, threadsAvg,
                threadsMax, gcCount, gcTimeMs, 0);
    }

    /** Request timeouts, HTTP errors and other errors: what the error rate is made of. */
    public long errors() { return requestTimeouts + httpErrors + otherErrors; }

    /** Connect plus request timeouts; null if an old result cannot tell the connect timeouts. */
    public Long timeoutsTotal() { return connectTimeouts == null ? null : connectTimeouts + requestTimeouts; }

    /** Rejected by an HTTP answer (503/429); null if an old result cannot tell. */
    public Long rejectedByAnswer() {
        if (connectionRefused != null) return rejected - connectionRefused;
        return unableToConnect == null ? null : rejected - unableToConnect;
    }
}
