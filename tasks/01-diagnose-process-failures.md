# Task 01 - Diagnose server/mock process failures and make memory configurable

## Problem
Runs sometimes fail with `IllegalStateException: server process died during the run` or with out-of-memory errors.
The message does not say why the process died, how to fix it, or how much memory was used and available.
Observed root cause in `out/` logs: `java.net.BindException: Address already in use` (stale JVM from an earlier or
cancelled run holds the stats port, answers `/stats` as "ready", and the new server dies unnoticed).

## Decisions (accepted)
- `-XX:+ExitOnOutOfMemoryError` is ON by default for server and mock JVMs.
- A busy port found by the pre-check ABORTS the whole run (status PARTIAL, problem names the port owner).

## Work items
1. **Explain deaths** (`ManagedProcess.explainDeath`): report exit code, cause, how to fix, last relevant log line,
   log path, configured heap, peak sampled heap, machine memory. Causes: heap OOM / GC overhead, cannot create native
   thread, Metaspace, direct buffer memory, port in use, exit 137 (OS kill), 143, 134 (JVM crash), unknown.
2. **Fail fast**: stop the load generator as soon as the server dies (warm-up and measured run); report death
   during startup, warm-up, run; also detect mock death.
3. **Port pre-check** before the run: loopback bind test of mock, server, stats and mock-count ports; on failure
   abort with the owning process (`lsof`) and advice (kill it or change `basePort`).
4. **Configurable memory**: new `server.mockHeap` (default `1g`, `-Xms` = half), validated like `server.heap`;
   UI field "Mock heap"; document in README (`server:` line).
5. **OOM exits the JVM**: add `-XX:+ExitOnOutOfMemoryError` to both JVM command lines.
6. **Heap limit in stats**: `heapMaxBytes` in `StatsServer` snapshot and `StatsClient.Snapshot`.
7. (Follow-up, not started) Record heap limit next to peak heap in `RepetitionResult`; optional pre-check/warning that
   `server.heap + mockHeap` fits in physical memory.

## Acceptance
- Killing the server mid-run (`kill -9`) yields a message with exit 137 cause and memory figures.
- A run with `server.heap` too small yields "ran out of Java heap (-Xmx..)" with fix advice.
- Starting a run while the ports are held aborts at once, naming the holder.
- UI and JSON config accept `mockHeap`; old configs without it still load (default 1g).

## Status
Items 1-6 implemented and verified (kill -9 mid-run, stale ports, unit tests in ManagedProcessTest). Item 7: heap limit is stored per repetition and the memory warning is in the plan check; planned-vs-actual on the results screen is not done.
