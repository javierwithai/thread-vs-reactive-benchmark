package org.example.bench.monitor;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MonitorServerTest {

    private static int freePort() throws Exception {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test
    void forwardsRequestsAndResponsesAndCounts() throws Exception {
        HttpServer target = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16);
        target.createContext("/forward", ex -> {
            byte[] body = ("echo " + ex.getRequestURI().getRawQuery()).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("X-Test", "yes");
            ex.sendResponseHeaders(201, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        target.start();
        int listen = freePort();
        try (MonitorServer monitor = new MonitorServer(listen, target.getAddress().getPort())) {
            monitor.start();
            HttpClient c = HttpClient.newHttpClient();
            for (int i = 0; i < 5; i++) {
                HttpResponse<String> r = c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + listen + "/forward?a=" + i)).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(201, r.statusCode());
                assertEquals("echo a=" + i, r.body());
                assertEquals("yes", r.headers().firstValue("X-Test").orElse(""));
            }
            HttpResponse<String> stats = c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + listen + MonitorServer.STATS_PATH)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(stats.body().contains("\"count\":5"), stats.body());
            assertTrue(stats.body().contains("\"errors\":0"), stats.body());
            assertEquals(5, monitor.count());
        } finally {
            target.stop(0);
        }
    }

    @Test
    void answers502AndCountsAnErrorWhenTheTargetIsDown() throws Exception {
        int listen = freePort();
        int deadTarget = freePort();
        try (MonitorServer monitor = new MonitorServer(listen, deadTarget)) {
            monitor.start();
            HttpResponse<String> r = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + listen + "/forward")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(502, r.statusCode());
            assertEquals(1, monitor.count());
            assertEquals(1, monitor.errors());
        }
    }
}
