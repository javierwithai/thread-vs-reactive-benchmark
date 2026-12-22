package org.example.bench.server.mvc.completablefuture.virtual;

import org.example.bench.server.mvc.MockClient;
import org.example.bench.support.RequestCounter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Same CompletableFuture code as the platform option, but the executor starts a new virtual thread for every
 * task instead of using a fixed pool of platform threads.
 */
@RestController
@ConditionalOnProperty(name = "bench.option", havingValue = "completablefuture_virtual")
public class CompletableFutureVirtualController {

    private final MockClient mock;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public CompletableFutureVirtualController(MockClient mock) {
        this.mock = mock;
    }

    @GetMapping("/forward")
    public CompletableFuture<String> forward() {
        RequestCounter.received();
        return CompletableFuture.supplyAsync(mock::callBlocking, executor).thenApply(String::strip);
    }
}
