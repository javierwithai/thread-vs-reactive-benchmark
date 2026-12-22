package org.example.bench.runner;

import com.sun.net.httpserver.HttpServer;
import org.example.bench.model.Latency;
import org.example.bench.model.ScenarioConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LoadGeneratorTest {

    private HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();
    private volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/mock", ex -> {
            hits.incrementAndGet();
            try {
                Thread.sleep(100);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] b = "ok".getBytes();
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private URI uri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/mock");
    }

    @Test
    void sendsAtTheConfiguredRateAndMeasuresDelay() throws Exception {
        try (LoadGenerator gen = new LoadGenerator(uri(), 2, Duration.ofSeconds(5))) {
            gen.run(List.of(new ScenarioConfig.Step(50, 1)), () -> false); // warm-up
            var steps = gen.run(List.of(new ScenarioConfig.Step(100, 2), new ScenarioConfig.Step(200, 2)), () -> false);
            assertEquals(2, steps.size());
            assertEquals(200, steps.get(0).sent.sum());
            assertEquals(400, steps.get(1).sent.sum());
            assertEquals(200, steps.get(0).ok.sum());
            assertEquals(0, steps.get(1).errors());
            assertEquals(50 + 200 + 400, gen.totalSent());
            assertEquals(gen.totalSent(), hits.get());
            double p50 = Latency.ms(steps.get(0).histogram(), 50);
            assertTrue(p50 >= 99 && p50 < 250, "p50 was " + p50);
            assertTrue(steps.get(1).maxLagMs() < 250, "lag " + steps.get(1).maxLagMs());
        }
    }

    @Test
    void countsHttpErrors() throws Exception {
        status = 500;
        try (LoadGenerator gen = new LoadGenerator(uri(), 1, Duration.ofSeconds(5))) {
            var st = gen.run(List.of(new ScenarioConfig.Step(20, 1)), () -> false).get(0);
            assertEquals(20, st.httpErrors.sum());
            assertEquals(0, st.ok.sum());
        }
    }

    @Test
    void countsTimeouts() throws Exception {
        try (LoadGenerator gen = new LoadGenerator(uri(), 1, Duration.ofMillis(30))) {
            var st = gen.run(List.of(new ScenarioConfig.Step(10, 1)), () -> false).get(0);
            assertEquals(10, st.requestTimeouts.sum());
        }
    }

    @Test
    void stopsWhenCancelled() throws Exception {
        try (LoadGenerator gen = new LoadGenerator(uri(), 1, Duration.ofSeconds(5))) {
            var st = gen.run(List.of(new ScenarioConfig.Step(100, 30)), () -> true).get(0);
            assertEquals(0, st.sent.sum());
        }
    }
}
