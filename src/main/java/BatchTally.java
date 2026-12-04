import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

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

    private static final Path DATA = Paths.get("data");
    private static final int SAMPLE_VESSELS = DataGenerator.FILES;
    private static final int SAMPLE_RECORDS = DataGenerator.FILES * DataGenerator.RECORDS_PER_FILE;

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        switch (cmd) {
            case "generate" -> DataGenerator.generate();
            case "stress" -> stress(args.length > 1 ? Integer.parseInt(args[1]) : 200,
                                    args.length > 2 ? Integer.parseInt(args[2]) : 16);
            default -> runOnce();
        }
    }

    /**
     * Runs one tally and prints the daily report.
     * Checks completeness BEFORE printing, so a partial total is never shown.
     * Exits with code 2 if any manifest or record is missing.
     */
    static void runOnce() throws Exception {
        ManifestResult result = ManifestTally.tally(8);

        // Improvement: completeness check. A partial run is reported with
        // expected vs actual counts and a distinct exit code, never a quiet total.
        if (!isComplete(result)) {
            System.err.println("ERROR: Incomplete run, no totals reported.");
            System.err.println("  Expected: " + SAMPLE_VESSELS + " files, " + SAMPLE_RECORDS + " records");
            System.err.println("  Actual:   " + result.filesProcessed() + " files, "
                    + result.recordsProcessed() + " records");
            System.exit(2);
        }

        long grand = 0;
        for (long weight : result.vesselTotals().values()) {
            grand += weight;
        }

        System.out.println(result.vesselTotals().size() + " vessels loaded, " + grand + " kg in total.");
        System.out.println(result.overweightCount() + " containers over their legal limit, for example:");
        // Sorted so the sample lines are identical on every run
        // (Set.copyOf iteration order is randomised per JVM).
        result.warnings().stream().sorted().limit(5).forEach(w -> System.out.println("  " + w));
    }

    /**
     * Returns true when every expected manifest and record was processed.
     */
    static boolean isComplete(ManifestResult result) {
        return result.filesProcessed() == SAMPLE_VESSELS
                && result.recordsProcessed() == SAMPLE_RECORDS;
    }

    /**
     * Stress harness: runs the tally repeatedly on several threads and
     * compares each result against the known correct answer in
     * data/EXPECTED.txt. Also verifies every log reader is closed.
     */
    static void stress(int runs, int threads) throws Exception {
        String[] e = Files.readString(DATA.resolve("EXPECTED.txt")).trim().split(",");
        long expGrand = Long.parseLong(e[0]);
        long expScalar = Long.parseLong(e[1]);
        int expWarnings = Integer.parseInt(e[2]);

        ManifestTally.resetReaders();

        int wrong = 0;
        int crashedRuns = 0;
        int shown = 0;
        for (int i = 0; i < runs; i++) {
            ManifestResult result;
            try {
                result = ManifestTally.tally(threads);
            } catch (Exception ex) {
                // A worker failure now fails the whole run loudly instead
                // of being swallowed by the pool (the old silent-loss defect).
                crashedRuns++;
                wrong++;
                if (shown++ < 10) {
                    System.out.println("run " + i + ": FAILED - " + ex.getMessage());
                }
                continue;
            }

            long grand = 0;
            for (long v : result.vesselTotals().values()) {
                grand += v;
            }
            boolean bad = grand != expGrand
                    || result.overweightCount() != expScalar
                    || result.warnings().size() != expWarnings;
            if (bad) {
                wrong++;
            }
            if (bad && shown++ < 10) {
                System.out.println("run " + i + ": grand " + grand + " (expected " + expGrand
                        + "), overweight containers " + result.overweightCount() + " (expected " + expScalar
                        + "), overweight flags " + result.warnings().size() + " (expected " + expWarnings + ")");
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + ManifestTally.getReadersOpened()
                + ", closed: " + ManifestTally.getReadersClosed());
    }
}
