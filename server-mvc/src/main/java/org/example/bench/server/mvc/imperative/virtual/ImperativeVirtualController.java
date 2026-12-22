package org.example.bench.server.mvc.imperative.virtual;

import org.example.bench.server.mvc.MockClient;
import org.example.bench.support.RequestCounter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Same imperative code as the platform option. Tomcat runs each request on a virtual thread, enabled by
 * {@code spring.threads.virtual.enabled=true} in application-imperative_virtual.properties.
 */
@RestController
@ConditionalOnProperty(name = "bench.option", havingValue = "imperative_virtual")
public class ImperativeVirtualController {

    private final MockClient mock;

    public ImperativeVirtualController(MockClient mock) {
        this.mock = mock;
    }

    @GetMapping("/forward")
    public String forward() {
        RequestCounter.received();
        return mock.callBlocking();
    }
}
