# Task 04 - Monitor server (verification proxy between the generator and the tested server)

## Goal
An optional, independent "monitor" process that sits between the load generator and the tested option:

    generator -> monitor server -> tested option

Its only purpose is to verify that what we do is correct. It interferes with measurement (extra hop), so runs made
with it are verification runs. When it is not used, the run behaves exactly as before.

## Decisions (accepted)
- A run made with the monitor is **flagged** in `run.json`, the results screen and the plan preview, so its numbers
  are never mixed up with uninterfered data.
- The monitor's target comes from a **CLI argument**; the runner only verifies it matches.

## Monitor module (`monitor`, new Maven module)
1. Separate JVM, like the mock and the servers. JDK only: `HttpServer` with a virtual-thread executor and
   `HttpClient`. Add the module to the root `pom.xml`, copy dependencies to `target/lib` like the other modules.
2. **Start it yourself** (after `./build.sh`), via a new script `run-monitor.sh`:

       ./run-monitor.sh --listen 18100 --target 18002

   `--listen` is the port the generator connects to; `--target` is the tested server's port and defaults to
   `basePort + 2` (18002 with the default config).
3. **Forwarding**: method, path, query, headers and body go to the target; status, headers and body come back to the
   caller. Target unreachable -> respond 502 and count an error.
4. **Measures** (for now): total request count, error count, throughput in req/s kept as per-second buckets so the
   average and peak over any window can be computed.
5. **Console**: prints one line every 5 s with the count and current req/s.
6. **Stats endpoint**: `GET /__monitor/stats` returns counters, per-second buckets, start time and the configured
   target port. The `/__monitor/` prefix cannot clash with `/forward`.

## Runner and UI
1. `RunConfig.monitorPort` (0 = off, default). UI field "Monitor port", empty = off; old configs still load.
2. **Off**: the generator targets `serverPort` through the same code path as today; nothing else changes.
3. **On**: for the options' runs the generator targets `monitorPort`. Calibration still goes generator -> mock
   directly.
4. **Pre-run checks** (also part of the plan check in task 03): the monitor answers on `monitorPort`, its reported
   target equals this run's `serverPort`, and `monitorPort` is none of the runner's four ports. Otherwise abort with a
   clear message.
5. **Cross-check**: read the monitor count before and after the measured run; compare generator sent, monitor count,
   server received and mock received. A mismatch beyond the existing tolerance is a problem and makes the repetition
   INVALID.
6. **Results**: store the monitor's request count and average (and peak) req/s in the repetition result; show them on
   the results screen. Runs with the monitor carry a visible "verification run, monitor in the path" flag.

## Integrity rules
- No monitor port configured means no behavior change at all, including no extra requests or checks.
- The monitor never sits in the calibration path.
- The monitor is never started or stopped by the runner; it is a separate, user-controlled process.

## Acceptance
- With the monitor off, results and logs are identical in structure to before.
- With the monitor on, the monitor's console and `/__monitor/stats` show a count equal to generator sent and a req/s
  close to the configured rate.
- Wrong `--target`, monitor not running, or `monitorPort` clashing with a runner port aborts with a clear message.
- Killing the tested server mid-run makes the monitor count errors (502) and the runner report the server death (task 01).
- Runs with the monitor are clearly flagged in `run.json`, the plan and the results screen.

## Status
Implemented (monitor module, run-monitor.sh, Monitor port field, pre-run checks, cross-check, flags). Verified with a real run: monitor count 100 = generator sent, 20.0 req/s.
