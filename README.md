# Concurrency benchmark

Compares thread technology (platform / virtual) x programming style (imperative / CompletableFuture / Reactor)
for a service that forwards each request to a slow downstream service. See `spec.md` for the requirements and
`questions.md` for every decision taken while building it (read it, you may want to change some).

```
load generator -> our server (Spring Boot) -> mock server (MockServer, fixed delay)
```

## Build and run
```
./build.sh                       # build + fast tests (uses the Maven cached in ~/.m2 if mvn is not on the PATH)
./run-ui.sh                      # Swing UI: "See results" / "Perform tests"
./run-bench.sh configs/smoke.json   # same run without the UI (about 2 minutes)
mvn -pl runner test -Dtest=RunFromConfigTest -Dbench.config=configs/smoke.json   # same, as a JUnit test
```
Results go to `out/<timestamp>/`. Do not use the computer while a run is in progress.

## The six options
| | platform threads | virtual threads |
|---|---|---|
| imperative | MVC, Tomcat pool (`server.maxThreads`), blocking call | MVC, Tomcat virtual thread per request, blocking call |
| CompletableFuture | MVC, `supplyAsync` + blocking call on a fixed pool (`server.maxThreads`) | same, virtual thread per task |
| Reactor | WebFlux, WebClient, all on Netty event loops | same pipeline, continued on virtual threads (`publishOn`) |

One package per option: `server-mvc/.../{imperative,completablefuture}/{platform,virtual}` and
`server-webflux/.../reactor/{platform,virtual}`.

## Modules
| module | content |
|---|---|
| `model` | configuration, results, aggregation (HdrHistogram merge), `out/` layout, metric table rows |
| `server-support` | request counter and stats endpoint (own port/thread) used by both servers |
| `mock` | MockServer launcher (`GET /mock` after a fixed delay, plus `/count`) |
| `server-mvc`, `server-webflux` | the servers under test |
| `runner` | open-model load generator, process control, calibration, orchestration, CLI |
| `ui` | Swing application |

## Configuration (JSON, see `configs/`)
```
name, repetitions (3), warmupSeconds (30), seed (42), generatorThreads (2), calibrationWarmupSeconds (15), calibrationSeconds (10),
settleMaxSeconds (60, 0 = off),
maxScheduleLagMs (500), basePort (18000), monitorPort (0 = off), options (default: all six)
server:      maxThreads (200), clientMaxConnections (10000), requestTimeoutMs (30000),
             connectTimeoutMs (1000), tomcatMaxConnections (10000), tomcatAcceptCount (1000), heap ("1g"), mockHeap ("1g"), runnerHeap ("2g"), jvmArgs []
sustainable: maxErrorRate (0.001), maxP99OverheadMs (500), minAchievedRatio (0.95)
scenarios:   STATIC: rate, durationSeconds, mockDelayMs
             SWEEP:  startRate, endRate, step, stepDurationSeconds, mockDelayMs
```
Unknown fields are rejected so typos are caught.

## Monitor server (verification runs)
An optional proxy between the generator and the tested server (`generator -> monitor -> server`). It forwards requests
and responses and counts requests and req/s, so you can check that what the runner reports is right. It adds a hop,
so runs made with it are flagged as verification runs and are not comparable with normal runs.
```
./build.sh
./run-monitor.sh --listen 18100 --target 18002      # target = basePort + 2 (18002 for the default basePort)
```
Then set "Monitor port" to 18100 in the UI (or `monitorPort` in the JSON). The runner checks before starting that the
monitor answers and forwards to this run's server port, and cross-checks generator sent == monitor count == server
received. Stats: `GET http://127.0.0.1:18100/__monitor/stats`. The results screen adds monitor rows for such runs
(requests counted vs generator sent, average and peak req/s). With the field empty nothing changes.

## Plan, progress and failures
- **Create plan** (Perform screen) shows every phase with its planned time and total, plus validation errors, a busy
  port, memory and open-files warnings, without starting anything. The same plan is written to `plan.json` in the run.
