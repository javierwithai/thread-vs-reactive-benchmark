package org.example.bench.runner;

import org.example.bench.model.Json;
import org.example.bench.model.OptionId;
import org.example.bench.model.OutStore;
import org.example.bench.model.RunConfig;
import org.example.bench.model.RunInfo;
import org.example.bench.model.ScenarioConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunRecoveryTest {

    @TempDir
    Path dir;

    private OutStore storeWithRunningRun(RunConfig cfg) {
        OutStore store = new OutStore(dir.resolve("out"));
        String id = store.createRun();
        store.writeRun(new RunInfo(id, RunInfo.Status.RUNNING, "2026-12-02T11:30:00Z", null, cfg, null, new ArrayList<>(), new ArrayList<>()));
        return store;
    }

    @Test
    void runnerOutOfMemoryIsExplainedAndTheRunMarkedCrashed() throws Exception {
        RunConfig cfg = new RunConfig("oom", List.of(OptionId.IMPERATIVE_PLATFORM), 1, 30, 42, 0, 0, 0, 0, 0, null, null,
                List.of(ScenarioConfig.staticLoad("static-200rps-1s", 3000, 30, 1000)));
        OutStore store = storeWithRunningRun(cfg);
        String id = store.listRunIds().get(0);
        Path log = dir.resolve("runner.log");
        Files.writeString(log, "11:30 run " + id + " -> /x\nrunner JVM heap limit 256 MB\n"
                + "Exception: java.lang.OutOfMemoryError thrown from the UncaughtExceptionHandler in thread \"gen-callback\"\n");

        String msg = RunRecovery.recordCrash(store, log, null, 1);

        assertTrue(msg.contains("ran out of memory in thread \"gen-callback\""), msg);
        assertTrue(msg.contains("256 MB"), msg);
        assertTrue(msg.contains("3000 x 30 = 90000"), msg);
        assertTrue(msg.contains("about 200 req/s"), msg);
        assertTrue(msg.contains("Runner heap"), msg);
        RunInfo after = store.readRun(id);
        assertEquals(RunInfo.Status.CRASHED, after.status());
        assertTrue(after.problems().get(0).contains("ran out of memory"));
        assertTrue(after.endedAt() != null);
    }

    @Test
    void staleRunningRunWithoutAnyRunnerIsRepaired() throws Exception {
        RunConfig cfg = RunConfig.of("stale", 1, 1, ScenarioConfig.staticLoad("s", 10, 2, 100));
        OutStore store = storeWithRunningRun(cfg);
        String id = store.listRunIds().get(0);
        // no runner process is running in this test JVM's process list, so the run is stale
        int repaired = RunRecovery.repairStale(store, dir.resolve("missing.log"), null);
        assertEquals(1, repaired);
        assertEquals(RunInfo.Status.CRASHED, store.readRun(id).status());
        assertTrue(store.readRun(id).problems().get(0).contains("never finished"));
        assertEquals(0, RunRecovery.repairStale(store, dir.resolve("missing.log"), null), "already repaired");
    }

    @Test
    void leftoverChildrenListedInThePidFileAreOnlyStoppedWhenTheyAreOurs() throws Exception {
        Path runDir = Files.createDirectories(dir.resolve("run"));
        long self = ProcessHandle.current().pid(); // alive, but its command line is not a benchmark jar
        Files.writeString(runDir.resolve("children.pids"), "+" + self + "\n+99999999\n+4242\n-4242\n");
        assertEquals(0, RunRecovery.killLeftovers(runDir));
        assertTrue(ProcessHandle.current().isAlive());
    }
}
