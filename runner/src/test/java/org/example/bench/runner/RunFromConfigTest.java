package org.example.bench.runner;

import org.example.bench.model.Json;
import org.example.bench.model.OutStore;
import org.example.bench.model.RunConfig;
import org.example.bench.model.RunInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Runs a real benchmark from a configuration file. Disabled unless a config is given:
 * {@code mvn -pl runner test -Dtest=RunFromConfigTest -Dbench.config=configs/smoke.json}
 * (requires the server and mock modules to be packaged first).
 */
@EnabledIfSystemProperty(named = "bench.config", matches = ".+\\.json")
class RunFromConfigTest {

    @Test
    void runsTheConfiguredBenchmark() {
        BenchHome home = BenchHome.locate();
        Path file = Path.of(System.getProperty("bench.config"));
        if (!file.isAbsolute()) file = home.root().resolve(file);
        RunConfig config = Json.readConfig(file);
        RunInfo result = new BenchmarkRunner(home, new OutStore(home.out())).execute(config);
        assertNotEquals(RunInfo.Status.CANCELLED, result.status());
        assertNotEquals(RunInfo.Status.PARTIAL, result.status(), String.valueOf(result.problems()));
    }
}
