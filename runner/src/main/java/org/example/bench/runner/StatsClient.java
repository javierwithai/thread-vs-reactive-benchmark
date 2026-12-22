package org.example.bench.runner;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Reads the stats endpoint of the server under test and the count endpoint of the mock. */
final class StatsClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Snapshot(boolean ready, long received, int threads, long heapUsedBytes, long heapMaxBytes, long cpuTimeNanos,
                    long gcCount, long gcTimeMs, long nanoTime) { }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final URI statsUri;
    private final URI mockCountUri;

    StatsClient(int statsPort, int mockCountPort) {
        this.statsUri = URI.create("http://127.0.0.1:" + statsPort + "/stats");
        this.mockCountUri = URI.create("http://127.0.0.1:" + mockCountPort + "/count");
    }

    /** Null when the endpoint does not answer. */
    Snapshot snapshot() {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(statsUri).timeout(Duration.ofSeconds(3)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return MAPPER.readValue(r.body(), Snapshot.class);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        }
    }

    /** -1 when unknown. */
    long mockCount() {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(mockCountUri).timeout(Duration.ofSeconds(3)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return Long.parseLong(r.body().trim());
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return -1;
        }
    }
}
