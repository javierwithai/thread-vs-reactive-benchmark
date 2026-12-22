# Task 06 - Grouped results table and qualified timeouts

## Goal
1. Everywhere a timeout is mentioned, say whether it is a **connect timeout** or a **request timeout**.
2. The metrics table on the results screen is grouped, with rows indented under their group.

## Decisions (accepted)
- Each request is counted in exactly ONE leaf row, so the rows add up to "sent":
  ok + connect timeouts + request timeouts + connection refused + rejected by answer + HTTP errors + other errors +
  tool errors = sent.
- **Timeouts** hold connect timeouts and request timeouts. **Rejected** holds only explicit refusals: connection refused
  and 503/429 (502 with the monitor). This replaces the task 05 definition, where connect timeouts were part of
  rejected ("unable to connect").
- **Error rate** keeps its meaning: request timeouts, HTTP errors and other errors. A step with any connect timeout,
  rejected request or tool error is still not sustainable.
- "Machine info" is named **Server resources**; latency is labelled **successful requests only**.
- Result files: `timeouts` becomes `requestTimeouts`; add `connectTimeouts` and `connectionRefused`. Old files still
  load; where they cannot split "unable to connect", those rows show "-".

## Table layout
Group titles are bold, shaded rows without values; child rows are indented. Best-value highlighting stays on value rows.

    Throughput
       achieved, min, max (min/max in merged view), target, max sustainable rate
    Latency (successful requests only)
       p50, p95, p99, max, mean
    Request states
       sent
          ok
          timeouts (total)
             connect timeouts
             request timeouts
          rejected (total)
             connection refused
             rejected by answer (503/429)
          HTTP errors
          other errors
          tool errors (runner limits, invalidates)
    Request rates (% of sent)
       success rate
       non-success rate
          timeout rate (total)
             connect timeout rate
             request timeout rate
          rejected rate
          error rate (request timeouts, HTTP and other errors)
    Server resources
       CPU (cores used), heap avg, heap max, platform threads avg, platform threads max, GC collections, GC time
    Load generator
       max lag
    Test time (no warm-up)
       step duration (configured), scenario total, measured wall-clock
    Monitor (verification runs only)
       requests counted, generator sent, difference, average req/s, peak req/s
    Problems
       count

## Work items
1. `LoadGenerator`: separate counters for connect timeouts (`HttpConnectTimeoutException`), connection refused
   (`ConnectException`), answered rejections, and request timeouts. Tool errors are still checked first.
2. `StepMetrics`: rename `timeouts` to `requestTimeouts` (`@JsonAlias("timeouts")`), add `connectTimeouts` and
   `connectionRefused`; totals (timeouts, rejected) are derived. Keep old files readable, including those that only have
   `unableToConnect`. `Aggregator` sums the new counters and keeps the sustainability rule.
3. `MetricRows`/`MetricsTableModel`/`ResultsPanel`: group and indented rows as above, including a row type for group
   titles (no values, never "best").
4. Wording: "connect timeout" / "request timeout" in the table, problem messages, run log, configuration block, help
   texts, README and the calibration messages.
5. Update `questions.md` for any choice made while implementing.

## Acceptance
- A unit test shows the leaf rows add up to "sent".
- A full-server run (tiny limits) shows connect timeouts and request timeouts in separate rows.
- A run against a closed port counts "connection refused", not a timeout.
- A result file written before this change opens in the results screen without errors.
- No remaining user-visible text says just "timeout" without saying which one, except group titles "timeouts (total)".

## Status
Implemented (see questions.md entry 49). Build and tests pass. Verified on macOS: tiny-limits run gives 75 connect
timeouts and 25 request timeouts on Imperative / platform and Reactor / virtual; 19 stored result folders open in the
results panel, including a task 05 one (unsplittable rows show "-"); rows adding up to "sent" and "connection refused" on a
closed port are unit tests. The table was checked in a headless rendering, not on a real screen.
