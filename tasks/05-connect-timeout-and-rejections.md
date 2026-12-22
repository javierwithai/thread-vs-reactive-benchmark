# Task 05 - Separate connect timeout, rejection counters, connection limit on all options, tool errors

## Problem
Measured (questions.md entry 46): no server rejects directly. A full Tomcat leaves new connections unanswered, so they
fail only after the connect timeout, which today equals the request timeout (30 s). WebFlux/Netty has no connection
limit and never rejects. Meanwhile every pending request is held by the runner (about rate x timeout of them), which
can exhaust its memory.

## Decisions (accepted)
- Separate **connect timeout** and **request timeout**; connect timeout default **1000 ms**.
- Count rejections in a general category (**rejected**) and a specific one (**unable to connect**).
- The WebFlux server gets the same connection limit as Tomcat.
- Errors caused by the test tool itself are recognised, reported separately, and make the repetition INVALID.

## Work items
1. **Config/UI**: `server.connectTimeoutMs` (default 1000, validated > 0), UI field "Connect timeout (ms)" with a help
   button; old configs still load. `requestTimeoutMs` keeps its meaning. The new setting applies to the load generator
   (also during calibration), not to the server's call to the mock.
2. **Counting** in `LoadGenerator` / `StepMetrics` (summed over repetitions):
   - *unable to connect*: connection refused or connect timeout
   - *rejected* (total): unable to connect + HTTP 503/429 (+ 502 when the monitor is in the path)
   - a request that connected and got no answer stays a **timeout**
3. **Results**: rows "Requests rejected by the server (total)" and "of which: unable to connect"; both in the problems
   list. A step with rejected requests is not sustainable (as now).
4. **Same limits on WebFlux**: apply `tomcatMaxConnections` and `tomcatAcceptCount` (connection limit and accept
   backlog) to the Netty server. First confirm how Netty / Reactor Netty can enforce them so that behaviour matches
   Tomcat (excess connections are not served). If it cannot be matched, record the difference in questions.md.
5. **Tool errors**: recognise failures of the runner itself, e.g. "Too many open files" and exhausted local ports
   ("Can't assign requested address"). Check these BEFORE the "unable to connect" classification, because they can look
   like connection failures. Count them separately ("tool errors"), mark the repetition INVALID and say how to fix it
   (raise `ulimit -n`, lower rate or connection limits). Confirm the real exception types/messages on macOS.
6. **Plan check**: estimate the worst-case pending requests = max connections + accept count + rate x connect timeout,
   and warn when it approaches `ulimit -n` or the local port range (about 16,000 by default on macOS), or is large for
   the Runner heap.
7. **Docs**: help texts, README, questions.md.

## Acceptance
- With tiny limits (as in entry 46) the excess requests are counted as "unable to connect" after about 1 s, on a
  Tomcat option and on a Reactor option.
- Accepted but unanswered requests are counted as timeouts after the request timeout.
- A run with a very low `ulimit -n` reports tool errors and INVALID, not server rejections.
- A healthy run with a long mock delay (for example 5 s) shows no rejections with the 1 s connect timeout.
- A run where one option is INVALID still runs and shows the other options (verify with a real two-option run).

## Known limits
- 1 s is strict: a short burst that would have connected on a retry counts as unable to connect.
- The pending bound still grows with the connection limit and rate x connect timeout.

## Status
Implemented and verified on macOS (see questions.md entry 47). Not verified: real port exhaustion, the CompletableFuture
options and Reactor / platform under tiny limits, Linux, and the exact time at which "unable to connect" fires.

