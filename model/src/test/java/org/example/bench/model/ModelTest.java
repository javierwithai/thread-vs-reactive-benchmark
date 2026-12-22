package org.example.bench.model;

import org.HdrHistogram.Histogram;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModelTest {

    @Test
    void sweepStepsIncludeEndRate() {
        ScenarioConfig s = ScenarioConfig.sweep("s", 100, 300, 100, 10, 1000);
        assertEquals(List.of(100, 200, 300), s.steps().stream().map(ScenarioConfig.Step::rate).toList());
        assertEquals(300, s.maxRate());
    }

    @Test
    void validationCatchesBadValues() {
        RunConfig c = RunConfig.of("x", 3, 5, ScenarioConfig.staticLoad("bad name", 0, 0, 10));
        assertFalse(c.validate().isEmpty());
        RunConfig ok = RunConfig.of("x", 3, 5, ScenarioConfig.staticLoad("a", 10, 5, 100));
        assertEquals(List.of(), ok.validate());
    }

    @Test
    void configRoundTripAndDefaults(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("c.json");
        Files.writeString(f, """
                {"name":"t","repetitions":2,"options":["REACTOR_VIRTUAL"],
                 "scenarios":[{"name":"a","type":"STATIC","rate":10,"durationSeconds":5,"mockDelayMs":100}]}
                """);
        RunConfig c = Json.readConfig(f);
        assertEquals(List.of(OptionId.REACTOR_VIRTUAL), c.options());
        assertEquals(200, c.server().maxThreads());
        assertEquals(18002, c.serverPort());
        Json.write(dir.resolve("o/c2.json"), c);
        assertEquals(c, Json.read(dir.resolve("o/c2.json"), RunConfig.class));
    }

    @Test
    void unknownConfigFieldIsRejected(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("c.json");
        Files.writeString(f, "{\"nmae\":\"typo\",\"scenarios\":[]}");
        assertThrows(RuntimeException.class, () -> Json.readConfig(f));
    }

    private static StepResult step(long[] latenciesMicros, double achieved) {
        Histogram h = Latency.newHistogram();
        for (long l : latenciesMicros) h.recordValue(l);
        StepMetrics m = new StepMetrics(100, achieved, achieved, achieved, latenciesMicros.length, latenciesMicros.length,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 10, 20, 5, 6, 1, 2);
        return new StepResult(100, 10, m, Latency.encode(h));
    }

    @Test
    void mergedPercentilesComeFromMergedHistogramsNotAverages() {
        long[] fast = new long[900];
        java.util.Arrays.fill(fast, 1_000);          // 1 ms
        long[] slow = new long[100];
        java.util.Arrays.fill(slow, 1_000_000);      // 1000 ms
        RepetitionResult r1 = new RepetitionResult(1, true, List.of(), 1000, 1000, 1000, 0, List.of(step(fast, 95)));
        RepetitionResult r2 = new RepetitionResult(2, true, List.of(), 1000, 1000, 1000, 0, List.of(step(slow, 105)));
        ScenarioConfig sc = ScenarioConfig.staticLoad("a", 100, 10, 0);
        OptionSummary s = Aggregator.summarize(OptionId.IMPERATIVE_PLATFORM, sc, List.of(r1, r2), 2, SustainableConfig.defaults());
        StepMetrics merged = s.steps().get(0).merged();
        assertEquals(1000, merged.sent());
        assertEquals(100, merged.achievedRate(), 0.001);
        assertEquals(95, merged.achievedRateMin(), 0.001);
        assertEquals(105, merged.achievedRateMax(), 0.001);
        // 900 fast + 100 slow: p50 is fast, p99 is slow (an average of per-run p99 would be ~500)
        assertTrue(merged.p50Ms() < 2, "p50 " + merged.p50Ms());
        assertTrue(merged.p99Ms() > 900, "p99 " + merged.p99Ms());
        assertEquals(2, s.repetitions());
        assertEquals(2, s.steps().get(0).repetitions().size());
    }

    @Test
    void invalidRepetitionsAreExcludedWhenValidOnesExist() {
        long[] a = {1_000, 2_000};
        RepetitionResult good = new RepetitionResult(1, true, List.of(), 2, 2, 2, 0, List.of(step(a, 100)));
        RepetitionResult bad = new RepetitionResult(2, false, List.of("generator lag"), 2, 2, 2, 0, List.of(step(a, 10)));
        OptionSummary s = Aggregator.summarize(OptionId.REACTOR_PLATFORM, ScenarioConfig.staticLoad("a", 100, 10, 0),
                List.of(good, bad), 2, SustainableConfig.defaults());
        assertEquals(1, s.validRepetitions());
        assertEquals(100, s.steps().get(0).merged().achievedRate(), 0.001);
        assertTrue(s.problems().stream().anyMatch(p -> p.contains("generator lag")));
    }

    @Test
    void bestIndexHonoursDirectionAndTies() {
        var lower = new MetricRows.Row("l", MetricRows.Better.LOWER, new double[]{5, 3, Double.NaN}, null);
        var higher = new MetricRows.Row("h", MetricRows.Better.HIGHER, new double[]{5, 3, 7}, null);
        var tie = new MetricRows.Row("t", MetricRows.Better.LOWER, new double[]{3, 3}, null);
        assertEquals(1, MetricRows.bestIndex(lower));
        assertEquals(2, MetricRows.bestIndex(higher));
        assertEquals(-1, MetricRows.bestIndex(tie));
    }

    @Test
    void metricRowsHandleMissingOptions() {
        var rows = MetricRows.build(List.of(OptionId.IMPERATIVE_PLATFORM), Map.of(), 0, -1);
        assertFalse(rows.isEmpty());
        assertTrue(rows.stream().filter(r -> !r.group()).allMatch(r -> "-".equals(r.text()[0])));
    }

    @Test
    void outStoreListsNewestFirstAndDeletes(@TempDir Path dir) {
        OutStore store = new OutStore(dir.resolve("out"));
        RunConfig cfg = RunConfig.of("x", 1, 0, ScenarioConfig.staticLoad("a", 1, 1, 0));
        String id1 = store.createRun();
        store.writeRun(new RunInfo(id1, RunInfo.Status.COMPLETE, "s", "e", cfg, null, List.of(), List.of()));
        assertEquals(List.of(id1), store.listRunIds());
        assertEquals(RunInfo.Status.COMPLETE, store.readRun(id1).status());
        store.deleteRun(id1);
        assertEquals(List.of(), store.listRunIds());
    }
}
