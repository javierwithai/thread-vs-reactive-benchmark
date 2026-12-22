# Concurrency Comparison Benchmark – Spec

## 1. Goal
Compare execution technologies and programming paradigms for a service that makes one blocking-by-nature
downstream call, in order to choose between them at work. Measured: **throughput**, **latency**, and
**resource usage**.

## 2. What is compared
Cartesian product of thread technology x programming technology.

| | Platform threads | Virtual threads |
|---|---|---|
| **Imperative (baseline)** | Spring MVC, Tomcat thread pool, blocking client | Spring MVC, virtual thread per request, blocking client |
| **CompletableFuture** | Spring MVC, async client, platform-thread executor | Same, virtual-thread executor |
| **Project Reactor** | WebFlux (Netty), WebClient | WebFlux, blocking/scheduled work on virtual threads |

Notes:
* Reactor + virtual threads may show little difference (event loops are platform threads). It is kept to
  confirm that, and its exact definition is to be refined when implementing.
* Stacks differ (Tomcat vs Netty), so results compare stacks, not only programming styles. This is accepted.
* Thread-pool sizes, connection-pool sizes and timeouts are **explicit configuration**, identical across
  options where applicable, and written to the output. Framework defaults must not silently decide results.

## 3. Setup
```
load generator -> our server (Spring Boot) -> mock server
```
* Our server receives the request and forwards it once to the mock server.
* Mock server: MockServer (mock-server.com), configurable response delay (e.g. 1 s).
* Everything runs on one machine (this Mac).
* Java version: pinned (25 LTS proposed; to be confirmed against Spring Boot support).

## 4. Project structure
Maven multi-module:
* one module per option stack (MVC-based, WebFlux-based), each with **one package per option**
* shared modules: configuration, mock server control, load runner, reporting
* each option runs in its **own fresh JVM** (avoids JIT, heap and thread leftovers between options and
  order effects), with the same heap/JVM settings; execution order of options is randomized.

## 5. Test configuration
Tests are generic and configuration-driven. A scenario is one of:

**Static**
* `rate` (req/s), `duration`, `mockDelay`

**Sweep** (step load)
* `startRate`, `endRate`, `step`, `stepDuration`, `mockDelay`
* each step is measured separately, so the point where an option breaks is visible

Common settings:
* `warmup` (default 30 s, discarded; applies at the start of a run)
* measured duration of at least 1–2 minutes for static scenarios
* `repetitions` (default 3, minimum recommended): the full scenario is repeated, because single runs on a
  laptop vary (JIT, GC, OS scheduling, background processes). For a sweep, the whole sweep is repeated.
* options to run (subset of the six)
* pool sizes / limits (see section 2)

The load generator uses an **open model**: it sends at the configured rate even if the server slows down.
Proposed tool: Gatling (Java DSL), orchestrated from JUnit. JMeter (Open Model Thread Group) is the alternative.

## 6. Validating the load
No facade server. Instead, compare three counts for every run:
* requests sent (load generator)
* requests received (our server, via metrics)
* requests received (mock server)

If the generator cannot sustain the target rate, or the counts disagree, the run is marked **invalid**.

**Calibration** (runs first): generator -> mock server directly, no server in between, at the highest
planned rate. If the mock or generator cannot sustain it, report it as a limit of the test tooling.
Also check OS limits (open files `ulimit -n`, ephemeral ports) and warn when too low.

## 7. Metrics
* **Throughput:** achieved successful req/s vs target; **maximum sustainable rate** = highest rate with
  (almost) no errors and p99 under a configurable threshold.
* **Latency:** p50, p95, p99, max. Recorded in HdrHistogram; across repetitions histograms are **merged**
  (percentiles are never averaged). Also report overhead = latency - mock delay.
* **Throughput across repetitions:** mean, min, max.
* **Resources:** CPU, memory, thread count, GC.
* **Problems:** errors, timeouts, rejected connections, missed target rate, invalid runs.

## 8. Output
* Written to `out/` under the project root.
* One directory per execution instance (e.g. timestamped).
* Inside: per scenario and per option, the metrics, histograms and problems above, plus the exact
  configuration used (including pool sizes, Java version, machine info).
* Machine-readable format (JSON/CSV) so the UI (section 9) can consume it.

## 9. UI (Swing, `ui` module in the same project)
Start screen with two options: **See results** and **Perform tests**. Both screens have a button back to
the start screen.

**See results**
* Left pane: table with one column listing run instances (timestamp, scenario type, rate, mock delay,
  status: complete / partial / cancelled / invalid). Refresh and delete supported.
* Right pane, for the selected run:
  * run configuration (all relevant info, including pool sizes, Java version, machine info)
  * metrics table: row 0 = column headers; column 0 = metric (with units); remaining columns = one per
    option. Best value per row highlighted.
  * for sweeps: a **step selector** (dropdown) chooses which rate step is shown
  * toggle: merged repetitions / single repetition
  * problems and invalid-run flags are visible
* Metric rows: latency (p50, p95, p99, max), throughput (achieved, target, max sustainable rate),
  resources (CPU, memory, threads, GC), problems. Percentiles apply to latency only.
* Table only in the first version; charts (e.g. JFreeChart: throughput vs rate, latency vs rate) later.

**Perform tests**
* Form to configure a run (static or sweep, section 5), with validation, and save/load of config presets
  (same file format used by JUnit/CLI).
* Shows calibration results.
* Execution happens in a **separate process**, never in the UI JVM, so the UI does not disturb the
  measurements. The runner is also launchable without the UI.
* While running: static "Running…" text (no animation or progress updates), a Cancel button, a note not
  to use the machine meanwhile; the machine is kept awake (e.g. `caffeinate`).
* Output is written to `out/` as described in section 8; the results list refreshes when the run ends.

## 10. Technologies
* JUnit to orchestrate runs
* Gatling (or JMeter) for load generation
* Spring Boot for our server
* MockServer for the mock
* HdrHistogram for latency recording; Micrometer/actuator for server-side metrics

## 11. Out of scope (for now)
* Fan-out (several downstream calls per request); can be added later as another scenario.
* Charts in the UI (table first).
