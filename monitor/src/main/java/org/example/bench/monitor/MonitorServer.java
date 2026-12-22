package org.example.bench.monitor;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.LongAdder;

/**
 * Verification proxy: {@code request -> monitor -> tested server}. Forwards every request and sends the response
 * back, counting requests and keeping per-second counts. Statistics are served on {@code /__monitor/stats}, which is
 * never forwarded or counted.
 */
public final class MonitorServer implements AutoCloseable {

    public static final String STATS_PATH = "/__monitor/stats";

    /** Headers the JDK client sets itself or that must not be copied hop by hop. */
    private static final Set<String> SKIP_REQUEST = Set.of("host", "connection", "content-length", "expect", "upgrade",
            "transfer-encoding", "keep-alive", "te", "trailer", "proxy-connection");
    private static final Set<String> SKIP_RESPONSE = Set.of("connection", "content-length", "transfer-encoding",
            "keep-alive", "upgrade", "trailer", "proxy-connection");
    private static final int KEEP_SECONDS = 3600;

    private final int listenPort;
    private final int targetPort;
    private final HttpServer http;
    private final HttpClient client;
    private final long startedEpochMs = System.currentTimeMillis();
    private final LongAdder count = new LongAdder();
    private final LongAdder errors = new LongAdder();
    private final LongAdder upstream5xx = new LongAdder();
    private final Map<Long, LongAdder> perSecond = new ConcurrentHashMap<>();
    private volatile long lastPruneSecond;

    public MonitorServer(int listenPort, int targetPort) throws IOException {
        this.listenPort = listenPort;
        this.targetPort = targetPort;
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).executor(Executors.newVirtualThreadPerTaskExecutor()).build();
        this.http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), listenPort), 4096);
        this.http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        this.http.createContext("/", this::handle);
    }

    public void start() { http.start(); }

    public int listenPort() { return http.getAddress().getPort(); }

    public long count() { return count.sum(); }

    public long errors() { return errors.sum(); }

    @Override
    public void close() { http.stop(0); }

    private void handle(HttpExchange ex) throws IOException {
        try {
            if (ex.getRequestURI().getRawPath().equals(STATS_PATH)) {
                send(ex, 200, statsJson().getBytes(StandardCharsets.UTF_8), "application/json");
                return;
            }
            record();
            forward(ex);
        } finally {
            ex.close();
        }
    }

    private void record() {
        count.increment();
        long sec = System.currentTimeMillis() / 1000;
        perSecond.computeIfAbsent(sec, k -> new LongAdder()).increment();
        if (sec - lastPruneSecond > 60) {
            lastPruneSecond = sec;
            perSecond.keySet().removeIf(s -> s < sec - KEEP_SECONDS);
        }
    }

    private void forward(HttpExchange ex) throws IOException {
        URI in = ex.getRequestURI();
        String rawQuery = in.getRawQuery();
        URI target = URI.create("http://127.0.0.1:" + targetPort + in.getRawPath() + (rawQuery == null ? "" : "?" + rawQuery));
        byte[] body;
        try (InputStream is = ex.getRequestBody()) {
            body = is.readAllBytes();
        }
        HttpRequest.Builder rb = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(60));
        ex.getRequestHeaders().forEach((name, values) -> {
            if (!SKIP_REQUEST.contains(name.toLowerCase(java.util.Locale.ROOT))) values.forEach(v -> rb.header(name, v));
        });
        rb.method(ex.getRequestMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(body));
        HttpResponse<byte[]> response;
        try {
            response = client.send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            errors.increment();
            send(ex, 502, "monitor interrupted".getBytes(StandardCharsets.UTF_8), "text/plain");
            return;
        } catch (IOException | RuntimeException e) {
            errors.increment();
            boolean timeout = e instanceof java.net.http.HttpTimeoutException;
            send(ex, timeout ? 504 : 502, ("monitor cannot reach the target on port " + targetPort + ": " + e)
                    .getBytes(StandardCharsets.UTF_8), "text/plain");
            return;
        }
        if (response.statusCode() >= 500) upstream5xx.increment();
        response.headers().map().forEach((name, values) -> {
            if (!SKIP_RESPONSE.contains(name.toLowerCase(java.util.Locale.ROOT)) && !name.startsWith(":")) {
                values.forEach(v -> ex.getResponseHeaders().add(name, v));
            }
        });
        byte[] out = response.body();
        boolean noBody = ex.getRequestMethod().equals("HEAD") || response.statusCode() == 204 || response.statusCode() == 304;
        ex.sendResponseHeaders(response.statusCode(), noBody ? -1 : out.length);
        if (!noBody) {
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        }
    }

    private static void send(HttpExchange ex, int status, byte[] body, String contentType) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    /** Counters plus the per-second buckets of the last 10 minutes as {@code [epochSecond, count]} pairs. */
    String statsJson() {
        long now = System.currentTimeMillis();
        long nowSec = now / 1000;
        StringBuilder b = new StringBuilder(4096);
        b.append("{\"listenPort\":").append(listenPort)
                .append(",\"targetPort\":").append(targetPort)
                .append(",\"startedEpochMs\":").append(startedEpochMs)
                .append(",\"nowEpochMs\":").append(now)
                .append(",\"count\":").append(count.sum())
                .append(",\"errors\":").append(errors.sum())
                .append(",\"upstream5xx\":").append(upstream5xx.sum())
                .append(",\"buckets\":[");
        boolean first = true;
        for (long s = nowSec - 600; s <= nowSec; s++) {
            LongAdder a = perSecond.get(s);
            if (a == null) continue;
            if (!first) b.append(',');
            first = false;
            b.append('[').append(s).append(',').append(a.sum()).append(']');
        }
        return b.append("]}").toString();
    }

    /** Prints a status line every {@code seconds} seconds until the process ends. */
    void startConsoleReport(int seconds) {
        Thread t = new Thread(() -> {
            long last = count.sum();
            while (true) {
                try {
                    Thread.sleep(seconds * 1000L);
                } catch (InterruptedException e) {
                    return;
                }
                long now = count.sum();
                System.out.printf("%tT monitor: total %d requests, %.1f req/s over the last %d s, %d errors, %d upstream 5xx%n",
                        System.currentTimeMillis(), now, (now - last) / (double) seconds, seconds, errors.sum(), upstream5xx.sum());
                System.out.flush();
                last = now;
            }
        }, "monitor-report");
        t.setDaemon(true);
        t.start();
    }
}
