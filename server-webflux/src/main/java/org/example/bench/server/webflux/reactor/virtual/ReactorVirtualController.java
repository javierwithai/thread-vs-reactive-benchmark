package org.example.bench.server.webflux.reactor.virtual;

import org.example.bench.server.webflux.MockWebClient;
import org.example.bench.support.RequestCounter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.util.concurrent.Executors;

/**
 * Same non-blocking pipeline, but after the response arrives the work continues on a scheduler backed by virtual
 * threads ({@code publishOn}). This is how Reactor code can use virtual threads; the I/O itself stays on Netty
 * event loops, so a difference to the platform option is not expected (see questions.md).
 */
@RestController
@ConditionalOnProperty(name = "bench.option", havingValue = "reactor_virtual")
public class ReactorVirtualController {

    private final MockWebClient mock;
    private final Scheduler virtual = Schedulers.fromExecutorService(Executors.newVirtualThreadPerTaskExecutor(), "reactor-virtual");

    public ReactorVirtualController(MockWebClient mock) {
        this.mock = mock;
    }

    @GetMapping("/forward")
    public Mono<String> forward() {
        return Mono.defer(() -> {
            RequestCounter.received();
            return mock.call().publishOn(virtual).map(String::strip);
        });
    }
}
