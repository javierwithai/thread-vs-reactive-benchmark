package org.example.bench.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/** Builds the metrics table shown by the UI: one row per metric, one column per option. */
public final class MetricRows {

    public enum Better { LOWER, HIGHER, NONE }

    /**
     * One table row. values[i] is NaN when the option has no data. {@code level} is the indentation; a {@code group} row
     * is a title without values.
     */
    public record Row(String label, Better better, double[] values, String[] text, int level, boolean group) {
        public Row(String label, Better better, double[] values, String[] text) {
            this(label, better, values, text, 0, false);
        }

        Row at(int newLevel) {
            return new Row(label, better, values, text, newLevel, group);
        }
    }

    private MetricRows() { }

    /** The grouped table without wall-clock times and monitor rows. */
    public static List<Row> build(List<OptionId> options, Map<OptionId, OptionSummary> summaries, int stepIndex, int repetition) {
        return build(options, summaries, Map.of(), stepIndex, repetition, false);
    }

    /**
     * @param repetition -1 for the merged values, otherwise the zero-based repetition
     * @param monitored  whether the run used the monitor server
     */
    public static List<Row> build(List<OptionId> options, Map<OptionId, OptionSummary> summaries,
                                  Map<OptionId, List<RepetitionResult>> repetitions, int stepIndex, int repetition,
                                  boolean monitored) {
        Table t = new Table(options, summaries, stepIndex, repetition);

        t.group("Throughput", 0);
        t.metric(1, "Achieved (req/s)", Better.HIGHER, "%.1f", StepMetrics::achievedRate);
        if (repetition < 0) {
            t.metric(1, "Min over repetitions (req/s)", Better.HIGHER, "%.1f", StepMetrics::achievedRateMin);
            t.metric(1, "Max over repetitions (req/s)", Better.HIGHER, "%.1f", StepMetrics::achievedRateMax);
        }
        t.metric(1, "Target (req/s)", Better.NONE, "%.0f", StepMetrics::targetRate);
        t.rows.add(scenarioRow(options, summaries, "Max sustainable rate (req/s)", OptionSummary::maxSustainableRate).at(1));

        t.group("Latency (successful requests only)", 0);
        t.metric(1, "Latency p50 (ms)", Better.LOWER, "%.1f", x -> latency(x, x.p50Ms()));
        t.metric(1, "Latency p95 (ms)", Better.LOWER, "%.1f", x -> latency(x, x.p95Ms()));
        t.metric(1, "Latency p99 (ms)", Better.LOWER, "%.1f", x -> latency(x, x.p99Ms()));
        t.metric(1, "Latency max (ms)", Better.LOWER, "%.1f", x -> latency(x, x.maxMs()));
        t.metric(1, "Latency mean (ms)", Better.LOWER, "%.1f", x -> latency(x, x.meanMs()));

        t.group("Request states", 0);
        t.metric(1, "Requests sent", Better.NONE, "%.0f", x -> x.sent());
        t.metric(2, "ok", Better.NONE, "%.0f", x -> x.ok());
        t.metric(2, "Timeouts (total)", Better.LOWER, "%.0f", x -> known(x.timeoutsTotal()));
        t.metric(3, "Connect timeouts", Better.LOWER, "%.0f", x -> known(x.connectTimeouts()));
        t.metric(3, "Request timeouts", Better.LOWER, "%.0f", x -> x.requestTimeouts());
        t.metric(2, "Rejected (total)", Better.LOWER, "%.0f", x -> x.rejected());
        t.metric(3, "Connection refused", Better.LOWER, "%.0f", x -> known(x.connectionRefused()));
        t.metric(3, "Rejected by answer (503/429)", Better.LOWER, "%.0f", x -> known(x.rejectedByAnswer()));
        t.metric(2, "HTTP errors", Better.LOWER, "%.0f", x -> x.httpErrors());
        t.metric(2, "Other errors", Better.LOWER, "%.0f", x -> x.otherErrors());
        t.metric(2, "Tool errors (runner limits, invalidates)", Better.NONE, "%.0f", x -> x.toolErrors());

        t.group("Request rates (% of requests sent)", 0);
        t.metric(1, "Success rate (%)", Better.HIGHER, "%.2f", x -> percent(x, (double) x.ok()));
        t.metric(1, "Non-success rate (%)", Better.LOWER, "%.2f", x -> percent(x, (double) (x.sent() - x.ok())));
        t.metric(2, "Timeout rate, total (%)", Better.LOWER, "%.2f", x -> percent(x, known(x.timeoutsTotal())));
        t.metric(3, "Connect timeout rate (%)", Better.LOWER, "%.2f", x -> percent(x, known(x.connectTimeouts())));
        t.metric(3, "Request timeout rate (%)", Better.LOWER, "%.2f", x -> percent(x, (double) x.requestTimeouts()));
        t.metric(2, "Rejected rate (%)", Better.LOWER, "%.2f", x -> percent(x, (double) x.rejected()));
        t.metric(2, "Error rate: request timeouts, HTTP and other errors (%)", Better.LOWER, "%.3f", x -> x.errorRate() * 100);

        t.group("Server resources", 0);
        t.metric(1, "CPU (cores used)", Better.LOWER, "%.2f", StepMetrics::cpuCores);
        t.metric(1, "Heap avg (MB)", Better.LOWER, "%.0f", StepMetrics::heapAvgMb);
        t.metric(1, "Heap max (MB)", Better.LOWER, "%.0f", StepMetrics::heapMaxMb);
        t.metric(1, "Platform threads avg", Better.LOWER, "%.0f", StepMetrics::threadsAvg);
        t.metric(1, "Platform threads max", Better.LOWER, "%.0f", StepMetrics::threadsMax);
        t.metric(1, "GC collections", Better.LOWER, "%.0f", StepMetrics::gcCount);
        t.metric(1, "GC time (ms)", Better.LOWER, "%.0f", StepMetrics::gcTimeMs);

        t.group("Load generator", 0);
        t.metric(1, "Generator max lag (ms)", Better.LOWER, "%.1f", StepMetrics::maxLagMs);

        t.group("Test time (no warm-up)", 0);
        t.rows.add(stepDurationRow(options, summaries, stepIndex).at(1));
        t.rows.add(scenarioRow(options, summaries, "Scenario test time, all steps (s)",
                s -> s.steps().stream().mapToDouble(StepSummary::durationSeconds).sum(), Better.NONE).at(1));
        if (!repetitions.isEmpty()) {
            for (Row r : timingRows(options, repetitions, repetition)) t.rows.add(r.at(1));
        }

        if (monitored) {
            t.group("Monitor (verification run)", 0);
            for (Row r : monitorRows(options, repetitions, repetition)) t.rows.add(r.at(1));
        }

        t.group("Problems", 0);
        t.rows.add(scenarioRow(options, summaries, "Problems (count)", s -> s.problems().size(), Better.LOWER).at(1));
        return t.rows;
    }

