package org.example.bench.model;

import org.HdrHistogram.Histogram;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.DoubleStream;

/** Merges repetitions into one {@link OptionSummary}. Percentiles come from merged histograms, never averaged. */
public final class Aggregator {

    private Aggregator() { }

    public static boolean isSustainable(StepMetrics m, int mockDelayMs, SustainableConfig cfg) {
        return m.sent() > 0
                && m.rejected() == 0
                && (m.connectTimeouts() == null || m.connectTimeouts() == 0)
                && m.toolErrors() == 0
                && m.errorRate() <= cfg.maxErrorRate()
                && m.p99Ms() <= mockDelayMs + cfg.maxP99OverheadMs()
                && m.achievedRate() >= cfg.minAchievedRatio() * m.targetRate();
    }

    public static OptionSummary summarize(OptionId option, ScenarioConfig scenario,
                                          List<RepetitionResult> results, int plannedRepetitions,
                                          SustainableConfig sustainable) {
        List<String> problems = new ArrayList<>();
        List<RepetitionResult> valid = results.stream().filter(RepetitionResult::valid).toList();
        for (RepetitionResult r : results) {
            for (String p : r.problems()) problems.add("repetition " + r.repetition() + ": " + p);
        }
        if (results.size() < plannedRepetitions) {
            problems.add("only " + results.size() + " of " + plannedRepetitions + " repetitions ran");
        }
        List<RepetitionResult> used = valid.isEmpty() ? results : valid;
        if (valid.isEmpty() && !results.isEmpty()) {
            problems.add("no valid repetition; the summary uses invalid data");
        }
        List<StepSummary> steps = new ArrayList<>();
        double maxSustainable = 0;
        int stepCount = used.stream().mapToInt(r -> r.steps().size()).min().orElse(0);
        for (int i = 0; i < stepCount; i++) {
            List<StepResult> reps = new ArrayList<>();
            for (RepetitionResult r : used) reps.add(r.steps().get(i));
            StepMetrics merged = merge(reps);
            boolean ok = isSustainable(merged, scenario.mockDelayMs(), sustainable);
            if (ok) maxSustainable = Math.max(maxSustainable, merged.targetRate());
            steps.add(new StepSummary(reps.get(0).rate(), reps.get(0).durationSeconds(), ok, merged,
                    reps.stream().map(StepResult::metrics).toList()));
        }
        return new OptionSummary(option, scenario.name(), results.size(), valid.size(), maxSustainable, steps, problems);
    }

    static StepMetrics merge(List<StepResult> reps) {
        Histogram all = Latency.newHistogram();
        for (StepResult r : reps) {
            if (r.histogram() != null && !r.histogram().isEmpty()) all.add(Latency.decode(r.histogram()));
        }
        List<StepMetrics> ms = reps.stream().map(StepResult::metrics).toList();
        long sent = ms.stream().mapToLong(StepMetrics::sent).sum();
        long ok = ms.stream().mapToLong(StepMetrics::ok).sum();
        long requestTimeouts = ms.stream().mapToLong(StepMetrics::requestTimeouts).sum();
        long http = ms.stream().mapToLong(StepMetrics::httpErrors).sum();
        long other = ms.stream().mapToLong(StepMetrics::otherErrors).sum();
        double errorRate = sent == 0 ? 0 : (double) (requestTimeouts + http + other) / sent;
        boolean hasData = all.getTotalCount() > 0;
        return new StepMetrics(
                ms.get(0).targetRate(),
                avg(ms.stream().mapToDouble(StepMetrics::achievedRate)),
                ms.stream().mapToDouble(StepMetrics::achievedRate).min().orElse(0),
                ms.stream().mapToDouble(StepMetrics::achievedRate).max().orElse(0),
                sent, ok, requestTimeouts, http, other, errorRate,
                hasData ? Latency.ms(all, 50) : 0,
                hasData ? Latency.ms(all, 95) : 0,
                hasData ? Latency.ms(all, 99) : 0,
                hasData ? all.getMaxValue() / 1000.0 : 0,
                hasData ? all.getMean() / 1000.0 : 0,
                ms.stream().mapToDouble(StepMetrics::maxLagMs).max().orElse(0),
                avg(ms.stream().mapToDouble(StepMetrics::cpuCores)),
                avg(ms.stream().mapToDouble(StepMetrics::heapAvgMb)),
                ms.stream().mapToDouble(StepMetrics::heapMaxMb).max().orElse(0),
                avg(ms.stream().mapToDouble(StepMetrics::threadsAvg)),
                ms.stream().mapToDouble(StepMetrics::threadsMax).max().orElse(0),
                avg(ms.stream().mapToDouble(StepMetrics::gcCount)),
                avg(ms.stream().mapToDouble(StepMetrics::gcTimeMs)),
                ms.stream().mapToLong(StepMetrics::rejected).sum(),
                sumIfKnown(ms, StepMetrics::connectTimeouts),
                sumIfKnown(ms, StepMetrics::connectionRefused),
                ms.stream().mapToLong(StepMetrics::toolErrors).sum(),
                sumIfKnown(ms, StepMetrics::unableToConnect));
    }

    /** Null as soon as one value is unknown. */
    private static Long sumIfKnown(List<StepMetrics> ms, java.util.function.Function<StepMetrics, Long> f) {
        long total = 0;
        for (StepMetrics x : ms) {
            Long v = f.apply(x);
            if (v == null) return null;
            total += v;
        }
        return total;
    }

    private static double avg(DoubleStream s) {
        return s.average().orElse(0);
    }
}
