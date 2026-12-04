import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * CLI entry point for Dua Timber Exporters' daily manifest tally.
 *
 * Delegates all real work: parsing to the sealed Consignment model,
 * the parallel tally to ManifestTally (thread confinement), data
 * generation to DataGenerator, and keeps only the CLI dispatch,
 * the report printer with the completeness check, and the stress
 * harness here.
 *
 * Exit codes: 0 = success, 1 = crash or invalid data,
 * 2 = incomplete run (missing files or records).
 */
public class BatchTally {

    private static final int SAMPLE_VESSELS = DataGenerator.FILES;
    private static final int SAMPLE_RECORDS = DataGenerator.FILES * DataGenerator.RECORDS_PER_FILE;
    private static final int RUN_THREADS = 8;
    private static final int EXAMPLE_WARNINGS = 5;
    private static final int EXIT_INCOMPLETE_RUN = 2;
    private static final int DEFAULT_STRESS_RUNS = 200;
    private static final int DEFAULT_STRESS_THREADS = 16;
    private static final int MAX_RUNS_SHOWN = 10;

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "run";
        switch (command) {
            case "generate" -> DataGenerator.generate();
            case "stress" -> stress(intArgument(args, 1, DEFAULT_STRESS_RUNS),
                    intArgument(args, 2, DEFAULT_STRESS_THREADS));
            default -> runOnce();
        }
    }

    private static int intArgument(String[] args, int index, int defaultValue) {
        return args.length > index ? Integer.parseInt(args[index]) : defaultValue;
    }

    /**
     * Runs one tally and prints the daily report.
     * Checks completeness BEFORE printing, so a partial total is never shown.
     */
    static void runOnce() throws Exception {
        ManifestResult result = ManifestTally.tally(RUN_THREADS);
        if (!isComplete(result)) {
            reportIncompleteRun(result);
            System.exit(EXIT_INCOMPLETE_RUN);
        }
        printReport(result);
    }

    /**
     * Returns true when every expected manifest and record was processed.
     */
    static boolean isComplete(ManifestResult result) {
        return result.filesProcessed() == SAMPLE_VESSELS
                && result.recordsProcessed() == SAMPLE_RECORDS;
    }

    private static void reportIncompleteRun(ManifestResult result) {
        System.err.println("ERROR: Incomplete run, no totals reported.");
        System.err.println("  Expected: " + SAMPLE_VESSELS + " files, "
                + SAMPLE_RECORDS + " records");
        System.err.println("  Actual:   " + result.filesProcessed() + " files, "
                + result.recordsProcessed() + " records");
    }

    private static void printReport(ManifestResult result) {
        System.out.println(result.vesselTotals().size() + " vessels loaded, "
                + result.grandTotalKg() + " kg in total.");
        System.out.println(result.overweightCount()
                + " containers over their legal limit, for example:");
        // Sorted so the example lines are identical on every run
        // (Set.copyOf iteration order is randomised per JVM).
        result.warnings().stream()
                .sorted()
                .limit(EXAMPLE_WARNINGS)
                .forEach(warning -> System.out.println("  " + warning));
    }

    /**
     * Stress harness: runs the tally repeatedly on several threads and
     * compares each result against the known correct answer in
     * data/EXPECTED.txt. Also verifies every log reader is closed.
     * A worker failure fails the whole run loudly and is counted as a crashed
     * run, instead of being swallowed by the pool (the old silent-loss defect).
     */
    static void stress(int runs, int threads) throws Exception {
        ExpectedTotals expected = ExpectedTotals.read(ManifestTally.DATA.resolve("EXPECTED.txt"));
        ManifestTally.resetReaders();
        int wrongRuns = 0;
        int crashedRuns = 0;
        for (int run = 0; run < runs; run++) {
            Optional<String> problem;
            try {
                problem = expected.describeMismatch(ManifestTally.tally(threads));
            } catch (Exception failure) {
                crashedRuns++;
                problem = Optional.of("FAILED - " + failure.getMessage());
            }
            if (problem.isPresent()) {
                wrongRuns++;
                if (wrongRuns <= MAX_RUNS_SHOWN) {
                    System.out.println("run " + run + ": " + problem.get());
                }
            }
        }
        printStressSummary(runs, threads, wrongRuns, crashedRuns);
    }

    private static void printStressSummary(int runs, int threads, int wrongRuns, int crashedRuns) {
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrongRuns
                + " wrong, " + crashedRuns + " with a crashed worker, "
                + (runs - wrongRuns) + " correct");
        System.out.println("--- log readers opened: " + ManifestTally.getReadersOpened()
                + ", closed: " + ManifestTally.getReadersClosed());
    }

    /**
     * The known correct answer written by DataGenerator to EXPECTED.txt.
     */
    private record ExpectedTotals(long grandTotalKg, long overweightCount, int flagCount) {

        static ExpectedTotals read(Path file) throws IOException {
            String[] fields = Files.readString(file).trim().split(",");
            return new ExpectedTotals(Long.parseLong(fields[0]), Long.parseLong(fields[1]),
                    Integer.parseInt(fields[2]));
        }

        /**
         * Returns a description of every difference from the expected answer,
         * or empty when the result is correct.
         */
        Optional<String> describeMismatch(ManifestResult result) {
            long grandTotal = result.grandTotalKg();
            boolean correct = grandTotal == grandTotalKg
                    && result.overweightCount() == overweightCount
                    && result.warnings().size() == flagCount;
            if (correct) {
                return Optional.empty();
            }
            return Optional.of("grand " + grandTotal + " (expected " + grandTotalKg
                    + "), overweight containers " + result.overweightCount()
                    + " (expected " + overweightCount + "), overweight flags "
                    + result.warnings().size() + " (expected " + flagCount + ")");
        }
    }
}
