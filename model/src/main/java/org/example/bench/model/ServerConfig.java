package org.example.bench.model;

import java.util.List;

/** Pool sizes and limits. Written explicitly so framework defaults never silently decide results. */
public record ServerConfig(
        int maxThreads,            // Tomcat max threads (imperative/platform) and CompletableFuture platform executor size
        int clientMaxConnections,  // max connections of the Reactor Netty client pool
        int requestTimeoutMs,      // timeout of the server -> mock call and of the generator
        int tomcatMaxConnections,
        int tomcatAcceptCount,
        String heap,               // used for -Xms and -Xmx of the server JVM
        String mockHeap,           // used for -Xmx of the mock JVM (-Xms is half of it)
        String runnerHeap,         // -Xmx of the runner JVM (load generator) when started from the UI
        int connectTimeoutMs,      // how long the load generator waits to connect before counting "unable to connect"
        List<String> jvmArgs) {

    public ServerConfig {
        if (maxThreads <= 0) maxThreads = 200;
        if (clientMaxConnections <= 0) clientMaxConnections = 10_000;
        if (requestTimeoutMs <= 0) requestTimeoutMs = 30_000;
        if (tomcatMaxConnections <= 0) tomcatMaxConnections = 10_000;
        if (tomcatAcceptCount <= 0) tomcatAcceptCount = 1_000;
        if (heap == null || heap.isBlank()) heap = "1g";
        if (mockHeap == null || mockHeap.isBlank()) mockHeap = "1g";
        if (runnerHeap == null || runnerHeap.isBlank()) runnerHeap = "2g";
        if (connectTimeoutMs <= 0) connectTimeoutMs = 1_000;
        jvmArgs = jvmArgs == null ? List.of() : List.copyOf(jvmArgs);
    }

    /** Size like 512m or 1g in megabytes; 0 if it cannot be parsed. */
    public static long toMb(String size) {
        if (size == null || !size.matches("\\d+[kKmMgG]")) return 0;
        long n = Long.parseLong(size.substring(0, size.length() - 1));
        return switch (Character.toLowerCase(size.charAt(size.length() - 1))) {
            case 'k' -> n / 1024;
            case 'm' -> n;
            default -> n * 1024;
        };
    }

    public static ServerConfig defaults() {
        return new ServerConfig(0, 0, 0, 0, 0, null, null, null, 0, null);
    }
}