    /** Latency is measured on successful requests only; without any there is nothing to show (not 0, which would look best). */
    private static double latency(StepMetrics m, double ms) {
        return m.ok() == 0 ? Double.NaN : ms;
    }

    private static double known(Long v) {
        return v == null ? Double.NaN : v;
    }

    private static double percent(StepMetrics m, double part) {
        return m.sent() == 0 ? Double.NaN : 100.0 * part / m.sent();
    }

    private static final class Table {
        final List<Row> rows = new ArrayList<>();
        private final List<OptionId> options;
        private final Map<OptionId, OptionSummary> summaries;
        private final int stepIndex;
        private final int repetition;

        Table(List<OptionId> options, Map<OptionId, OptionSummary> summaries, int stepIndex, int repetition) {
            this.options = options;
            this.summaries = summaries;
            this.stepIndex = stepIndex;
            this.repetition = repetition;
        }

        void group(String title, int level) {
            double[] v = new double[options.size()];
            String[] t = new String[options.size()];
            java.util.Arrays.fill(v, Double.NaN);
            java.util.Arrays.fill(t, "");
            rows.add(new Row(title, Better.NONE, v, t, level, true));
        }

        void metric(int level, String label, Better better, String fmt, ToDoubleFunction<StepMetrics> f) {
            double[] v = new double[options.size()];
            String[] t = new String[options.size()];
            for (int i = 0; i < options.size(); i++) {
                StepMetrics m = metrics(summaries.get(options.get(i)), stepIndex, repetition);
                v[i] = m == null ? Double.NaN : f.applyAsDouble(m);
                t[i] = Double.isNaN(v[i]) ? "-" : format(fmt, v[i]);
            }
            rows.add(new Row(label, better, v, t, level, false));
        }
    }

    /**
     * Rows for runs made with the monitor server: what the monitor counted against what the generator sent (both
     * include warm-up), and the monitor's req/s over the measured window. Only repetitions that have monitor data are
     * used. {@code repetition} is -1 for the mean over repetitions, otherwise the zero-based repetition (matching
     * {@code repetitions.get(option)} order, i.e. repetition numbers 1, 2, ...).
     */
    public static List<Row> monitorRows(List<OptionId> options, Map<OptionId, List<RepetitionResult>> repetitions, int repetition) {
        String suffix = repetition < 0 ? " (mean of repetitions)" : "";
        List<Row> rows = new ArrayList<>();
        rows.add(monitorRow(options, repetitions, repetition, "Monitor: requests counted, incl. warm-up" + suffix, Better.NONE, "%.0f",
                r -> r.monitorRequests()));
        rows.add(monitorRow(options, repetitions, repetition, "Generator: requests sent, incl. warm-up" + suffix, Better.NONE, "%.0f",
                r -> r.totalSent()));
        rows.add(monitorRow(options, repetitions, repetition, "Generator sent minus monitor counted (should be 0)" + suffix, Better.NONE, "%.1f",
                r -> r.totalSent() - r.monitorRequests()));
        rows.add(monitorRow(options, repetitions, repetition, "Monitor: throughput average (req/s)" + suffix, Better.NONE, "%.1f",
                RepetitionResult::monitorAvgRps));
        rows.add(monitorRow(options, repetitions, repetition, "Monitor: throughput peak second (req/s)" + suffix, Better.NONE, "%.0f",
                RepetitionResult::monitorPeakRps));
        return rows;
    }

