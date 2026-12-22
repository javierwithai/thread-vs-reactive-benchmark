package org.example.bench.runner;

import org.HdrHistogram.Histogram;
import org.HdrHistogram.Recorder;
import org.example.bench.model.Latency;
import org.example.bench.model.ScenarioConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * Open-model load generator: requests are sent on a fixed schedule whatever the server does, and each latency
 * is measured from the <em>intended</em> send time, so a slow server (or a lagging generator) cannot hide delay.
 */
public final class LoadGenerator implements AutoCloseable {

    /** Counters and latencies of one load step; requests count for the step in which they were sent. */
    /** HTTP 503 Service Unavailable and 429 Too Many Requests: the server says it cannot take the request now. */
    public static final java.util.Set<Integer> DEFAULT_REJECTED_STATUSES = java.util.Set.of(503, 429);

    public static final class StepStats {
        public final int rate;
        public final int durationSeconds;
        final Recorder recorder = new Recorder(Latency.MAX_TRACKABLE_MICROS, Latency.SIGNIFICANT_DIGITS);
        public final LongAdder sent = new LongAdder();
        public final LongAdder ok = new LongAdder();
        /** Connected, but no answer within the request timeout. */
        public final LongAdder requestTimeouts = new LongAdder();
        /** Not connected within the connect timeout (a full server does not answer). */
        public final LongAdder connectTimeouts = new LongAdder();
        public final LongAdder httpErrors = new LongAdder();
        public final LongAdder otherErrors = new LongAdder();
        /** Explicit refusals: connection refused or answered 503/429; not errors, but part of {@code sent}. */
        public final LongAdder rejected = new LongAdder();
        /** Part of {@link #rejected}. */
        public final LongAdder connectionRefused = new LongAdder();
        /** Failures of this runner itself (no more open files or local ports); they say nothing about the server. */
        public final LongAdder toolErrors = new LongAdder();
        final AtomicLong maxLagNanos = new AtomicLong();
        public long startNanos;
        public long endNanos;
        private Histogram histogram;

        StepStats(ScenarioConfig.Step step) {
            this.rate = step.rate();
            this.durationSeconds = step.durationSeconds();
        }

        public long errors() { return requestTimeouts.sum() + httpErrors.sum() + otherErrors.sum(); }

        public double maxLagMs() { return maxLagNanos.get() / 1_000_000.0; }

        /** Latencies (microseconds) of the successful requests; call after the step is drained. */
        public synchronized Histogram histogram() {
            if (histogram == null) histogram = recorder.getIntervalHistogram();
            return histogram;
        }
    }

    private final HttpRequest request;
    private final HttpClient client;
    private final ExecutorService callbackExecutor;
    private final int threads;
    private final Duration timeout;
    private final AtomicLong inFlight = new AtomicLong();
    private final AtomicLong totalSent = new AtomicLong();
    private final java.util.Set<Integer> rejectedStatuses;
    private final java.util.concurrent.atomic.AtomicReference<String> toolErrorSample = new java.util.concurrent.atomic.AtomicReference<>();

    public LoadGenerator(URI target, int dispatcherThreads, Duration timeout) {
        this(target, dispatcherThreads, timeout, DEFAULT_REJECTED_STATUSES);
    }

    /**
     * The generator never queues, delays or drops requests: every request is sent on schedule, and whatever happens to
     * one is counted before the generator moves on. A request is rejected when the server answers with one of
     * {@code rejectedStatuses} or refuses the connection.
     */
    public LoadGenerator(URI target, int dispatcherThreads, Duration timeout, java.util.Set<Integer> rejectedStatuses) {
        this(target, dispatcherThreads, timeout, timeout, rejectedStatuses);
    }

    /**
     * @param timeout        request timeout: how long to wait for the answer to a request
     * @param connectTimeout how long to wait for the connection; a server whose queue is full does not answer, so a
     *                       short value turns that into a connect timeout quickly and keeps few requests pending
     */
    public LoadGenerator(URI target, int dispatcherThreads, Duration timeout, Duration connectTimeout,
                         java.util.Set<Integer> rejectedStatuses) {
        this.rejectedStatuses = java.util.Set.copyOf(rejectedStatuses);
        this.threads = Math.max(1, dispatcherThreads);
        this.timeout = timeout;
        this.callbackExecutor = Executors.newFixedThreadPool(Math.max(2, Runtime.getRuntime().availableProcessors() / 2), r -> {
            Thread t = new Thread(r, "gen-callback");
            t.setDaemon(true);
            return t;
        });
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .executor(callbackExecutor)
                .build();
        this.request = HttpRequest.newBuilder(target).GET().timeout(timeout).build();
    }

