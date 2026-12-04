# Dua Timber Exporters: Daily Manifest Tally

Starter repository for the **Java Advanced** applied lab. Read the lab brief
alongside this repository; it explains the business, what you must deliver, and how
your work is assessed.

This repository contains the fixed version; see [DIAGNOSIS.md](DIAGNOSIS.md) for the
diagnosis and design rationale.

## What this is

This is the tally that reads the port's manifests, one per vessel, totals the weight loaded on each vessel and flags every container over its legal limit. It passes casual use, but under load it is unreliable: the totals are
sometimes wrong, now and then it crashes, and it leaks resources the longer it runs.
Your job is to work out why, fix it properly, and prove it is fixed, without changing
what it reports.

## Running it

You need JDK 21 and Maven. Sample data is already in `data/`.

```bash
# build and run the automated tests (43 JUnit tests)
mvn test

# or compile without Maven
javac -d target/classes src/main/java/*.java

# run the job once: vessel totals and overweight flags
java -cp target/classes BatchTally run

# stress harness: many runs compared with data/EXPECTED.txt (default 200 runs, 16 threads)
java -cp target/classes BatchTally stress
java -cp target/classes BatchTally stress 500 8     # runs, then threads

# regenerate the sample data (optional; rewrites data/ and the expected answer)
java -cp target/classes BatchTally generate
```

### Exit codes

| Code | Meaning |
|---|---|
| 0 | Complete and correct run |
| 1 | Crash or invalid data (unknown type, malformed line, unreadable file, timeout); the error names the file and line |
| 2 | Incomplete run (missing manifests or records); no totals are printed |

Run `stress` first, before changing anything. It is your evidence: note how many runs
come out wrong, how many had a worker thread crash, and the count of log readers opened
and closed. Run it again after each fix.

## Tests

`mvn test` runs the JUnit 5 suite in `src/test/java/`:

| Test class | What it checks |
|---|---|
| `ManifestTallyTest` | 20 repeated runs on 16 threads match `EXPECTED.txt`; every reader is closed, also on failure; bad rows fail with file and line |
| `ConsignmentTest` | Weight limits at the boundary and the exact warning text |
| `ManifestResultTest` | Merging per-file results; results are immutable |
| `BatchTallyTest` | The completeness rule behind exit code 2 |

## Diagnosis, fixes and evidence

- [DIAGNOSIS.md](DIAGNOSIS.md): the five defects, their root causes and business risk
  (sections 1–5, committed before any code change), and the design rationale for the
  fixes (section 6).
- [evidence/](evidence/README.md): captured before/after output: stress runs,
  thread-count experiment, the phantom 151st vessel, the TRANSHIPMENT compile-time check,
  and timing.

Result after the fixes: `stress 200 16` gives 200/200 correct runs and 30,000/30,000 log
readers closed (before: 0/200 and 0/30,000).

## What to hand in

See the lab brief: DIAGNOSIS.md, committed before your first code change and using the
stress results as evidence; a corrected version that is right under load, with before and
after stress results; a short design rationale; and one improvement. You will talk
through your work in a live review.
