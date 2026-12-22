package org.example.bench.runner;

import org.example.bench.model.Json;
import org.example.bench.model.Plan;
import org.example.bench.model.PlanPhase;
import org.example.bench.model.Progress;
import org.example.bench.model.Progress.PhaseState;
import org.example.bench.model.Progress.State;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes {@code progress.json} when a phase or sub-phase changes (never from inside the measured window's hot code:
 * calls happen on the runner's main thread between and around the load, and from the shutdown hook).
 * A write failure never fails the run.
 */
final class ProgressTracker {

    private final String runId;
    private final boolean monitorInPath;
    private final List<Path> files;
    private final long startedMs = System.currentTimeMillis();
    private final Map<String, PhaseState> states = new LinkedHashMap<>();
    private boolean finished;

    ProgressTracker(Plan plan, String runId, List<Path> files) {
        this.runId = runId;
        this.monitorInPath = plan.monitorInPath();
        this.files = List.copyOf(files);
        for (PlanPhase p : plan.phases()) {
            states.put(p.id(), new PhaseState(p.id(), p.label(), State.NOT_STARTED, p.plannedSeconds(), null, 0, 0, 0, 0, null));
        }
        write();
    }

    synchronized void start(String id) {
        PhaseState s = states.get(id);
        if (s == null || finished) return;
        long now = System.currentTimeMillis();
        states.put(id, new PhaseState(id, s.label(), State.IN_PROGRESS, s.plannedSeconds(), null, 0, now, now, 0, null));
        write();
    }

    synchronized void sub(String id, String name, double plannedSeconds) {
        PhaseState s = states.get(id);
        if (s == null || finished) return;
        states.put(id, new PhaseState(id, s.label(), s.state(), s.plannedSeconds(), name, plannedSeconds,
                s.startedEpochMs(), System.currentTimeMillis(), 0, s.note()));
        write();
    }

    synchronized void finish(String id, String note) {
        end(id, State.FINISHED, note);
    }

    synchronized void fail(String id, String note) {
        end(id, State.FAILED, note);
    }

    private void end(String id, State state, String note) {
        PhaseState s = states.get(id);
        if (s == null || finished) return;
        double actual = s.startedEpochMs() == 0 ? 0 : (System.currentTimeMillis() - s.startedEpochMs()) / 1000.0;
        states.put(id, new PhaseState(id, s.label(), state, s.plannedSeconds(), null, 0, s.startedEpochMs(), 0, actual, note));
        write();
    }

    /** Marks everything that did not finish as SKIPPED and the run as finished. */
    synchronized void close() {
        if (finished) return;
        for (PhaseState s : new ArrayList<>(states.values())) {
            if (s.state() == State.NOT_STARTED || s.state() == State.IN_PROGRESS) {
                states.put(s.id(), new PhaseState(s.id(), s.label(), State.SKIPPED, s.plannedSeconds(), null, 0,
                        s.startedEpochMs(), 0, 0, s.state() == State.IN_PROGRESS ? "interrupted" : null));
            }
        }
        finished = true;
        write();
    }

    private void write() {
        Progress p = new Progress(runId, Instant.now().toString(), startedMs, finished, monitorInPath,
                new ArrayList<>(states.values()));
        for (Path f : files) {
            try {
                Json.write(f, p);
            } catch (RuntimeException ignored) {
                // progress is informational; never disturb the run
            }
        }
    }
}
