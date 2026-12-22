# Task 02 - Progress panel in the bottom area of the Perform screen

## Problem
While a run is active the bottom area only says "Running...". There is no way to know which phase is executing,
what is done, or how long the rest takes.

## Decisions (accepted)
- Progress goes in the bottom area of `PerformPanel` (replaces the single "Running..." label; the bottom panel gets taller).
- The UI refreshes every **20 seconds**, not every second. Phase changes may show up to 20 s late; that is accepted.

## Design
1. **Phase plan** computed from the `RunConfig` before the run starts:
   - Preparation (validation, port check)
   - Calibration, one per distinct mock delay (about 3 s + `calibrationSeconds` + startup)
   - One phase per scenario x repetition x option, with sub-phases: starting JVMs, warm-up (`warmupSeconds`),
     measuring (sum of step durations), stopping
   - Writing summaries
2. **States**: NOT_STARTED, IN_PROGRESS, FINISHED, plus FAILED and SKIPPED (cancelled/aborted).
3. **Runner writes `progress.json`** (to the path passed with a new `--progress <file>` argument; the UI passes
   `out/.ui/progress.json`). Written to a temp file and renamed, only when a phase or sub-phase changes. It holds all
   phases with state and planned seconds, plus the start timestamp of the active (sub-)phase. Nothing is written
   from `LoadGenerator`, `ResourceSampler` or any code inside the measured window.
4. **UI**: a Swing timer every 20 s reads the file only if its modification time changed, and updates:
   - an overall line: "Phase 7 of 20, elapsed 12:30, about 31:00 remaining"
   - a table: phase, state, planned time; the active row shows its sub-phase and remaining time, computed from the
     phase start timestamp and the planned duration
5. **Remaining-time estimate** is approximate: unknown startup/shutdown overhead starts from a default and is
   replaced by the average observed in the run so far. The label says "about".
6. The timer stops when the run ends or the window is minimized; the final state (finished / failed / cancelled)
   stays visible.

## Integrity rules
- No animated or indeterminate progress bars; static text and a table only.
- Only changed cells repaint.
- No change to the load generator, sampler or servers.
- The existing generator `maxScheduleLag` check keeps flagging INVALID repetitions if anything disturbs the load.

## Acceptance
- Before starting, all phases show NOT_STARTED with planned durations.
- During a run the active phase is IN_PROGRESS and previous ones FINISHED; a failed repetition shows FAILED.
- The panel refreshes at most every 20 s and costs no measurable load.
- Integrity check: run the same config twice, once with the panel visible and once with the window minimized;
  schedule lag, CPU and p99 must be comparable.
- Cancelling marks the remaining phases SKIPPED.

## Status
Implemented (ProgressView, ProgressTracker, progress.json, 20 s refresh, --progress argument). Headless UI tests pass. The with/without-panel integrity comparison on a real long run was not performed.
