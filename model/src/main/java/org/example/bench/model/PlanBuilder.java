package org.example.bench.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

/**
 * Pure function {@code RunConfig -> Plan}: no processes, no files, no ports. The runner uses
 * {@link #optionOrder} for the real execution so the preview always matches what runs.
 */
public final class PlanBuilder {

    /** Typical time to start a fresh mock + server JVM and have them ready (the real limit is 90 s). */
    public static final double START_SECONDS = 8;
    /** Typical time to stop both JVMs and let sockets settle. */
    public static final double STOP_SECONDS = 4;
    /** Settle time after the load ends (the runner sleeps 0.7 s and reads the final counters). */
    public static final double DRAIN_SECONDS = 2;
    public static final double CALIBRATION_START_SECONDS = 5;
    public static final double PREPARATION_SECONDS = 2;
    public static final double SUMMARY_SECONDS = 2;

    public static final String SUB_START = "starting JVMs";
    public static final String SUB_WARMUP = "warm-up";
    public static final String SUB_SETTLE = "settle (wait for idle)";
    public static final String SUB_MEASURE = "measuring";
    public static final String SUB_STOP = "stopping";

    private PlanBuilder() { }

    /** Order in which the options run for one scenario and repetition (seeded, identical in the real run). */
    public static List<OptionId> optionOrder(RunConfig config, int scenarioIndex, int repetition) {
        List<OptionId> order = new ArrayList<>(config.options());
        Collections.shuffle(order, new Random(config.seed() + 1000L * scenarioIndex + repetition));
        return order;
    }

    public static String calibrationId(int delayMs) { return "calibration-" + delayMs + "ms"; }

    public static String runId(String scenario, int repetition, OptionId option) {
        return scenario + "/rep-" + repetition + "/" + option.propertyValue();
    }

    /** The shortest wait for an idle server; an overloaded server takes longer, up to the limit. */
    public static double plannedSettle(RunConfig config, ScenarioConfig scenario) {
        return Math.min(RunConfig.idleWindowSeconds(scenario.mockDelayMs()), config.settleLimitSeconds());
    }

    public static Plan build(RunConfig config) {
        List<PlanPhase> phases = new ArrayList<>();
        phases.add(new PlanPhase("preparation", PlanPhase.Kind.PREPARATION, "Preparation (checks)", null, 0, null,
                PREPARATION_SECONDS, List.of()));

        for (int delay : new TreeSet<>(config.scenarios().stream().map(ScenarioConfig::mockDelayMs).toList())) {
            double secs = CALIBRATION_START_SECONDS + config.calibrationWarmupSeconds() + config.calibrationSeconds() + DRAIN_SECONDS;
            phases.add(new PlanPhase(calibrationId(delay), PlanPhase.Kind.CALIBRATION,
                    "Calibration, mock delay " + delay + " ms", null, 0, null, secs, List.of()));
        }

        for (int si = 0; si < config.scenarios().size(); si++) {
            ScenarioConfig sc = config.scenarios().get(si);
            double measure = sc.steps().stream().mapToDouble(ScenarioConfig.Step::durationSeconds).sum();
            for (int rep = 1; rep <= config.repetitions(); rep++) {
                for (OptionId option : optionOrder(config, si, rep)) {
                    List<PlanPhase.SubPhase> subs = new ArrayList<>();
                    subs.add(new PlanPhase.SubPhase(SUB_START, START_SECONDS));
                    subs.add(new PlanPhase.SubPhase(SUB_WARMUP, config.warmupSeconds()));
                    if (config.settleLimitSeconds() > 0) subs.add(new PlanPhase.SubPhase(SUB_SETTLE, plannedSettle(config, sc)));
                    subs.add(new PlanPhase.SubPhase(SUB_MEASURE, measure + DRAIN_SECONDS));
                    subs.add(new PlanPhase.SubPhase(SUB_STOP, STOP_SECONDS));
                    double total = subs.stream().mapToDouble(PlanPhase.SubPhase::plannedSeconds).sum();
                    phases.add(new PlanPhase(runId(sc.name(), rep, option), PlanPhase.Kind.RUN,
                            sc.name() + ", repetition " + rep + "/" + config.repetitions() + ", " + option.label(),
                            sc.name(), rep, option, total, subs));
                }
            }
        }
        phases.add(new PlanPhase("summary", PlanPhase.Kind.SUMMARY, "Write summaries", null, 0, null,
                SUMMARY_SECONDS, List.of()));
        double total = phases.stream().mapToDouble(PlanPhase::plannedSeconds).sum();
        return new Plan(phases, total, config.monitorEnabled(), config.validate(), List.of());
    }
}
