package org.example.bench.model;

import java.util.ArrayList;
import java.util.List;

/** A load scenario: either a constant rate (STATIC) or a step load (SWEEP). */
public record ScenarioConfig(
        String name,
        Type type,
        int rate,                 // STATIC
        int durationSeconds,      // STATIC
        int startRate,            // SWEEP
        int endRate,              // SWEEP
        int step,                 // SWEEP
        int stepDurationSeconds,  // SWEEP
        int mockDelayMs) {

    public enum Type { STATIC, SWEEP }

    public record Step(int rate, int durationSeconds) { }

    public ScenarioConfig {
        if (type == null) type = Type.STATIC;
        if (mockDelayMs < 0) mockDelayMs = 0;
    }

    public static ScenarioConfig staticLoad(String name, int rate, int durationSeconds, int mockDelayMs) {
        return new ScenarioConfig(name, Type.STATIC, rate, durationSeconds, 0, 0, 0, 0, mockDelayMs);
    }

    public static ScenarioConfig sweep(String name, int startRate, int endRate, int step, int stepDurationSeconds, int mockDelayMs) {
        return new ScenarioConfig(name, Type.SWEEP, 0, 0, startRate, endRate, step, stepDurationSeconds, mockDelayMs);
    }

    /** Ordered load steps; a static scenario has exactly one. */
    public List<Step> steps() {
        List<Step> steps = new ArrayList<>();
        if (type == Type.STATIC) {
            steps.add(new Step(rate, durationSeconds));
        } else {
            for (int r = startRate; r <= endRate; r += step) {
                steps.add(new Step(r, stepDurationSeconds));
            }
        }
        return steps;
    }

    public int maxRate() {
        return steps().stream().mapToInt(Step::rate).max().orElse(0);
    }

    /** Problems with this scenario's values; empty if valid. */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (name == null || !name.matches("[A-Za-z0-9._-]+")) {
            errors.add("scenario name must be non-empty and use only letters, digits, '.', '_' or '-': " + name);
        }
        if (type == Type.STATIC) {
            if (rate <= 0) errors.add(name + ": rate must be > 0");
            if (durationSeconds <= 0) errors.add(name + ": durationSeconds must be > 0");
        } else {
            if (startRate <= 0) errors.add(name + ": startRate must be > 0");
            if (endRate < startRate) errors.add(name + ": endRate must be >= startRate");
            if (step <= 0) errors.add(name + ": step must be > 0");
            if (stepDurationSeconds <= 0) errors.add(name + ": stepDurationSeconds must be > 0");
        }
        return errors;
    }
}
