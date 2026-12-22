# Questions and choices made while building autonomously

Each entry: the question, the choice I made, and how to change it. Entries are in the order I hit them.

## Build and environment
1. **Maven is not on the PATH.** I used the Maven 3.9.16 that is cached in `~/.m2/wrapper/dists`.
   Choice: build with that binary (see README.md). A Maven wrapper (`mvnw`) was not added.
2. **Java version.** Spec proposed 25 (LTS) but only JDK 27 is installed.
   Choice: compile with `--release 25` (property `java.release` in the parent POM); it runs on 27.
3. **Spring Boot version.** Choice: 4.2.0 (latest, already in `~/.m2`). Server modules import the Boot BOM;
   `model`, `runner` and `ui` do not use Spring, and use Jackson 2 (Boot 4 uses Jackson 3 by default).
4. **Existing `src/` folder** (Maven archetype leftovers: `src/main/resources/archetype-resources`).
   Choice: left untouched; the root POM is now `pom` packaging, so it is ignored by the build.
   You may want to delete it.

## Tooling
5. **Load generator: Gatling/JMeter vs own.** The spec proposed Gatling driven from JUnit.
   Choice: wrote a small **own open-model load generator** (JDK `HttpClient`, scheduled sends,
   latency measured from the *intended* send time so a slow server cannot hide latency, HdrHistogram).
   Why: full control of sweep steps, histograms and the output format, no heavy DSL/Scala dependency,
   and it runs inside the runner process. Trade-off: less proven than Gatling. It is isolated in one class
   (`LoadGenerator`), so it can be replaced.
6. **Mock server request count.** MockServer's `REQUESTS_RECEIVED_COUNT` metric also counts control-plane
   requests (e.g. creating the expectation). Choice: the mock launcher exposes `/count` on a second port and
   the runner uses the **difference** between before and after the load.
7. **Server-side stats** (request count, platform threads, heap, CPU, GC) are exposed by a tiny JDK
   `HttpServer` on its own port and thread (`server-support`), not by Spring Actuator, so it still answers when
   the application thread pools are saturated.

## Option definitions
8. **CompletableFuture option.** The spec table said "async client". With a truly async client the thread
   technology would make no difference, so I defined it as the common real-world pattern:
   `supplyAsync(blocking call, executor).thenApply(...)`, with the executor being a fixed platform pool of
   `server.maxThreads` threads, or a virtual-thread-per-task executor. Tomcat itself keeps platform threads in both.
9. **Reactor + virtual threads.** The I/O stays non-blocking WebClient on Netty event loops in both options; the
   "virtual" option continues the pipeline on a scheduler backed by virtual threads (`publishOn`). I expect no
   difference (as the spec already guessed); the option exists to confirm it.
10. **HTTP client in the MVC options:** JDK `HttpClient` (blocking `send`). It has no connection pool limit, so the
    imperative/CompletableFuture options are limited by threads only. The Reactor options use WebClient with an
    explicit pool (`clientMaxConnections`, default 10000, effectively unlimited too).
11. **Imperative + platform threads** is limited by Tomcat's `maxThreads` (200). With a 1 s mock delay it saturates
    around 200 req/s; this is expected and is probably the most interesting result.

