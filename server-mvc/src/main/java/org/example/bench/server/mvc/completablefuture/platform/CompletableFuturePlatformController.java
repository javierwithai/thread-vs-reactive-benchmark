package org.example.bench.server.mvc.completablefuture.platform;

import org.example.bench.server.mvc.MockClient;
import org.example.bench.support.RequestCounter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CompletableFuture style on platform threads: the Tomcat thread is released immediately (async servlet) and the
 * blocking call runs with {@code supplyAsync} on a fixed pool of {@code bench.max-threads} platform threads.
 */
@RestController
@ConditionalOnProperty(name = "bench.option", havingValue = "completablefuture_platform")
public class CompletableFuturePlatformController {

    private final MockClient mock;
    private final ExecutorService executor;

    public CompletableFuturePlatformController(MockClient mock, @Value("${bench.max-threads}") int maxThreads) {
        this.mock = mock;
        AtomicInteger n = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(maxThreads, r -> new Thread(r, "cf-platform-" + n.incrementAndGet()));
    }

    @GetMapping("/forward")
    public CompletableFuture<String> forward() {
        RequestCounter.received();
        return CompletableFuture.supplyAsync(mock::callBlocking, executor).thenApply(String::strip);
    }
}