    public long totalSent() { return totalSent.get(); }

    /** Description of the first tool error seen, or null. */
    public String toolErrorSample() { return toolErrorSample.get(); }

    /**
     * Runs the steps back to back and returns once every request has completed (or the drain deadline passed).
     * Stops sending early when {@code cancelled} turns true.
     */
    public List<StepStats> run(List<ScenarioConfig.Step> steps, BooleanSupplier cancelled) throws InterruptedException {
        List<StepStats> stats = new ArrayList<>();
        long cursor = System.nanoTime() + 200_000_000L;
        for (ScenarioConfig.Step s : steps) {
            StepStats st = new StepStats(s);
            st.startNanos = cursor;
            cursor += s.durationSeconds() * 1_000_000_000L;
            st.endNanos = cursor;
            stats.add(st);
        }
        Thread[] dispatchers = new Thread[threads];
        for (int d = 0; d < threads; d++) {
            final int index = d;
            dispatchers[d] = new Thread(() -> dispatch(index, stats, cancelled), "gen-dispatch-" + d);
            dispatchers[d].start();
        }
        for (Thread t : dispatchers) t.join();
        long drainDeadline = System.nanoTime() + timeout.toNanos() + 2_000_000_000L;
        while (inFlight.get() > 0 && System.nanoTime() < drainDeadline && !cancelled.getAsBoolean()) {
            Thread.sleep(25);
        }
        return stats;
    }

    private void dispatch(int index, List<StepStats> stats, BooleanSupplier cancelled) {
        for (StepStats st : stats) {
            long slots = (long) st.rate * st.durationSeconds;
            double gapNanos = 1_000_000_000.0 / st.rate;
            for (long i = index; i < slots; i += threads) {
                if (cancelled.getAsBoolean()) return;
                long intended = st.startNanos + (long) (i * gapNanos);
                long wait;
                while ((wait = intended - System.nanoTime()) > 0) {
                    LockSupport.parkNanos(wait);
                }
                st.maxLagNanos.accumulateAndGet(-wait, Math::max);
                send(st, intended);
            }
        }
    }

    private void send(StepStats st, long intended) {
        st.sent.increment();
        totalSent.incrementAndGet();
        inFlight.incrementAndGet();
        try {
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
                long latencyMicros = (System.nanoTime() - intended) / 1000;
                try {
                    if (error == null) {
                        if (response.statusCode() == 200) {
                            st.ok.increment();
                            st.recorder.recordValue(Math.min(Math.max(latencyMicros, 0), Latency.MAX_TRACKABLE_MICROS));
                        } else if (rejectedStatuses.contains(response.statusCode())) {
                            st.rejected.increment();
                        } else {
                            st.httpErrors.increment();
                        }
                    } else if (toolError(error) != null) {
                        countToolError(st, error);   // checked first: it can look like a connection failure
                    } else if (has(error, java.net.http.HttpConnectTimeoutException.class)) {
                        st.connectTimeouts.increment();   // before ConnectException, which is its cause
                    } else if (has(error, java.net.ConnectException.class)) {
                        st.rejected.increment();
                        st.connectionRefused.increment();
                    } else if (has(error, HttpTimeoutException.class)) {
                        st.requestTimeouts.increment();
                    } else {
                        st.otherErrors.increment();
                    }
                } finally {
                    inFlight.decrementAndGet();
                }
            });
        } catch (RuntimeException | InternalError e) {   // the JDK reports "Too many open files" as an InternalError
            if (toolError(e) != null) countToolError(st, e);
            else st.otherErrors.increment();
            inFlight.decrementAndGet();
        }
    }

    private void countToolError(StepStats st, Throwable error) {
        st.toolErrors.increment();
        toolErrorSample.compareAndSet(null, toolError(error));
    }

    /** The message when the failure is a limit of this machine's runner process, else null. */
    static String toolError(Throwable t) {
        String found = null;
        for (Throwable c = t; c != null; c = c.getCause()) {
            String m = c.getMessage();
            if (m != null && (m.contains("Too many open files") || m.contains("Can't assign requested address")
                    || m.contains("Cannot assign requested address") || m.contains("No buffer space available"))) {
                found = m;   // keep the innermost: wrappers repeat it with class names
            }
        }
        return found;
    }

    private static boolean has(Throwable t, Class<? extends Throwable> type) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (type.isInstance(c)) return true;
        }
        return false;
    }

    @Override
    public void close() {
        callbackExecutor.shutdownNow();
    }
}
