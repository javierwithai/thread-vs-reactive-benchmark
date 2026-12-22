# Task 07 - Warm-up accounting and when a repetition is INVALID

## Problem
The count check compares generator sent and server received including warm-up, but only looks at failures of the
measured part. Requests failing during warm-up therefore produce a false `INVALID: generator sent 180000 but the server
received 134500` although all 90000 measured requests succeeded.

## Principle (accepted)
`INVALID` is used only when the results are rendered useless. Anything else is a warning.

## Work items
1. Keep what happened to the warm-up requests (the same states as in task 06). Store it in the repetition result; old
   files without it still load.
2. Messages show the breakdown: "sent 180000 (90000 warm-up + 90000 measured)".
3. Count check, always applied (also when requests failed), over warm-up plus measured:
   - server received must be at least the ok requests and at most sent minus those that cannot have reached it (connect
     timeouts, connection refused, tool errors). Request timeouts, rejections by answer, HTTP and other errors may or may
     not have reached it.
   - mock received must be at least the ok requests and at most server received.
   - Both with the existing tolerance. Outside these bounds the difference is unexplained: `INVALID`.
4. Warm-up failures (including warm-up tool errors) are reported as `WARNING:` in the problems, with counts per state;
   they do not invalidate the repetition.
5. Update help, README and `questions.md`.

## Unchanged
- Tool errors during measurement and a generator that fell behind its schedule still make the repetition INVALID.
- The warm-up load itself: no ramp-up.

## Acceptance
- Unit tests: counts explained by failures are valid; a server count below ok, or above what can have reached it, is
  INVALID.
- A run whose warm-up requests fail but whose measured requests succeed is valid and shows the warning.

## Status
Implemented (see questions.md entry 51). Build and tests pass. Real run on macOS (3000 req/s, 500 ms, Imperative /
virtual, 30 s warm-up): 57195 of 90000 warm-up requests failed, all 90000 measured succeeded, repetition valid with a
warning, run COMPLETE.
