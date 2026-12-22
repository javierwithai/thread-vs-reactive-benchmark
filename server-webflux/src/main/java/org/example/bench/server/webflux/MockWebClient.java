package org.example.bench.server.webflux;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

import java.time.Duration;

/** Non-blocking call to the mock server with WebClient (Reactor Netty), with an explicit connection pool. */
@Component
public class MockWebClient {

    private final WebClient client;
    private final Duration timeout;

    public MockWebClient(@Value("${bench.mock-url}") String mockUrl,
                         @Value("${bench.request-timeout-ms}") long timeoutMs,
                         @Value("${bench.client-max-connections}") int maxConnections) {
        this.timeout = Duration.ofMillis(timeoutMs);
        ConnectionProvider pool = ConnectionProvider.builder("mock")
                .maxConnections(maxConnections)
                .pendingAcquireMaxCount(-1)
                .pendingAcquireTimeout(timeout)
                .build();
        this.client = WebClient.builder()
                .baseUrl(mockUrl)
                .clientConnector(new ReactorClientHttpConnector(HttpClient.create(pool)))
                .build();
    }

    public Mono<String> call() {
        return client.get().retrieve().bodyToMono(String.class).timeout(timeout);
    }
}
