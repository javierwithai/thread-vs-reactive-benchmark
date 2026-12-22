package org.example.bench.model;

import java.util.List;

/**
 * What a run will do, computed from a {@link RunConfig} without starting anything. Shared by the "Create plan"
 * preview, the live progress panel and {@code plan.json}.
 */
public record Plan(
        List<PlanPhase> phases,
        double totalSeconds,
        boolean monitorInPath,       // verification run: the monitor server is in the request path
        List<String> errors,         // problems that make the run refuse to start
        List<String> warnings) {

    public Plan {
        phases = List.copyOf(phases);
        errors = errors == null ? List.of() : List.copyOf(errors);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public boolean wouldStart() { return errors.isEmpty(); }

    public Plan withChecks(List<String> newErrors, List<String> newWarnings) {
        return new Plan(phases, totalSeconds, monitorInPath, newErrors, newWarnings);
    }
}
