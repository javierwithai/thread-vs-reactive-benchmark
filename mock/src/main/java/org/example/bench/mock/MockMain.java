package org.example.bench.mock;

import com.sun.net.httpserver.HttpServer;
import org.mockserver.configuration.Configuration;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.metrics.Metrics;
import org.mockserver.model.Delay;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

/**
 * The downstream "slow service": MockServer answering GET /mock after a fixed delay.
 * Usage: MockMain &lt;port&gt; &lt;delayMs&gt; &lt;countPort&gt;. The count port serves GET /count with the number of
 * requests MockServer received, so the runner can cross-check the load.
 */
public final class MockMain {

    private MockMain() { }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        long delayMs = Long.parseLong(args[1]);
        int countPort = Integer.parseInt(args[2]);

        org.mockserver.configuration.ConfigurationProperties.metricsEnabled(true);
        Configuration configuration = Configuration.configuration()
                .metricsEnabled(true)
                .disableLogging(true)
                .logLevel("ERROR");
        ClientAndServer server = ClientAndServer.startClientAndServer(configuration, port);
        server.when(request().withMethod("GET").withPath("/mock"))
                .respond(response().withStatusCode(200).withBody("ok")
                        .withDelay(new Delay(TimeUnit.MILLISECONDS, delayMs)));

        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", countPort), 8);
        http.setExecutor(Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "mock-count");
            t.setDaemon(true);
            return t;
        }));
        http.createContext("/count", ex -> {
            Integer n = Metrics.get(Metrics.Name.REQUESTS_RECEIVED_COUNT);
            byte[] body = String.valueOf(n == null ? 0 : n).getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        http.start();

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        System.out.println("mock ready port=" + port + " delayMs=" + delayMs);
        Thread.currentThread().join();
    }
}