## Measurement
12. **Repetition = fresh JVMs.** Every (scenario, repetition, option) starts a new mock and a new server JVM. The
    warm-up runs at the rate of the first step, so for a sweep the later (higher) steps are less warmed up.
    Default warm-up 30 s, 3 repetitions (the spec's "2" is too few to see spread).
13. **Latency histogram contains only successful requests.** Timeouts and errors are counted separately and
    shown as error rate; they do not enter the percentiles. Latency is measured from the intended send time.
14. **Throughput** = successful responses / step duration, counting a request for the step in which it was sent.
15. **Sustained step** = error rate <= 0.1%, p99 <= mock delay + 500 ms, achieved >= 95% of target.
    "Max sustainable rate" = highest sustained step (not required to be contiguous). All three limits are configurable.
16. **Invalid repetition** = generator lagged more than 500 ms behind schedule, or (with zero errors) the sent /
    server / mock counts differ by more than 0.5%. Errors, timeouts and missed target rates are listed as problems
    but do not make a repetition invalid, because they are results of the option under test.
17. **Resources** are sampled twice a second from a stats endpoint of the server JVM. "Platform threads" is the
    JVM's live thread count, which does not include virtual threads. CPU = process CPU time / wall time (cores used).
18. **Calibration** runs once per distinct mock delay at the highest rate of the scenarios using it (3 s warm-up
    plus `calibrationSeconds`). A failed calibration marks the run INVALID but does not stop it.
19. **Ports:** base 18000 (`basePort`): mock +1, server +2, stats +3, mock count +4. Heap of the server and
    mock JVMs: server `server.heap` (default 1g), mock 1g.
20. **Generator:** 2 dispatcher threads, JDK HttpClient (HTTP/1.1, keep-alive). At very high rates (several
    thousand req/s) the generator itself may become the limit; the lag check and calibration are there to tell.
21. **macOS sleep:** the runner starts `caffeinate -i -m` for its lifetime (silently skipped elsewhere).

## UI
22. **Swing with the system look and feel**, table only (no charts yet, as agreed).
23. **Runs in a child JVM**, started with the UI's own classpath; the screen shows static text only while running,
    plus a Cancel button. Closing the window during a run asks whether to cancel. Its log is `out/.ui/runner.log`.
24. **Advanced settings are not in the form** (seed, generator threads, sustainable limits, Tomcat connection limits,
    ports, JVM args, calibration seconds). They are kept when you load a preset and edit it, and can be changed in the
    JSON files under `configs/`.
25. **Presets** live in `configs/` (file chooser starts there). `smoke.json` is a 2-minute check.
26. **Run list label** is "date time - name - status". The metrics table highlights the best value per row (bold,
    green) unless there is a tie or the row has no direction (e.g. counts of requests).
27. **Tests:** `./build.sh` runs only fast tests. Real runs are opt-in: `-Dbench.config=...` (JUnit run from
    config) and `-Dbench.e2e=true` (UI starts a real tiny run).

## Other
28. **Not touched:** the old archetype `src/` folder; there is no `.gitignore` because the project is not a git
    repository (you may want to ignore `out/` and `target/`).
29. **Unrelated finding:** `~/.m2/settings.xml` contains a plain-text Sonar token. I did not use or change it,
    but it appeared in my tool output in this session; consider rotating it.

## Added with tasks 01-04 (diagnostics, progress, plan, monitor)
30. **Stale JVMs on the benchmark ports.** Two orphaned JVMs (a mock on 18001/18004 and a server on 18002/18003, parent
    PID 1, about 10 hours old, from the run cancelled on Dec 2 00:31) are still running on this machine. I wanted to
    stop them to test on the default ports but the action was blocked, so I tested on `basePort` 19000 instead.
    Choice: left them alone. Stop them with `kill 5556 5557` (or `pkill -f MockMain; pkill -f server-mvc`). Until
    then every run with the default `basePort` aborts at once with "port ... is already in use (held by ...)".
31. **Why they survive.** They are only orphaned when the runner is killed with SIGKILL (the UI force-kills it after
    30 s) so its shutdown hook cannot stop them. Choice: no change; the port check now reports it clearly.
32. **Heap OOM is fatal (-XX:+ExitOnOutOfMemoryError)** on the server and the mock, as you decided. The mock's -Xms is
    now half of `mockHeap` (it was a fixed 512m).
33. **Estimated times.** Start-up 8 s, stop 4 s per option and 5 s per calibration are rough defaults; a real tiny run
    was faster (about 10 s against 19 s planned). Choice: the live remaining-time estimate corrects itself with the
    average deviation of finished phases; change the constants in `PlanBuilder` if you want tighter plans.
34. **Plan check opens ports for an instant.** "Create plan" binds the four ports of the run for the port check and
    releases them at once. It never starts a process or writes under `out/`.
35. **Monitor details.** Port 0/empty = off. `--target` defaults to 18002. The monitor counts requests on arrival
    (also those it cannot forward), keeps the last hour of per-second counts and serves the last 10 minutes. Average and
    peak req/s use only whole seconds inside the measured window. A monitor/generator count mismatch makes the
    repetition INVALID like the other checks. The monitor never sits in the calibration path.
36. **Progress refresh.** The panel re-reads `progress.json` every 20 s (first read 5 s after the start) and skips
    while the window is minimized; the final state is read once when the run ends. The runner writes the file only at
    phase and sub-phase changes. Old `run.json`/result files still load (new fields default).
37. **Exit 137 wording.** It says "by the OS, typically out of memory, or by someone running kill -9" because the exit
    code cannot tell them apart.
38. **Not done:** the optional "Save plan" export and planned-vs-actual comparison on the results screen (tasks 01/03
    follow-ups). `plan.json` and `progress.json` already hold the data.
39. **Monitor rows on the results screen.** Runs with a monitor show five extra rows at the bottom of the metrics
    table: monitor requests counted, generator requests sent (both include warm-up, unlike the per-step "Requests sent"),
    their difference (should be 0), monitor average req/s and peak second (measured window only). They are per
    repetition, not per step, so they do not change with the Step selector. "Merged repetitions" shows the mean over
    repetitions; "Repetition N" shows that repetition. Not highlighted as best/worst, since they are checks, not results.
40. **Help buttons.** A "?" button sits next to every input of the Perform form (name, repetitions, warm-up, options,
    max threads, client connections, timeout, server heap, mock heap, monitor port) and one next to the scenario
    table's buttons with the flow of a run, the meaning of each column and the answers to "does each row run per
    option?" (yes, every row runs for every checked option) and "different options per row?" (not supported; do one run
    per option set). Column headers of the table also have tooltips. The texts live in `Help.java`. Choice: per-row option
    selection was not added, only documented; it would be a model change (options on `ScenarioConfig`) if you want it.

