# Evidence Directory

This directory contains **real captured test output** from the original starter code and the fixed version, proving each defect was present and is now fixed.

## Files

| File | Description |
|------|-------------|
| `00-baseline-run-151-vessels.txt` | Normal run on original code showing "151 vessels" phantom from HashMap corruption |
| `01-baseline-stress-200-16.txt` | Stress test on original code: 0/200 correct, crashes, 0/30000 readers closed |
| `02-thread-count-experiment.txt` | Tests with 1 and 2 threads on original code proving defects are concurrency-related |
| `03-after-all-fixes-stress-200-16.txt` | Stress test after all fixes: 200/200 correct, 0 crashes, 30000/30000 closed |
| `04-unknown-type-rejection.txt` | Unknown type fails with exit code 1, clear error naming file and line |
| `05-normal-run-output.txt` | Normal run after fixes showing output format preserved, correct results |
| `06-transhipment-compile-error.txt` | Proof: adding Transhipment to the sealed permits clause breaks compilation |
| `07-timing-before-after.txt` | Median run time before vs after — correctness not bought by serialising |
| `08-baseline-variance.txt` | 3 consecutive baseline stress runs: crashed workers vary 7-16, leak constant |

## Note on Baseline Variance

The baseline numbers (crashed workers, exact counts) vary slightly across runs due to race timing. This is expected and proves the defects are non-deterministic. The captured evidence shows one representative run; your reproduction may show slightly different numbers with the same patterns.

## Commands to Reproduce

All baseline tests run on the original starter code from `java-advanced-b-dua-timber-exporters.zip`:

```bash
# Baseline stress (original code)
java -cp target/classes BatchTally stress 200 16

# Thread experiment (original code)
java -cp target/classes BatchTally stress 50 1
java -cp target/classes BatchTally stress 100 2

# Baseline normal run (original code, may need multiple runs to see 151 vessels)
java -cp target/classes BatchTally run

# After fixes (current code)
java -cp target/classes BatchTally stress 200 16
java -cp target/classes BatchTally run

# Unknown type test (current code, requires adding TRANSHIPMENT line to a manifest)
# See evidence/04-unknown-type-rejection.txt for the test setup
```
