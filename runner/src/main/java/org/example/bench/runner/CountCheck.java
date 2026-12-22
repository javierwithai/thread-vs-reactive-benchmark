package org.example.bench.runner;

import org.example.bench.model.RequestCounts;

import java.util.ArrayList;
import java.util.List;

/**
 * Compares what the generator sent (warm-up plus measured) with what the others received. A difference that failed
 * requests explain is fine; only an unexplained one makes the results useless.
 */
final class CountCheck {

    private CountCheck() { }

    /** Requests that may be missing or extra without meaning anything. */
    static long tolerance(long sent) {
        return Math.max(2, sent / 200);
    }

    static String sentText(RequestCounts warmup, RequestCounts measured) {
        return "sent " + (warmup.sent() + measured.sent()) + " (" + warmup.sent() + " warm-up + " + measured.sent() + " measured)";
    }

    /** INVALID problems; empty when all counts can be explained. A count of -1 is unknown and not checked. */
    static List<String> unexplained(RequestCounts warmup, RequestCounts measured, long serverReceived, long mockReceived,
                                    long monitorCounted) {
        RequestCounts all = warmup.plus(measured);
        List<String> problems = new ArrayList<>();
        outside(problems, "the server received", serverReceived, all, warmup, measured);
        outside(problems, "the monitor counted", monitorCounted, all, warmup, measured);
        if (mockReceived >= 0) {
            long slack = tolerance(all.sent());
            if (mockReceived < all.ok() - slack) {
                problems.add("INVALID: the mock received only " + mockReceived + " requests although " + all.ok() + " succeeded");
            } else if (serverReceived >= 0 && mockReceived > serverReceived + slack) {
                problems.add("INVALID: the mock received " + mockReceived + " requests, more than the server received (" + serverReceived + ")");
            }
        }
        return problems;
    }

    private static void outside(List<String> problems, String who, long count, RequestCounts all, RequestCounts warmup,
                                RequestCounts measured) {
        if (count < 0) return;
        long slack = tolerance(all.sent());
        if (count < all.ok() - slack || count > all.mayHaveArrived() + slack) {
            problems.add("INVALID: generator " + sentText(warmup, measured) + " but " + who + " " + count
                    + "; the failed requests do not explain it (it should be between " + all.ok() + " successful and "
                    + all.mayHaveArrived() + " that could have arrived)");
        }
    }

    /** A warning when warm-up requests failed, else null. */
    static String warmupWarning(RequestCounts warmup) {
        if (warmup.notOk() <= 0) return null;
        String states = warmup.failures();
        return "WARNING: warm-up: " + warmup.notOk() + " of " + warmup.sent() + " requests did not succeed"
                + (states.isEmpty() ? "" : " (" + states + ")")
                + ". Warm-up results are discarded; this does not invalidate the repetition.";
    }
}
