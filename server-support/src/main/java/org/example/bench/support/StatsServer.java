package org.example.bench.support;

import com.sun.management.OperatingSystemMXBean;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/**
 * Tiny stats endpoint on its own port and its own thread, so it keeps answering even when the
 * application's thread pools are saturated. GET /stats returns a JSON snapshot.
 */
public final class StatsServer {

    private static volatile boolean ready;

    private StatsServer() { }

    /** Called by the application once it accepts requests; the runner waits for it. */
    public static void markReady() { ready = true; }

    public static void start(int port) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 16);
        http.setExecutor(Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "bench-stats");
            t.setDaemon(true);
            return t;
        }));
        http.createContext("/stats", ex -> {
            byte[] body = snapshotJson().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        http.start();
    }

    static String snapshotJson() {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long gcCount = 0;
        long gcTime = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            gcCount += Math.max(0, gc.getCollectionCount());
            gcTime += Math.max(0, gc.getCollectionTime());
        }
        Runtime rt = Runtime.getRuntime();
        return "{\"ready\":" + ready + ",\"received\":" + RequestCounter.total()
                + ",\"threads\":" + threads.getThreadCount()
                + ",\"heapUsedBytes\":" + (rt.totalMemory() - rt.freeMemory())
                + ",\"heapMaxBytes\":" + rt.maxMemory()
                + ",\"cpuTimeNanos\":" + os.getProcessCpuTime()
                + ",\"gcCount\":" + gcCount
                + ",\"gcTimeMs\":" + gcTime
                + ",\"nanoTime\":" + System.nanoTime() + "}";
    }
}
