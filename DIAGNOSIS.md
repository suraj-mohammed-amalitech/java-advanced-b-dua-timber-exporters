# DIAGNOSIS.md — Dua Timber Exporters: Batch Tally

**Committed before any code changes.**

---

## 1. Baseline Stress Results

### Primary Evidence

Command: `java -cp target/classes BatchTally stress 200 16`

| Metric | Observed | Expected |
|---|---|---|
| Runs correct | 0 / 200 | 200 / 200 |
| Runs with a crashed worker | 9 | 0 |
| Log readers opened (200 runs × 150 files) | 30,000 | 30,000 |
| Log readers closed | **0** | 30,000 |

### Thread Count Experiment (Proves Races vs Deterministic Leak)

| Command | Correct Runs | Crashed worker runs | Key observation |
|---|---|---|---|
| `stress 50 1` (1 thread) | 50 / 50  | 0 | Race conditions gone; leak remains (7,500 opened, 0 closed) |
| `stress 100 2` (2 threads) | 1 / 100 | 3 | Failures appear with just 2 threads |
| `stress 200 16` (16 threads) | 0 / 200 | 9 | 100% failure rate under full load |

**Conclusion:** 1 thread gives correct totals and no crashes every time.
Add a second thread and both appear immediately. The defects are
**concurrency-related**, not logic errors. The file leak (0 closed) stays
even on 1 thread — it is a separate, **deterministic** defect present on
every run regardless of thread count.

### Sample Wrong Runs (full harness output)

```
run 0: grand 174207256 (expected 191802923), overweight containers 231 (expected 251), overweight flags 194 (expected 251), a worker thread crashed
run 1: grand 160582703 (expected 191802923), overweight containers 235 (expected 251), overweight flags 218 (expected 251), a worker thread crashed
run 5: grand 185224534 (expected 191802923), overweight containers 251 (expected 251), overweight flags 180 (expected 251)
run 7: grand 122274591 (expected 191802923), overweight containers 164 (expected 251), overweight flags 75 (expected 251), a worker thread crashed
```

Note run 5: grand total and overweight count are both wrong, **without** a
crashed worker. Run 7: flags drop to 75 — most of the flag list is lost to
a race inside `addWarning`, not just to a crash. The overweight flags column
is the clearest signal that the `ArrayList` race is separate from the crash.

---

## 2. Defects, Root Causes and Business Risk

Ranked from most dangerous to least.

---

### Defect 1 — Corrupted vessel totals (HashMap structural corruption)

**Where:** `BatchTally.totals` — a plain `HashMap<String, Long>`, line 19.

**Root cause:** Each manifest file belongs to exactly one vessel, so no two
threads update the same key. The damage comes from `HashMap`'s internal
structure. `HashMap` is not thread-safe for concurrent writes: when two
threads put to *different* keys simultaneously, one write can land during a
table resize, corrupting bucket chains. The result is lost entries — the next
`getOrDefault` on that key returns 0, so that vessel's running total restarts
from zero. The same structural corruption explains the "151 vessels loaded"
seen in `run` with 8 threads: a corrupted entry appears twice, creating a
phantom vessel that was never in the data.

The comment on line 18 names the misconception directly:
`// These are final, so they are safe to share... right?`
`final` fixes the *reference* to the map; it does nothing to make the
*contents* thread-safe. This is the root misunderstanding behind D1, D2
and D3.

**Why intermittent:** The corruption only happens when two threads happen
to write at the same moment, and specifically during a resize. The
probability rises steeply with thread count — which is exactly what the
1 / 2 / 16-thread experiment shows.

**Business risk — HIGH.** Vessel weights are misdeclared by a different
amount on every run, always too low. Weights are used for loading
compliance; a too-low total means the declared weight on the manifest does
not match what is actually on board.

---

### Defect 2 — Wrong overweight count (non-atomic `long` increment)

**Where:** `BatchTally.overweightContainers` — a plain `long` field, line 20.

**Root cause:** `overweightContainers = overweightContainers + 1` compiles
to a read, an increment, and a write — three separate steps. When two
threads execute this simultaneously both read the same old value, both
write `old + 1`, and one increment is permanently lost. The field is also
not `volatile`, so there is no guarantee one thread even sees another
thread's latest write.

**Why intermittent:** Requires two threads to increment at the same
instant. Rare per individual container, but with 251 overweight containers
spread across 16 threads it fires on nearly every run.

**Business risk — HIGH.** The overweight count is what the operations lead
looks at first. An undercount means overweight containers are silently not
counted.

---

### Defect 3 — Worker crash and lost flags (`ArrayList` races)

**Where:** `BatchTally.warnings` — a plain `ArrayList<String>`, line 21.
`addWarning` at line 67.

**Root cause — crash:** `addWarning` iterates over `warnings` with a
for-each loop to check for duplicates, while other threads may call
`warnings.add` at the same time. Java's `ArrayList` iterator detects the
concurrent structural change and throws `ConcurrentModificationException`.
This is an unchecked exception; the `catch (IOException)` in `processFile`
does not catch it. It escapes the task and kills the worker thread.
`pool.execute()` (not `submit()`) means the pool quietly replaces the dead
thread and the job carries on. The rest of the file from the crash point is
never read.

**Root cause — lost flags without a crash:** Even when no crash occurs, the
check-then-act sequence in `addWarning` ("is it already in the list?" then
"add it") is not atomic. Two threads can both decide a flag is new and both
add it, producing duplicates. Conversely, `ArrayList.add` from several
threads can lose elements or leave `null` entries during array growth.
Run 5 above shows this: grand total and overweight count are wrong with
overweight flags at 180/251, and no crashed worker. The flag loss is a
separate race from the crash.

