# Task 03 - "Create plan" button (preview the plan without executing it)

## Goal
A "Create plan" button on the Perform screen, next to Run and Cancel. It builds and shows the phase plan for the
current form values but starts nothing: no JVMs, no load, no `out/<runId>` directory.

## Decisions (accepted)
- The plan check also runs configuration validation, warnings and the port check, so the plan says whether the run
  would start.
- When Run is pressed, the plan is stored with the run as `plan.json` in the run directory, so planned and actual
  durations can be compared afterwards.

## Design
1. **Plan builder**: a pure function `RunConfig -> Plan` (list of phases with planned seconds), no process control and
   no side effects. It lives where both the runner and the UI can use it (model module). Task 02 reuses it, so the
   preview and the live progress panel cannot disagree. If this task is done first, task 02 consumes the builder.
2. **Phases**: preparation, calibration (one per distinct mock delay), one phase per scenario x repetition x option
   with sub-phases (start JVMs, warm-up, measure, stop), writing summaries. Option order uses the same seeded shuffle
   as the real run (`seed + 1000 * scenarioIndex + repetition`), so the preview matches the execution.
3. **Display**: the plan fills the bottom-area table of task 02 (all rows NOT_STARTED, planned time per row, total
   planned time). The total is approximate; startup/shutdown overhead is estimated and the label says "about".
4. **Checks shown with the plan**:
   - validation errors from `RunConfig.validate()`
   - port pre-check (loopback bind test of the four ports, owner via `lsof`), as in task 01
   - warnings: `server.heap + mockHeap` vs physical memory, open-files limit (`ulimit -n`)
   - a plan with errors is shown but marked "would not start", with the reasons
5. **Persisting**: on Run, the runner writes `plan.json` next to `config.json` in the run directory. Results can later
   show planned vs actual durations (follow-up, not part of this task).
6. **Optional, not in scope**: a "Save plan" export button.

## Integrity rules
- Creating a plan binds ports only briefly for the check and releases them at once.
- It never starts a process and never writes under `out/`.
- Disabled while a run is active.

## Acceptance
- The button shows the plan with phase count, per-phase planned time and total, without starting any process
  (verify with `ps` and an empty `out/`).
- Two plans for the same config show the same option order, and the real run executes in that order.
- A config with an invalid scenario, a busy port or too little memory is flagged in the plan with the reason.
- After pressing Run, `plan.json` exists in the run directory and matches what was previewed.

## Status
Implemented (PlanBuilder in model, Preflight in runner, Create plan button, plan.json). "Save plan" export left out as agreed.
