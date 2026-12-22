package org.example.bench.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanBuilderTest {

    private static RunConfig config(int monitorPort) {
        return new RunConfig("p", List.of(OptionId.IMPERATIVE_VIRTUAL, OptionId.REACTOR_PLATFORM, OptionId.IMPERATIVE_PLATFORM),
                2, 10, 7, 0, 5, 0, 0, monitorPort, null, null,
                List.of(ScenarioConfig.staticLoad("a", 100, 20, 200), ScenarioConfig.sweep("b", 10, 30, 10, 5, 500)));
    }

    @Test
    void phasesCoverCalibrationAndEveryRepetitionAndOption() {
        Plan plan = PlanBuilder.build(config(0));
        // preparation + 2 calibrations (200 ms, 500 ms) + 2 scenarios x 2 repetitions x 3 options + summary
        assertEquals(1 + 2 + 12 + 1, plan.phases().size());
        assertEquals(PlanPhase.Kind.PREPARATION, plan.phases().get(0).kind());
        assertEquals(PlanPhase.Kind.SUMMARY, plan.phases().get(plan.phases().size() - 1).kind());
        assertTrue(plan.wouldStart());
        assertFalse(plan.monitorInPath());
        double sum = plan.phases().stream().mapToDouble(PlanPhase::plannedSeconds).sum();
        assertEquals(sum, plan.totalSeconds(), 1e-9);
    }

    @Test
    void theWaitForIdleDependsOnWarmupAndSetting() {
        RunConfig on = RunConfig.of("x", 1, 10, ScenarioConfig.staticLoad("a", 10, 5, 500));
        assertEquals(60, on.settleLimitSeconds());
        assertEquals(2.5, PlanBuilder.plannedSettle(on, on.scenarios().get(0)), 1e-9);
        assertEquals(60, on.withExplicitSettle().settleMaxSeconds());
        assertEquals(0, RunConfig.of("x", 1, 0, ScenarioConfig.staticLoad("a", 10, 5, 500)).settleLimitSeconds());
        RunConfig off = new RunConfig("x", null, 1, 10, 1, 0, 0, 0, 0, 0, null, null, on.scenarios(), 0, 0);
        assertEquals(0, off.settleLimitSeconds());
        assertTrue(PlanBuilder.build(off).phases().stream().flatMap(p -> p.subPhases().stream())
                .noneMatch(s -> s.name().equals(PlanBuilder.SUB_SETTLE)));
    }

    @Test
    void runPhaseHasStartWarmupMeasureStopSubPhases() {
        PlanPhase run = PlanBuilder.build(config(0)).phases().stream().filter(p -> p.kind() == PlanPhase.Kind.RUN).findFirst().orElseThrow();
        assertEquals(List.of(PlanBuilder.SUB_START, PlanBuilder.SUB_WARMUP, PlanBuilder.SUB_SETTLE, PlanBuilder.SUB_MEASURE, PlanBuilder.SUB_STOP),
                run.subPhases().stream().map(PlanPhase.SubPhase::name).toList());
        assertEquals(run.plannedSeconds(), run.subPhases().stream().mapToDouble(PlanPhase.SubPhase::plannedSeconds).sum(), 1e-9);
    }

    @Test
    void optionOrderIsDeterministicAndMatchesThePlan() {
        RunConfig c = config(0);
        assertEquals(PlanBuilder.optionOrder(c, 1, 2), PlanBuilder.optionOrder(c, 1, 2));
        List<OptionId> fromPlan = PlanBuilder.build(c).phases().stream()
                .filter(p -> p.kind() == PlanPhase.Kind.RUN && p.scenario().equals("b") && p.repetition() == 2)
                .map(PlanPhase::option).toList();
        assertEquals(PlanBuilder.optionOrder(c, 1, 2), fromPlan);
    }

    @Test
    void monitorIsFlaggedAndItsPortValidated() {
        assertTrue(PlanBuilder.build(config(19100)).monitorInPath());
        assertTrue(config(18003).validate().stream().anyMatch(e -> e.contains("clashes")));
        assertTrue(config(70000).validate().stream().anyMatch(e -> e.contains("monitorPort")));
        assertEquals(19100, config(19100).generatorTargetPort());
        assertEquals(18002, config(0).generatorTargetPort());
    }

    @Test
    void heapSizesConvertToMegabytes() {
        assertEquals(1024, ServerConfig.toMb("1g"));
        assertEquals(512, ServerConfig.toMb("512m"));
        assertEquals(0, ServerConfig.toMb("abc"));
    }

    @Test
    void monitorRowsShowCountsAndThroughputPerRepetitionAndMean() {
        RepetitionResult r1 = new RepetitionResult(1, true, List.of(), 100, 100, 100, 10, List.of(), 1024, 100, 20.0, 22);
        RepetitionResult r2 = new RepetitionResult(2, true, List.of(), 120, 120, 120, 10, List.of(), 1024, 118, 30.0, 33);
        RepetitionResult none = new RepetitionResult(1, true, List.of(), 100, 100, 100, 10, List.of());
        List<OptionId> options = List.of(OptionId.IMPERATIVE_VIRTUAL, OptionId.REACTOR_PLATFORM);
        var reps = java.util.Map.of(OptionId.IMPERATIVE_VIRTUAL, List.of(r1, r2), OptionId.REACTOR_PLATFORM, List.of(none));

        var merged = MetricRows.monitorRows(options, reps, -1);
        assertEquals(5, merged.size());
        assertEquals("109", merged.get(0).text()[0]);      // mean of 100 and 118
        assertEquals("1.0", merged.get(2).text()[0]);      // mean of (100-100) and (120-118)
        assertEquals("25.0", merged.get(3).text()[0]);     // mean of 20 and 30
        assertEquals("-", merged.get(0).text()[1]);        // no monitor data for that option

        var second = MetricRows.monitorRows(options, reps, 1);
        assertEquals("118", second.get(0).text()[0]);
        assertEquals("2.0", second.get(2).text()[0]);
        assertEquals("30.0", second.get(3).text()[0]);
    }

    @Test
    void timingRowsShowStepDurationScenarioTotalAndRecordedWallClock() {
        StepMetrics m = new StepMetrics(20, 20, 20, 20, 80, 80, 0, 0, 0, 0, 100, 110, 120, 130, 105, 3, 0.5, 80, 120, 40, 60, 3, 25);
        OptionSummary summary = new OptionSummary(OptionId.IMPERATIVE_VIRTUAL, "s", 2, 2, 40,
                List.of(new StepSummary(20, 30, true, m, List.of(m, m)), new StepSummary(40, 45, true, m, List.of(m, m))), List.of());
        List<OptionId> options = List.of(OptionId.IMPERATIVE_VIRTUAL, OptionId.REACTOR_PLATFORM);
        var summaries = java.util.Map.of(OptionId.IMPERATIVE_VIRTUAL, summary);
        var rows = MetricRows.build(options, summaries, 1, -1);
        var step = rows.stream().filter(r -> r.label().startsWith("Step duration")).findFirst().orElseThrow();
        var total = rows.stream().filter(r -> r.label().startsWith("Scenario test time")).findFirst().orElseThrow();
        assertEquals("45", step.text()[0]);
        assertEquals("-", step.text()[1]);
        assertEquals("75", total.text()[0]);

        RepetitionResult r1 = new RepetitionResult(1, true, List.of(), 1, 1, 1, 1, List.of(), 1024, -1, -1, -1, 76.5);
        RepetitionResult r2 = new RepetitionResult(2, true, List.of(), 1, 1, 1, 1, List.of(), 1024, -1, -1, -1, 77.5);
        RepetitionResult old = new RepetitionResult(1, true, List.of(), 1, 1, 1, 1, List.of());
        var reps = java.util.Map.of(OptionId.IMPERATIVE_VIRTUAL, List.of(r1, r2), OptionId.REACTOR_PLATFORM, List.of(old));
        assertEquals("77.0", MetricRows.timingRows(options, reps, -1).get(0).text()[0]);
        assertEquals("77.5", MetricRows.timingRows(options, reps, 1).get(0).text()[0]);
        assertEquals("-", MetricRows.timingRows(options, reps, -1).get(0).text()[1]);
    }

    @Test
    void connectAndRequestTimeoutsAreSeparateRowsAndOldResultsStayReadable(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        StepMetrics now = new StepMetrics(100, 50, 50, 50, 100, 40, 10, 5, 0, 0.15, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 25, 15, 20, 5);
        assertEquals(25, now.timeoutsTotal());
        assertEquals(5, now.rejectedByAnswer());
        assertEquals(now.sent(), now.ok() + now.connectTimeouts() + now.requestTimeouts() + now.rejected() + now.httpErrors()
                + now.otherErrors() + now.toolErrors());
        assertFalse(Aggregator.isSustainable(new StepMetrics(100, 100, 100, 100, 100, 99, 0, 0, 0, 0, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0,
                0, 0, 0, 0, 1, 0, 0), 100, SustainableConfig.defaults()), "a connect timeout fails the step");

        java.nio.file.Path file = dir.resolve("old.json");
        java.nio.file.Files.writeString(file, "{\"sent\":100,\"ok\":40,\"timeouts\":10,\"rejected\":50,\"unableToConnect\":45}");
        StepMetrics old = Json.read(file, StepMetrics.class);
        assertEquals(10, old.requestTimeouts());
        assertEquals(null, old.connectTimeouts());
        assertEquals(null, old.timeoutsTotal());
        assertEquals(5, old.rejectedByAnswer());
        java.nio.file.Files.writeString(file, "{\"sent\":100,\"ok\":90,\"timeouts\":10}");
        assertEquals(10, Json.read(file, StepMetrics.class).timeoutsTotal());
        Json.write(file, now);
        assertEquals(now, Json.read(file, StepMetrics.class));
        assertFalse(java.nio.file.Files.readString(file).contains("unableToConnect"));
    }

    @Test
    void latencyIsNotShownOrHighlightedWithoutSuccessfulRequests() {
        StepMetrics none = new StepMetrics(10, 0, 0, 0, 100, 0, 100, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        StepMetrics some = new StepMetrics(10, 10, 10, 10, 100, 100, 0, 0, 0, 0, 100, 110, 120, 130, 105, 0, 0, 0, 0, 0, 0, 0, 0);
        List<OptionId> options = List.of(OptionId.IMPERATIVE_PLATFORM, OptionId.IMPERATIVE_VIRTUAL);
        var summaries = java.util.Map.of(
                OptionId.IMPERATIVE_PLATFORM, new OptionSummary(OptionId.IMPERATIVE_PLATFORM, "s", 1, 1, 0,
                        List.of(new StepSummary(10, 10, false, none, List.of(none))), List.of()),
                OptionId.IMPERATIVE_VIRTUAL, new OptionSummary(OptionId.IMPERATIVE_VIRTUAL, "s", 1, 1, 10,
                        List.of(new StepSummary(10, 10, true, some, List.of(some))), List.of()));
        var latencies = MetricRows.build(options, summaries, 0, -1).stream()
                .filter(r -> !r.group() && r.label().startsWith("Latency")).toList();
        assertEquals(5, latencies.size());
        for (var row : latencies) {
            assertEquals("-", row.text()[0], row.label());
            assertTrue(MetricRows.bestIndex(row) != 0, "an option without successes is never best");
        }
        assertEquals("100.0", latencies.get(0).text()[1]);
    }

    @Test
    void rejectedRequestsAreSummedShownSeparatelyAndMakeAStepUnsustainable() {
        StepMetrics clean = new StepMetrics(100, 100, 100, 100, 600, 600, 0, 0, 0, 0, 100, 110, 120, 130, 105, 3, 0.5, 80, 120, 40, 60, 3, 25, 0);
        StepMetrics shedding = new StepMetrics(100, 100, 100, 100, 600, 600, 0, 0, 0, 0, 100, 110, 120, 130, 105, 3, 0.5, 80, 120, 40, 60, 3, 25, 200);
        SustainableConfig limits = SustainableConfig.defaults();
        assertTrue(Aggregator.isSustainable(clean, 100, limits));
        assertFalse(Aggregator.isSustainable(shedding, 100, limits), "rejected requests are load the server did not take");

        OptionSummary summary = new OptionSummary(OptionId.IMPERATIVE_PLATFORM, "s", 1, 1, 0,
                List.of(new StepSummary(100, 6, false, shedding, List.of(shedding))), List.of());
        var rows = MetricRows.build(List.of(OptionId.IMPERATIVE_PLATFORM), java.util.Map.of(OptionId.IMPERATIVE_PLATFORM, summary), 0, -1);
        assertEquals("200", rows.stream().filter(r -> r.label().equals("Rejected (total)")).findFirst().orElseThrow().text()[0]);
        assertEquals("33.33", rows.stream().filter(r -> r.label().startsWith("Rejected rate")).findFirst().orElseThrow().text()[0]);
        // old 23-argument metrics (files written before) mean "nothing rejected"
        assertEquals(0, new StepMetrics(1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0).rejected());
    }
}
