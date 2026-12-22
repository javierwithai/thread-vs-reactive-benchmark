# Task 08 - Wait for the server to go idle after warm-up

## Problem
The generator waits for its own warm-up requests, but the server may still be working on requests the generator gave up
on. In an overloaded test (5 threads, 20 connections) Imperative / platform measured 95 connect timeouts and 5 request
timeouts after a warm-up, against 75 and 25 without one.

## Behaviour (accepted)
- After warm-up, poll the request counts of the server and the mock once a second.
- The server is idle when neither count has changed for **mock delay + 2 s**. Then measurement starts.
- Wait at most **60 s**. If still busy, measure anyway and add a `WARNING:` problem saying the first seconds may be
  affected. The repetition is not INVALID for this.
- Polling stops before measurement starts. Nothing is added to the servers' request path.
- No wait when there is no warm-up.

## Work items
1. Config `settleMaxSeconds` (default 60, 0 turns the wait off); JSON only, not in the form.
2. Runner: the wait, ending early on cancel or if the server or mock dies (reported as it is for warm-up).
3. Save the waited seconds with each repetition and log them; old result files still load.
4. A "settle" sub-step in the progress panel; the plan includes the minimum wait (mock delay + 2 s) per repetition.
5. Update help, README, the configuration block of the results and `questions.md`.

## Known limits
- A server stalled for longer than the idle window (for example a very long GC pause) looks idle.
- Heap still in use and local ports not yet released are not waited for.
- Overloaded options may show somewhat better results than in runs made before this change.

## Acceptance
- Unit tests of the idle rule: stable counts end the wait, changing counts extend it, the limit gives the warning.
- Overloaded test (5 threads, 20 connections): Imperative / platform measures about the same with and without warm-up
  (75 connect timeouts, 25 request timeouts).
- A healthy run waits about the minimum and has no warning.

## Status
Implemented (see questions.md entry 52). Build and tests pass. Real runs on macOS: healthy run waited 3 s with no
warning; overloaded test with warm-up: Imperative / platform waited 52 s and measured 75 connect timeouts and 25 request
timeouts (95 and 5 before), Reactor / virtual waited 22 s with 75 and 25. With settleMaxSeconds 5 the same overload gave the
warning and stayed valid.