41. **Test time on the results screen.** Three new rows in the metrics table: "Step duration, configured (s)" (follows
    the Step selector), "Scenario test time, all steps, no warm-up (s)" (sum of the row's steps) and "Test time measured,
    wall-clock, no warm-up (s)" (stopwatch time of the measured steps of each repetition; mean in the merged view).
    The wall-clock figure starts when the generator is started (it has a 0.2 s lead-in before the first request) and
    ends when the last in-flight response has arrived, so it is slightly longer than configured (4.30 s for a 4 s step in
    a real test run). Results written before this change show "-" for it. None of the three rows is highlighted as best.
42. **Runner out of memory (the crash you reported).** Cause: the UI started the runner with a fixed `-Xmx256m`, and the
    scenario (3000 req/s, 1 s mock delay, 30 s timeout) overloaded a 200-thread server, so up to 90,000 requests piled up
    in the generator. The runner died without writing anything: run stayed RUNNING and the mock/server JVMs were orphaned.
    Choices: (a) new `server.runnerHeap` (default 2g, UI field "Runner heap" with help); (b) [removed again, see entry 45] a generator-side limit on pending requests; (c) new run status CRASHED; the UI records it when the runner exits without a final
    STATUS, and 'See results' repairs older runs that still say RUNNING when no runner process exists; (d) child JVM ids
    are recorded in `children.pids` and the leftovers of a crashed runner are stopped, only when their command line is a
    benchmark jar. Your run `2026-12-02_11-30-00` is repaired the next time you open 'See results'.
    Also: `-XX:+ExitOnOutOfMemoryError` is NOT used for the runner on purpose: it exits without running shutdown hooks,
    which would orphan the mock/server JVMs.
43. **Orphans from that crash.** The mock (PID 18977) and server (PID 18978) of that run are still alive because the
    runner died before cleaning up (the new pid file did not exist yet). I did not stop them (stopping your processes
    was refused earlier); `kill 18977 18978` frees ports 18001-18004.
44. **Imperative / virtual ignores max threads (verified).** Real run with `maxThreads` 5, 100 req/s, 1000 ms mock delay, 8 s:
    Imperative / virtual achieved 100.0 req/s, p50 1009 ms, 0% errors (54 platform threads in the JVM);
    Imperative / platform, same settings, collapsed (0 req/s achieved, 100% errors with a 5 s timeout, 37 threads).
45. **Rejected requests (final design).** The generator never queues, delays or drops requests: every request is sent
    on schedule (the in-flight safety limit I first added was removed, as you asked). A request is counted as rejected, and
    the generator carries on with the next one, when the server rejects it: HTTP 503 or 429, connection refused, or
    connection not accepted within the connect timeout (the server's queue is full). With the monitor in the path its 502
    is also rejected. Choices: (a) rejected requests are part of "Requests sent" but not errors (error rate = errors / sent);
    (b) a step with any rejected request is not sustainable; (c) the sent == server received == mock received checks are
    skipped when there are rejected requests, as they are for errors, so a repetition with rejections is not INVALID;
    (d) other statuses (500, 502 without monitor...), timeouts after the connection was accepted and connection resets stay
    errors; (e) the calibration also fails if the mock rejects. New rows: "Requests rejected by the server" and "Rejected
    rate (% of requests sent)". Old result files show 0 rejected. Consequence to know: nothing in the generator limits memory
    any more, so if the server holds requests instead of rejecting them (Tomcat accept queue and max connections are large:
    1000 and 10,000; Netty has no cap), rate x timeout requests wait in the runner; size "Runner heap" for that. If it still
    runs out, the run is marked CRASHED (entry 42). Tomcat and Netty do not answer 503 by themselves in this project, so
    in practice rejections are connection refused / not accepted when Tomcat's connection and accept limits are exceeded.
46. **What a full server really does (measured, correcting entry 45).** Mock delay 20 s, `maxThreads` 5, Tomcat max
    connections 20, accept count 5, 100 requests 10 ms apart, request and connect timeout 10 s, on macOS: Imperative /
    platform: 25 "request timed out", 75 "connect timed out", all after 10 s (5 reached the application). Imperative /
    virtual: the same 25 / 75 (20 reached the application). Reactor / virtual (WebFlux): 100 "request timed out" (all
    reached the application). Nothing was refused or answered with 503: no server rejects directly. Not measured: the
    other three options and Linux. No code changed.
47. **Task 05 choices.** (a) Netty has no connection-limit setting, so `ConnectionLimit` (server-webflux) stops accepting
    on the listening channel at `tomcatMaxConnections` open connections and sets the backlog to `tomcatAcceptCount`; a
    test with limits 20/5 gave the same outcome as Tomcat (100 requests: 25 timeouts, 75 unable to connect on both).
    (b) The config keys keep their `tomcat...` names although they now apply to Netty too. (c) Tool errors are recognised
    by message: "Too many open files" (seen on this Mac as InternalError(SocketException)), "Can't assign requested
    address" and "No buffer space available". Only the first was reproduced; port exhaustion is covered by a unit test of
    the message only. (d) Tool errors are not counted in the error rate, make the repetition INVALID and the step not
    sustainable. (e) The plan's pending estimate uses about 8 KB per pending request and 80% of the local port range; the
    old open-files warning was replaced by it. (f) The connect timeout applies to the load generator and calibration, not to
    the server's call to the mock. (g) A pause between options to let ports free up was not added (not observed).
    Verified runs on macOS: tiny limits (above); healthy run with 5 s mock delay, 0 rejected; `ulimit -n 600` with two
    options: Imperative / platform INVALID with 965 tool errors, Imperative / virtual in the same run valid with 1600/1600.
48. **Calibration warm-up and detail.** New `calibrationWarmupSeconds` (default 15, was a fixed 3 s; JSON only, not in the
    form, like `calibrationSeconds`), so each calibration takes about 12 s longer. Calibration now measures in 1 s steps and
    records p50/p95/max/mean, share over the limit, p99 by second, machine CPU, generator and mock CPU (via `ps` where
    ProcessHandle gives nothing), generator GC time, mock GC pauses (`-Xlog:gc` on the calibration mock only), load average,
    and, when p99 is over the limit, a "likely cause" (start only / CPU >= 85% / mock GC / generator GC / not explained).
    It is a hint, not a proof. Pass/fail limits are unchanged. One real run of your load (3000 req/s, 500 ms) passed with
    p99 507 ms; your failing run had 1149 ms, but one pass does not prove the warm-up was the cause.
49. **Task 06 choices.** (a) Row labels name their timeout ("Connect timeouts", "Request timeouts", "Timeouts (total)");
    group titles are Throughput, Latency (successful requests only), Request states, Request rates, Server resources, Load
    generator, Test time (no warm-up), Monitor (verification run) and Problems. (b) Old results: if they rejected nothing,
    connect timeouts and refused are 0; otherwise those rows, and the timeout totals, show "-". Results from before
    rejections were counted may have connect timeouts inside "request timeouts". Old sustainable flags are not recomputed.
    (c) If the connect timeout is set higher than the request timeout, a request that never connects can count as a
    request timeout; the help says to keep it lower, nothing enforces it. (d) Calibration now also fails on connect
    timeouts. (e) A request still unfinished when the generator stops waiting (cancelled run) is in "sent" only.
50. **Latency without successful requests** shows "-" (all five latency rows, merged and per repetition) and is never
    highlighted as best. Saved result files are unchanged (they still store 0).
51. **Task 07 choices.** (a) The same bounds replace the monitor count check, which had the same false alarm. (b) Unexplained
    differences within the old tolerance (0.5% of sent, at least 2) are ignored. (c) Cancelled runs are not checked. (d) The
    warm-up counts are saved per repetition (`warmup`) and shown only in problem messages, not as table rows. (e) The check
    is weaker when many requests end in request timeouts or errors, since those may or may not have arrived. (f) Calibration
    failures still mark the run INVALID, as confirmed. Results already saved keep their old INVALID flags.

52. **Task 08 choices.** (a) No wait without warm-up. (b) A new run writes `settleMaxSeconds` into its saved
    configuration; older runs show "not recorded". (c) An unanswered stats or count request restarts the idle window.
    (d) If the window (mock delay + 2 s) exceeds the limit, which happens with mock delays over 58 s at the default, the
    server can never count as idle and every repetition gets the warning. (e) The plan shows the minimum wait only, so an
    overloaded run takes longer than planned. (f) The idle rule and the limit warning are unit tested; a real run with a
    5 s limit hit it (valid, with the warning), the default 60 s was not reached. (g) A failing server or mock during the wait is reported as having died after warm-up.
