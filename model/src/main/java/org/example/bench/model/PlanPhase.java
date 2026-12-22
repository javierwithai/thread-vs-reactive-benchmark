package org.example.bench.model;

import java.util.List;

/**
 * One line of the plan. {@code subPhases} are the planned seconds of its parts (for a run phase: start JVMs,
 * warm-up, measure, stop).
 */
public record PlanPhase(
        String id,
        Kind kind,
        String label,
        String scenario,           // null unless kind == RUN
        int repetition,            // 0 unless kind == RUN
        OptionId option,           // null unless kind == RUN
        double plannedSeconds,
        List<SubPhase> subPhases) {

    public enum Kind { PREPARATION, CALIBRATION, RUN, SUMMARY }

    public record SubPhase(String name, double plannedSeconds) { }

    public PlanPhase {
        subPhases = subPhases == null ? List.of() : List.copyOf(subPhases);
    }
}
