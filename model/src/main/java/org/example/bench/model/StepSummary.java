package org.example.bench.model;

import java.util.List;

/** One step merged over the valid repetitions, plus the single-repetition values. */
public record StepSummary(
        int rate,
        int durationSeconds,
        boolean sustainable,
        StepMetrics merged,
        List<StepMetrics> repetitions) { }