**Why intermittent:** The crash needs a read-iteration and a write to
overlap exactly. Flags are rare (251 in 9,000 records), so the window is
small but non-zero. The lost-add race needs concurrent adds during list
growth, which happens more often.

**Business risk — HIGHEST.** A crashed worker or a lost add means
overweight containers in that file are never flagged. The program still
prints a result and exits with code 0 — nothing on the report says data
was skipped. For this business, an unflagged overweight container can mean
a fine, a refused shipment, or a maritime safety incident. This is why the
clerks went back to checking by hand.

---

### Defect 4 — File handle leak (`BufferedReader` never closed)

**Where:** `BatchTally.processFile` — opens `BufferedReader r = openLog(f)`
at line 40 and never closes it.

**Root cause:** There is no `try-with-resources` and no `finally` block.
Every call to `processFile` opens one OS file descriptor and never releases
it. File handles are only freed when the garbage collector finalizes the
abandoned stream — which may never happen in a long-running process.
The stress harness confirms this directly: 30,000 readers opened, 0 closed.
This run did not reach "Too many open files" because the process ended
before the OS limit was hit, but the counter proves every handle leaks.

**Why load-dependent:** A single daily run opens 150 handles and exits.
Under stress mode, thousands of handles accumulate within one process
across repeated runs. Once the OS limit is reached, every subsequent
`openLog` throws `IOException`, and D5 turns that into a silently skipped
vessel.

**Business risk — MEDIUM-HIGH.** Once the handle limit is reached, whole
vessels are silently dropped from the tally. The business would only notice
if someone checked the vessel count in the output.

---

### Defect 5 — Hidden failures (silent error handling)

**Where:** Three places in the code turn failures into missing data:
1. `catch (IOException e) { System.out.println(...) }` in `processFile` —
   catches, prints one line, and continues as if the file were processed.
2. `pool.awaitTermination(1, TimeUnit.MINUTES)` — the return value is
   ignored. If the pool times out, totals are read while workers are still
   writing.
3. `if (type.equals("DOMESTIC")) { ... } else if (type.equals("EXPORT")) { ... }`
   — no `else` branch. A record whose type is neither (a typo, mixed case,
   or the coming `TRANSHIPMENT` type) is silently skipped: not added to the
   vessel total, not weight-checked, no error raised.

**Root cause:** The error handling philosophy throughout is "log and
continue" rather than "fail and report." Combined with `pool.execute()`
swallowing uncaught exceptions from D3, every failure produces a quietly
wrong result with exit code 0.

**Why intermittent:** Deterministic — always present. D5 does not cause
failures on its own; it hides the failures caused by D1–D4.

**Business risk — CRITICAL MULTIPLIER.** D3's crash and D4's handle
exhaustion both become silent vessel losses because of D5. When
TRANSHIPMENT loads arrive next quarter, every transhipment record will be
silently skipped — not added to the total, never weight-checked — unless
the if-else chain is updated and tested.

---

## 3. Summary Table

| # | Defect | Root cause | Intermittent or deterministic | Business risk |
|---|---|---|---|---|
| 1 | Corrupted vessel totals | `HashMap` structural corruption under concurrent writes | Intermittent — needs concurrent writes during resize | **High** — misdeclared vessel weight |
| 2 | Wrong overweight count | Non-atomic read-modify-write on plain `long` | Intermittent — needs two threads to increment together | **High** — wrong compliance count |
| 3 | Worker crash + lost flags | `ConcurrentModificationException` on `ArrayList`; lost adds | Intermittent — needs concurrent iterate + write | **Highest** — overweight containers sail unflagged |
| 4 | File handle leak | `BufferedReader` never closed, no try-with-resources | Deterministic — leaks every run | **Medium-High** — eventually breaks all file I/O |
| 5 | Hidden failures | Catch-and-continue; ignored timeout; missing else | Deterministic — always present | **Critical multiplier** — turns every failure silent |

**Most dangerous for this business: Defect 3 + Defect 5 together.**
D3 causes overweight containers to go unflagged; D5 makes that loss
invisible — no error, no reduced vessel count, exit code 0. The whole
purpose of the job is to catch overweight containers before the ship sails.
D3 + D5 defeat that purpose silently.

---

## 4. Why These Defects Were Not Caught Earlier

The original program works correctly when run on 1 thread. The race
conditions only manifest when two or more threads access shared state
simultaneously:

1. **High thread count (16)** increases the probability of concurrent
   access to the shared `HashMap`, `long`, and `ArrayList`.
2. **Many files (150)** means more concurrent `HashMap` writes, increasing
   the chance of a structural corruption during a resize.
3. **Many iterations (200 runs)** accumulates the file handle leak within
   one process, eventually approaching the OS limit.

The failures are **load-dependent, not code-path-dependent** — with one
exception: the file handle leak and the missing `else` branch are
deterministic and present on every run, including single-threaded ones.

---

## 5. The `final`-is-safe Misconception

Line 18 of `BatchTally.java`:
```java
// Shared tallies. These are final, so they are safe to share... right?  (line 18)
final Map<String, Long> totals = new HashMap<>();   // line 19
long overweightContainers = 0;                      // line 20
final List<String> warnings = new ArrayList<>();    // line 21
```

`final` prevents the *reference* from being reassigned. It says nothing
about whether the *object* the reference points to is thread-safe.
`HashMap` and `ArrayList` are not. This one misconception is the root
cause of D1, D2, and D3.

---

## 6. Design Notes (added after fixes)

*To be completed after implementation.*
