package org.example.bench.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Reads the stats endpoint of the (user-started) monitor server. Only used when {@code monitorPort} is set. */
public final class MonitorClient {

    /** {@code buckets} are {epochSecond, requests} pairs. */
    public record Snapshot(int listenPort, int targetPort, long count, long errors, long upstream5xx, long nowEpochMs,
                           List<long[]> buckets) {

        /** Requests per second over the whole seconds inside [fromMs, toMs]; {average, peak}, or {-1, -1} if < 1 s. */
        public double[] window(long fromMs, long toMs) {
            long from = (fromMs + 999) / 1000;
            long to = toMs / 1000;
            if (to - from < 1) return new double[]{-1, -1};
            long sum = 0;
            long peak = 0;
            for (long[] b : buckets) {
                if (b[0] >= from && b[0] < to) {
                    sum += b[1];
                    peak = Math.max(peak, b[1]);
                }
            }
            return new double[]{sum / (double) (to - from), peak};
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final URI uri;

    public MonitorClient(int monitorPort) {
        this.uri = URI.create("http://127.0.0.1:" + monitorPort + "/__monitor/stats");
    }

    /** Null when the monitor does not answer. */
    public Snapshot snapshot() {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) return null;
            JsonNode n = MAPPER.readTree(r.body());
            List<long[]> buckets = new ArrayList<>();
            for (JsonNode b : n.path("buckets")) buckets.add(new long[]{b.get(0).asLong(), b.get(1).asLong()});
            return new Snapshot(n.path("listenPort").asInt(), n.path("targetPort").asInt(), n.path("count").asLong(),
                    n.path("errors").asLong(), n.path("upstream5xx").asLong(), n.path("nowEpochMs").asLong(), buckets);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        }
    }
}
