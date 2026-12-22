package org.example.bench.server.webflux.reactor.platform;

import org.example.bench.server.webflux.MockWebClient;
import org.example.bench.support.RequestCounter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/** Reactor on its natural platform threads: the Netty event loops run the whole pipeline, nothing blocks. */
@RestController
@ConditionalOnProperty(name = "bench.option", havingValue = "reactor_platform")
public class ReactorPlatformController {

    private final MockWebClient mock;

    public ReactorPlatformController(MockWebClient mock) {
        this.mock = mock;
    }

    @GetMapping("/forward")
    public Mono<String> forward() {
        return Mono.defer(() -> {
            RequestCounter.received();
            return mock.call().map(String::strip);
        });
    }
}
