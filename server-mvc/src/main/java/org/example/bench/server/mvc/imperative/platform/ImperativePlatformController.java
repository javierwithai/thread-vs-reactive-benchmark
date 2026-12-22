package org.example.bench.server.mvc.imperative.platform;

import org.example.bench.server.mvc.MockClient;
import org.example.bench.support.RequestCounter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Imperative style on platform threads: Tomcat's thread pool (size {@code bench.max-threads}) runs the
 * handler, which blocks its thread while waiting for the mock.
 */
@RestController
@ConditionalOnProperty(name = "bench.option", havingValue = "imperative_platform")
public class ImperativePlatformController {

    private final MockClient mock;

    public ImperativePlatformController(MockClient mock) {
        this.mock = mock;
    }

    @GetMapping("/forward")
    public String forward() {
        RequestCounter.received();
        return mock.callBlocking();
    }
}
