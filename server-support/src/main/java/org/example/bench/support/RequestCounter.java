package org.example.bench.support;

import java.util.concurrent.atomic.LongAdder;

/** Counts requests received by the server application (used to validate the load). */
public final class RequestCounter {

    private static final LongAdder RECEIVED = new LongAdder();

    private RequestCounter() { }

    public static void received() { RECEIVED.increment(); }

    public static long total() { return RECEIVED.sum(); }
}
