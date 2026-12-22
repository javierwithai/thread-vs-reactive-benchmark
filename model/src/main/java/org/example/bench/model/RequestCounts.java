package org.example.bench.model;

import java.util.ArrayList;
import java.util.List;

/** What happened to a set of requests; each request sent is in at most one of the states. */
public record RequestCounts(
        long sent,
        long ok,
        long connectTimeouts,
        long requestTimeouts,
        long connectionRefused,
        long rejectedByAnswer,
        long httpErrors,
        long otherErrors,
        long toolErrors) {

    public static final RequestCounts NONE = new RequestCounts(0, 0, 0, 0, 0, 0, 0, 0, 0);

    public RequestCounts plus(RequestCounts o) {
        return new RequestCounts(sent + o.sent, ok + o.ok, connectTimeouts + o.connectTimeouts,
                requestTimeouts + o.requestTimeouts, connectionRefused + o.connectionRefused,
                rejectedByAnswer + o.rejectedByAnswer, httpErrors + o.httpErrors, otherErrors + o.otherErrors,
                toolErrors + o.toolErrors);
    }

    public long notOk() { return sent - ok; }

    /** Requests that may have reached the server: all but those that never got a connection. */
    public long mayHaveArrived() { return sent - connectTimeouts - connectionRefused - toolErrors; }

    /** The non-zero states other than ok, for messages. */
    public String failures() {
        List<String> parts = new ArrayList<>();
        add(parts, connectTimeouts, "connect timeouts");
        add(parts, requestTimeouts, "request timeouts");
        add(parts, connectionRefused, "connection refused");
        add(parts, rejectedByAnswer, "rejected by answer");
        add(parts, httpErrors, "HTTP errors");
        add(parts, otherErrors, "other errors");
        add(parts, toolErrors, "tool errors (runner out of open files or local ports)");
        return String.join(", ", parts);
    }

    private static void add(List<String> parts, long n, String name) {
        if (n > 0) parts.add(name + " " + n);
    }
}