- While running, the bottom area shows each phase (NOT STARTED / IN PROGRESS / FINISHED / FAILED / SKIPPED) and the time
  left, refreshed every 20 s from `progress.json` (also in the run directory).
- When a server or mock JVM dies, the message gives the exit code, the likely cause (heap, threads, Metaspace, direct
  memory, port in use, SIGKILL), how to fix it, heap limit vs peak use vs machine memory, and the log path. JVMs run
  with `-XX:+ExitOnOutOfMemoryError` so an out-of-memory error is never hidden. Memory is set with `server.heap` and
  `server.mockHeap`. If a port of the run is busy (usually a JVM left over from a killed run) the run aborts at once.

## When the runner itself fails
The runner (load generator) is a separate JVM started by the UI with `-Xmx` = `server.runnerHeap`. If the server cannot keep
up, requests wait in the generator until answered or until the request timeout (rate x request timeout of them), which costs memory: size
the runner heap for it. If the runner process still dies (for example out of memory), the UI marks the run CRASHED with the cause, the heap, and how to fix it (shown
under Problems in 'See results'), and stops the mock/server JVMs it left behind (recorded in `children.pids` in the run
folder). Runs left as RUNNING by an older crash are repaired the same way when 'See results' is opened.

## What happens to each request
The generator never queues, delays or drops requests: every request is sent on schedule. Two timeouts apply to it:
`connectTimeoutMs` (default 1000, to establish the connection; keep it below the other) and `requestTimeoutMs` (to get
the answer). Each request ends in exactly one of:
- **ok**
- **connect timeout**: not connected within the connect timeout, which is what a full server looks like. 1 s is strict: a
  short burst that would have connected on a retry counts too.
- **request timeout**: connected, but no answer within the request timeout.
- **rejected**: connection refused, or HTTP 503/429 (502 with the monitor).
- **HTTP error** or **other error**.
- **tool error**: the runner itself ran out of open files or local ports. The repetition is INVALID. Raise `ulimit -n`
  or lower rate/limits. "Create plan" warns when the worst case of pending requests (connection limit + accept count +
  rate x connect timeout) is near those limits.

The error rate is request timeouts + HTTP errors + other errors. A step with any connect timeout, rejection or tool error
is not sustainable. `tomcatMaxConnections` and `tomcatAcceptCount` apply to the Tomcat options and, equally, to the
Netty (Reactor) options. The results table groups these counts and rates; latency covers successful requests only and shows "-"
when there are none.

## What a run does
1. **Calibration** (per mock delay): generator -> mock directly at the highest rate, after warming up the fresh mock. If
   it fails, the tooling is the limit, not the options; the run is flagged INVALID. Latency percentiles, p99 by second,
   CPU, garbage collection and a likely cause are recorded (log and results screen).
2. For each scenario, for each repetition, for each option (random but seeded order): start a fresh mock JVM and a
   fresh server JVM, warm up (discarded), wait until the server is idle (server and mock request counts unchanged for
   mock delay + 2 s, at most `settleMaxSeconds`, else a WARNING), run the steps, sample CPU/heap/threads/GC twice a second, stop both.
3. Validate. INVALID is only for useless results: counts (warm-up included) that failed requests do not explain (the
   server must have received at least the successful requests and at most those that could have arrived; the mock between
   the successful ones and what the server received), tool errors during measurement, or a generator behind its schedule.
   An INVALID repetition is excluded from the summary if valid ones exist; a failed calibration makes the run INVALID.
   Requests failing during warm-up are reported as a WARNING.
4. Merge repetitions (latency histograms are merged; throughput reported as mean/min/max) and write the summaries.

## Output
```
out/<run id>/run.json                        status, configuration, environment, calibration, problems
out/<run id>/config.json
out/<run id>/<scenario>/<option>/rep-N.json  raw per repetition, with the encoded HdrHistograms
out/<run id>/<scenario>/<option>/summary.json merged + per repetition metrics, max sustainable rate, problems
out/<run id>/**/logs/                        stdout of every server and mock JVM
out/.ui/                                     last config and log of runs started from the UI
```
Run status: COMPLETE, INVALID (calibration or a repetition invalid), PARTIAL (something failed to run), CANCELLED.
