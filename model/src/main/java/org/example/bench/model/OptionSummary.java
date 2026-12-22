package org.example.bench.model;

import java.util.List;

/** Content of {@code out/<run>/<scenario>/<option>/summary.json}. */
public record OptionSummary(
        OptionId option,
        String scenario,
        int repetitions,
        int validRepetitions,
        double maxSustainableRate,   // 0 if no step was sustained
        List<StepSummary> steps,
        List<String> problems) { }
