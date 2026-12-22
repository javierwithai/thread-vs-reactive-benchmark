package org.example.bench.runner;

import com.sun.net.httpserver.HttpServer;
import org.example.bench.model.ScenarioConfig;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The generator sends everything; what the server rejects is counted as rejected and the next request goes on. */
class LoadGeneratorRejectionTest {

    private static HttpServer serverAnswering(int status) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 64);
        s.createContext("/", ex -> {
            ex.sendResponseHeaders(status, -1);
            ex.close();
        });
        s.start();
        return s;
    }

    private static LoadGenerator.StepStats run(URI uri, Set<Integer> rejected) throws Exception {
        try (LoadGenerator gen = rejected == null ? new LoadGenerator(uri, 1, Duration.ofSeconds(2))
                : new LoadGenerator(uri, 1, Duration.ofSeconds(2), rejected)) {
            return gen.run(List.of(new ScenarioConfig.Step(40, 1)), () -> false).get(0);
        }
    }

    private static URI uriOf(HttpServer s) {
        return URI.create("http://127.0.0.1:" + s.getAddress().getPort() + "/forward");
    }

    @Test
    void http503And429AreRejectedNotErrors() throws Exception {
        for (int status : new int[]{503, 429}) {
            HttpServer s = serverAnswering(status);
            try {
                var st = run(uriOf(s), null);
                assertEquals(40, st.sent.sum(), "every request is sent, none is held back");
                assertEquals(40, st.rejected.sum(), "status " + status);
                assertEquals(0, st.errors());
                assertEquals(0, st.ok.sum());
            } finally {
                s.stop(0);
            }
        }
    }

    @Test
    void otherHttpErrorsStayErrorsAndSuccessIsOk() throws Exception {
        HttpServer s500 = serverAnswering(500);
        HttpServer s200 = serverAnswering(200);
        try {
            var bad = run(uriOf(s500), null);
            assertEquals(40, bad.httpErrors.sum());
            assertEquals(0, bad.rejected.sum());
            var good = run(uriOf(s200), null);
            assertEquals(40, good.ok.sum());
            assertEquals(0, good.rejected.sum());
        } finally {
            s500.stop(0);
            s200.stop(0);
        }
    }

    @Test
    void connectionRefusedIsRejected() throws Exception {
        int closedPort;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            closedPort = s.getLocalPort();
        }
        var st = run(URI.create("http://127.0.0.1:" + closedPort + "/forward"), null);
        assertEquals(40, st.sent.sum());
        assertEquals(40, st.rejected.sum());
        assertEquals(40, st.connectionRefused.sum());
        assertEquals(0, st.connectTimeouts.sum(), "a refused connection is not a timeout");
        assertEquals(0, st.errors());
    }

    @Test
    void everyRequestIsCountedInExactlyOneState() throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 64);
        java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
        s.createContext("/", ex -> {
            int kind = n.getAndIncrement() % 4;
            if (kind == 3) return;   // never answered: a request timeout
            ex.sendResponseHeaders(kind == 0 ? 200 : kind == 1 ? 503 : 500, -1);
            ex.close();
        });
        s.start();
        try {
            var st = run(uriOf(s), null);
            assertEquals(10, st.ok.sum());
            assertEquals(10, st.rejected.sum());
            assertEquals(10, st.httpErrors.sum());
            assertEquals(10, st.requestTimeouts.sum());
            assertEquals(st.sent.sum(), st.ok.sum() + st.connectTimeouts.sum() + st.requestTimeouts.sum() + st.rejected.sum()
                    + st.httpErrors.sum() + st.otherErrors.sum() + st.toolErrors.sum());
        } finally {
            s.stop(0);
        }
    }

    @Test
    void runningOutOfFilesOrPortsIsAToolErrorEvenWhenItLooksLikeAConnectFailure() {
        var files = new java.util.concurrent.CompletionException(new InternalError(new java.net.SocketException("Too many open files")));
        var ports = new java.net.ConnectException("Can't assign requested address");
        assertEquals("Too many open files", LoadGenerator.toolError(files));
        assertEquals("Can't assign requested address", LoadGenerator.toolError(ports));
        assertTrue(LoadGenerator.toolError(new java.net.ConnectException("Connection refused")) == null);
    }

    @Test
    void worstCasePendingIsBoundedByConnectionLimitsAndConnectTimeout() {
        var cfg = org.example.bench.model.RunConfig.of("p", 1, 1, ScenarioConfig.staticLoad("s", 3000, 10, 1000));
        assertEquals(10_000 + 1_000 + 3_000, Preflight.worstCasePending(cfg));
        var low = org.example.bench.model.RunConfig.of("p", 1, 1, ScenarioConfig.staticLoad("s", 10, 10, 1000));
        assertEquals(300, Preflight.worstCasePending(low));
    }

    @Test
    void badGatewayFromTheMonitorCountsAsRejectedOnlyWhenConfigured() throws Exception {
        HttpServer s = serverAnswering(502);
        try {
            assertEquals(40, run(uriOf(s), null).httpErrors.sum());
            var st = run(uriOf(s), Set.of(503, 429, 502));
            assertEquals(40, st.rejected.sum());
            assertEquals(0, st.httpErrors.sum());
        } finally {
            s.stop(0);
        }
        assertTrue(LoadGenerator.DEFAULT_REJECTED_STATUSES.containsAll(Set.of(503, 429)));
    }
}
