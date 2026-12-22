package org.example.bench.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Configuration of one execution instance (one directory under out/). */
public record RunConfig(
        String name,
        List<OptionId> options,
        int repetitions,
        int warmupSeconds,
        long seed,
        int generatorThreads,
        int calibrationSeconds,
        int maxScheduleLagMs,
        int basePort,
        int monitorPort,           // 0 = no monitor server in the path; else the port of the user-started monitor
        ServerConfig server,
        SustainableConfig sustainable,
        List<ScenarioConfig> scenarios,
        int calibrationWarmupSeconds,     // load sent to the fresh mock before calibration measures
        Integer settleMaxSeconds) {       // longest wait for an idle server after warm-up; 0 = off, null = default

    public static final int DEFAULT_SETTLE_MAX_SECONDS = 60;

    public RunConfig {
        if (name == null || name.isBlank()) name = "run";
        options = (options == null || options.isEmpty()) ? List.of(OptionId.values()) : List.copyOf(options);
        if (repetitions <= 0) repetitions = 3;
        if (warmupSeconds < 0) warmupSeconds = 0;
        if (generatorThreads <= 0) generatorThreads = 2;
        if (calibrationSeconds <= 0) calibrationSeconds = 10;
        if (calibrationWarmupSeconds <= 0) calibrationWarmupSeconds = 15;
        if (maxScheduleLagMs <= 0) maxScheduleLagMs = 500;
        if (basePort <= 0) basePort = 18000;
        if (monitorPort < 0) monitorPort = 0;
        if (server == null) server = ServerConfig.defaults();
        if (sustainable == null) sustainable = SustainableConfig.defaults();
        scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
    }

    public int mockPort() { return basePort + 1; }

    public int serverPort() { return basePort + 2; }

    public int statsPort() { return basePort + 3; }

    public int mockCountPort() { return basePort + 4; }

    /** Configuration with the default wait for an idle server. */
    public RunConfig(String name, List<OptionId> options, int repetitions, int warmupSeconds, long seed,
                     int generatorThreads, int calibrationSeconds, int maxScheduleLagMs, int basePort, int monitorPort,
                     ServerConfig server, SustainableConfig sustainable, List<ScenarioConfig> scenarios,
                     int calibrationWarmupSeconds) {
        this(name, options, repetitions, warmupSeconds, seed, generatorThreads, calibrationSeconds, maxScheduleLagMs,
                basePort, monitorPort, server, sustainable, scenarios, calibrationWarmupSeconds, null);
    }

    /** The longest wait for an idle server after warm-up, 0 when there is no wait. */
    public int settleLimitSeconds() {
        if (warmupSeconds <= 0) return 0;
        return settleMaxSeconds == null ? DEFAULT_SETTLE_MAX_SECONDS : Math.max(0, settleMaxSeconds);
    }

    /** How long the counts must stay unchanged for the server to count as idle. */
    public static double idleWindowSeconds(int mockDelayMs) {
        return mockDelayMs / 1000.0 + 2;
    }

    /** The same configuration with the setting written out, so that results say what was used. */
    public RunConfig withExplicitSettle() {
        int max = settleMaxSeconds == null ? DEFAULT_SETTLE_MAX_SECONDS : settleMaxSeconds;
        return new RunConfig(name, options, repetitions, warmupSeconds, seed, generatorThreads, calibrationSeconds,
                maxScheduleLagMs, basePort, monitorPort, server, sustainable, scenarios, calibrationWarmupSeconds, max);
    }

    /** Configuration with the default calibration warm-up. */
    public RunConfig(String name, List<OptionId> options, int repetitions, int warmupSeconds, long seed,
                     int generatorThreads, int calibrationSeconds, int maxScheduleLagMs, int basePort, int monitorPort,
                     ServerConfig server, SustainableConfig sustainable, List<ScenarioConfig> scenarios) {
        this(name, options, repetitions, warmupSeconds, seed, generatorThreads, calibrationSeconds, maxScheduleLagMs,
                basePort, monitorPort, server, sustainable, scenarios, 0);
    }

    public boolean monitorEnabled() { return monitorPort > 0; }

    /** Port the load generator connects to for the options' runs: the monitor when enabled, else the server. */
    public int generatorTargetPort() { return monitorEnabled() ? monitorPort : serverPort(); }

    public int maxRate() {
        return scenarios.stream().mapToInt(ScenarioConfig::maxRate).max().orElse(0);
    }

    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (scenarios.isEmpty()) errors.add("at least one scenario is required");
        Set<String> names = new HashSet<>();
        for (ScenarioConfig s : scenarios) {
            errors.addAll(s.validate());
            if (s.name() != null && !names.add(s.name())) errors.add("duplicate scenario name: " + s.name());
        }
        if (!server.heap().matches("\\d+[kKmMgG]")) errors.add("server.heap must look like 512m or 1g: " + server.heap());
        if (!server.mockHeap().matches("\\d+[kKmMgG]")) errors.add("server.mockHeap must look like 512m or 1g: " + server.mockHeap());
        if (!server.runnerHeap().matches("\\d+[kKmMgG]")) errors.add("server.runnerHeap must look like 512m or 2g: " + server.runnerHeap());
        if (settleMaxSeconds != null && settleMaxSeconds < 0) errors.add("settleMaxSeconds must be 0 (off) or more: " + settleMaxSeconds);
        if (monitorPort > 65535) errors.add("monitorPort must be between 1 and 65535 (or 0 for off): " + monitorPort);
        if (monitorEnabled() && (monitorPort >= basePort && monitorPort <= basePort + 4)) {
            errors.add("monitorPort " + monitorPort + " clashes with the runner ports " + basePort + ".." + (basePort + 4));
        }
        return errors;
    }

    public static RunConfig of(String name, int repetitions, int warmupSeconds, ScenarioConfig... scenarios) {
        return new RunConfig(name, null, repetitions, warmupSeconds, 42, 0, 0, 0, 0, 0, null, null, Arrays.asList(scenarios));
    }
}
