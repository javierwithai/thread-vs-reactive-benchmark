package org.example.bench.server.mvc;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Blocking call to the mock server with the JDK HttpClient, shared by the imperative and CompletableFuture options. */
@Component
public class MockClient {

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final HttpRequest request;

    public MockClient(@Value("${bench.mock-url}") String mockUrl,
                      @Value("${bench.request-timeout-ms}") long timeoutMs) {
        this.request = HttpRequest.newBuilder(URI.create(mockUrl)).GET().timeout(Duration.ofMillis(timeoutMs)).build();
    }

    /** Blocks the calling thread until the mock answers. */
    public String callBlocking() {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("mock answered " + response.statusCode());
            }
            return response.body();
        } catch (IOException e) {
            throw new IllegalStateException("mock call failed: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }
}
