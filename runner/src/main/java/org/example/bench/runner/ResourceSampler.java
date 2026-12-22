package org.example.bench.runner;

import java.util.ArrayList;
import java.util.List;

/** Samples the server's stats endpoint twice a second and derives per-window resource usage. */
final class ResourceSampler implements AutoCloseable {

    record Sample(long localNanos, StatsClient.Snapshot snapshot) { }

    record Usage(double cpuCores, double heapAvgMb, double heapMaxMb, double threadsAvg, double threadsMax,
                 double gcCount, double gcTimeMs) {
        static final Usage NONE = new Usage(0, 0, 0, 0, 0, 0, 0);
    }

    private final StatsClient stats;
    private final List<Sample> samples = new ArrayList<>();
    private final Thread thread;
    private volatile boolean running = true;

    ResourceSampler(StatsClient stats) {
        this.stats = stats;
        this.thread = new Thread(this::loop, "resource-sampler");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    private void loop() {
        while (running) {
            StatsClient.Snapshot s = stats.snapshot();
            if (s != null) {
                synchronized (samples) {
                    samples.add(new Sample(System.nanoTime(), s));
                }
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Usage between two local {@code System.nanoTime()} values; zeros when fewer than two samples fall inside. */
    Usage usage(long fromNanos, long toNanos) {
        List<Sample> in = new ArrayList<>();
        synchronized (samples) {
            for (Sample s : samples) {
                if (s.localNanos() >= fromNanos && s.localNanos() <= toNanos) in.add(s);
            }
        }
        if (in.size() < 2) return Usage.NONE;
        StatsClient.Snapshot first = in.get(0).snapshot();
        StatsClient.Snapshot last = in.get(in.size() - 1).snapshot();
        double wall = last.nanoTime() - first.nanoTime();
        double cpu = wall <= 0 ? 0 : (last.cpuTimeNanos() - first.cpuTimeNanos()) / wall;
        double mb = 1024.0 * 1024.0;
        double heapSum = 0;
        double heapMax = 0;
        double thSum = 0;
        double thMax = 0;
        for (Sample s : in) {
            double h = s.snapshot().heapUsedBytes() / mb;
            heapSum += h;
            heapMax = Math.max(heapMax, h);
            thSum += s.snapshot().threads();
            thMax = Math.max(thMax, s.snapshot().threads());
        }
        return new Usage(cpu, heapSum / in.size(), heapMax, thSum / in.size(), thMax,
                last.gcCount() - first.gcCount(), last.gcTimeMs() - first.gcTimeMs());
    }

    double peakHeapMb() {
        synchronized (samples) {
            return samples.stream().mapToDouble(s -> s.snapshot().heapUsedBytes() / (1024.0 * 1024.0)).max().orElse(0);
        }
    }

    @Override
    public void close() {
        running = false;
        thread.interrupt();
    }
}
