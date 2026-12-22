package org.example.bench.model;

import java.util.List;

/** Content of {@code out/<run>/run.json}. */
public record RunInfo(
        String id,
        Status status,
        String startedAt,
        String endedAt,
        RunConfig config,
        Environment environment,
        List<CalibrationResult> calibrations,
        List<String> problems) {

    public enum Status { RUNNING, COMPLETE, PARTIAL, CANCELLED, INVALID, CRASHED }

    public RunInfo withStatus(Status newStatus, String end, List<String> newProblems) {
        return new RunInfo(id, newStatus, startedAt, end, config, environment, calibrations, newProblems);
    }
}
