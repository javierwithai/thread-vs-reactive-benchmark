package org.example.bench.model;

import java.util.List;

/** Content of {@code progress.json}: the plan with the state of every phase, rewritten when a phase changes. */
public record Progress(
        String runId,
        String updatedAt,
        long runStartedEpochMs,
        boolean finished,
        boolean monitorInPath,
        List<PhaseState> phases) {

    public enum State { NOT_STARTED, IN_PROGRESS, FINISHED, FAILED, SKIPPED }

    /**
     * State of one phase. {@code subPhase} and {@code subPhaseStartedEpochMs} are set while it is in progress;
     * {@code actualSeconds} once it ended. {@code note} carries the failure reason.
     */
    public record PhaseState(
            String id,
            String label,
            State state,
            double plannedSeconds,
            String subPhase,
            double subPhasePlannedSeconds,
            long startedEpochMs,
            long subPhaseStartedEpochMs,
            double actualSeconds,
            String note) { }

    public Progress {
        phases = List.copyOf(phases);
    }
}