    private static Row monitorRow(List<OptionId> options, Map<OptionId, List<RepetitionResult>> repetitions, int repetition,
                                  String label, Better better, String fmt, ToDoubleFunction<RepetitionResult> f) {
        return repetitionRow(options, repetitions, repetition, label, better, fmt, r -> r.monitorRequests() >= 0, f);
    }

    private static Row repetitionRow(List<OptionId> options, Map<OptionId, List<RepetitionResult>> repetitions, int repetition,
                                     String label, Better better, String fmt,
                                     java.util.function.Predicate<RepetitionResult> hasData, ToDoubleFunction<RepetitionResult> f) {
        double[] v = new double[options.size()];
        String[] t = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            List<RepetitionResult> all = repetitions.getOrDefault(options.get(i), List.of()).stream()
                    .filter(hasData).toList();
            List<RepetitionResult> used = repetition < 0 ? all
                    : all.stream().filter(r -> r.repetition() == repetition + 1).toList();
            // monitorAvgRps / monitorPeakRps are -1 when the window was shorter than one whole second
            List<Double> values = used.stream().mapToDouble(f).boxed().filter(d -> d >= 0 || label.contains("minus")).toList();
            v[i] = values.isEmpty() ? Double.NaN : values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
            t[i] = Double.isNaN(v[i]) ? "-" : format(fmt, v[i]);
        }
        return new Row(label, better, v, t);
    }

    /** Configured duration of the selected step (the generator holds each step for exactly this long). */
    private static Row stepDurationRow(List<OptionId> options, Map<OptionId, OptionSummary> summaries, int stepIndex) {
        double[] v = new double[options.size()];
        String[] t = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            OptionSummary s = summaries.get(options.get(i));
            boolean has = s != null && stepIndex >= 0 && stepIndex < s.steps().size();
            v[i] = has ? s.steps().get(stepIndex).durationSeconds() : Double.NaN;
            t[i] = has ? format("%.0f", v[i]) : "-";
        }
        return new Row("Step duration, configured (s)", Better.NONE, v, t);
    }

    /**
     * Recorded wall-clock time of the measured steps (no warm-up, including the final wait for in-flight responses),
     * per repetition ({@code repetition} >= 0) or the mean over repetitions (-1). "-" for results recorded before it
     * was stored.
     */
    public static List<Row> timingRows(List<OptionId> options, Map<OptionId, List<RepetitionResult>> repetitions, int repetition) {
        String suffix = repetition < 0 ? " (mean of repetitions)" : "";
        return List.of(repetitionRow(options, repetitions, repetition,
                "Test time measured, wall-clock (s)" + suffix, Better.NONE, "%.1f",
                r -> r.measuredWallSeconds() > 0, RepetitionResult::measuredWallSeconds));
    }

    private static Row scenarioRow(List<OptionId> options, Map<OptionId, OptionSummary> summaries, String label,
                                   ToDoubleFunction<OptionSummary> f) {
        return scenarioRow(options, summaries, label, f, Better.HIGHER);
    }

    private static Row scenarioRow(List<OptionId> options, Map<OptionId, OptionSummary> summaries, String label,
                                   ToDoubleFunction<OptionSummary> f, Better better) {
        double[] v = new double[options.size()];
        String[] t = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            OptionSummary s = summaries.get(options.get(i));
            v[i] = s == null ? Double.NaN : f.applyAsDouble(s);
            t[i] = s == null ? "-" : format("%.0f", v[i]);
        }
        return new Row(label, better, v, t);
    }

    private static StepMetrics metrics(OptionSummary s, int stepIndex, int repetition) {
        if (s == null || stepIndex < 0 || stepIndex >= s.steps().size()) return null;
        StepSummary step = s.steps().get(stepIndex);
        if (repetition < 0) return step.merged();
        return repetition < step.repetitions().size() ? step.repetitions().get(repetition) : null;
    }

    private static String format(String fmt, double v) {
        return String.format(Locale.ROOT, fmt, v);
    }

    /** Index of the best value in a row, or -1 when there is nothing to highlight (ties included). */
    public static int bestIndex(Row row) {
        if (row.better() == Better.NONE) return -1;
        int best = -1;
        int ties = 0;
        for (int i = 0; i < row.values().length; i++) {
            double v = row.values()[i];
            if (Double.isNaN(v)) continue;
            if (best < 0) {
                best = i;
                ties = 1;
            } else {
                double b = row.values()[best];
                if (v == b) {
                    ties++;
                } else if ((row.better() == Better.LOWER && v < b) || (row.better() == Better.HIGHER && v > b)) {
                    best = i;
                    ties = 1;
                }
            }
        }
        return ties == 1 ? best : -1;
    }
}
