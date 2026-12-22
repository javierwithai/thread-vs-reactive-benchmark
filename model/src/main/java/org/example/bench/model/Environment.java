package org.example.bench.model;

public record Environment(String javaVersion, String os, String arch, int cpus, long memoryMb, long openFilesLimit) {

    public static Environment detect(long openFilesLimit) {
        long mem = 0;
        if (java.lang.management.ManagementFactory.getOperatingSystemMXBean()
                instanceof com.sun.management.OperatingSystemMXBean os) {
            mem = os.getTotalMemorySize() / (1024 * 1024);
        }
        return new Environment(System.getProperty("java.version"),
                System.getProperty("os.name") + " " + System.getProperty("os.version"),
                System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(), mem, openFilesLimit);
    }
}
