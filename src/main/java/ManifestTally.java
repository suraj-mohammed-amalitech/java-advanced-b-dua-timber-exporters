import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Parallel manifest tally using thread confinement.
 * Each worker processes one file and returns an immutable ManifestResult.
 * The main thread merges results sequentially (no shared mutable state).
 */
public class ManifestTally {

    /** The directory holding the manifests, the expected answer and the generated data. */
    static final Path DATA = Paths.get("data");

    private static final long POOL_TIMEOUT_MINUTES = 1;
    private static final int FIELDS_PER_LINE = 4;

    // Tracks log readers for stress harness verification
    private static final AtomicInteger READERS_OPENED = new AtomicInteger();
    private static final AtomicInteger READERS_CLOSED = new AtomicInteger();

    /**
     * Runs the tally over the data directory with the specified number of worker threads.
     * Returns the merged result from all manifest files.
     */
    public static ManifestResult tally(int threads) throws Exception {
        return tally(DATA, threads);
    }

    /**
     * Runs the tally over the manifests in the given directory.
     * Lets tests point the job at a temporary directory instead of the real data.
     */
    public static ManifestResult tally(Path dataDirectory, int threads) throws Exception {
        List<Callable<ManifestResult>> tasks = new ArrayList<>();
        for (Path file : listManifests(dataDirectory)) {
            tasks.add(() -> processManifest(file));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            return mergeResults(pool.invokeAll(tasks));
        } finally {
            pool.shutdown();
            if (!pool.awaitTermination(POOL_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                throw new TimeoutException(
                        "Tally pool did not finish within " + POOL_TIMEOUT_MINUTES + " minute(s)");
            }
        }
    }

    /**
     * Merges the per-file results on the calling thread.
     * Future.get() rethrows the failure of any task, so no failure is lost.
     */
    private static ManifestResult mergeResults(List<Future<ManifestResult>> futures)
            throws Exception {
        ManifestResult merged = ManifestResult.empty();
        for (Future<ManifestResult> future : futures) {
            merged = merged.merge(future.get());
        }
        return merged;
    }

    /**
     * Processes a single manifest file and returns its result.
     * Thread-confined: no shared state.
     */
    private static ManifestResult processManifest(Path file)
            throws ManifestException, IOException {
        ManifestResult.Builder builder = ManifestResult.builder();
        try (BufferedReader reader = openLog(file)) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                builder.addConsignment(parseLine(file, lineNumber, line));
            }
        }
        return builder.build();
    }

    /**
     * Parses a CSV line into a Consignment record.
     * An unknown type or a malformed line fails with the file and line number.
     */
    private static Consignment parseLine(Path file, int lineNumber, String line)
            throws ManifestException {
        String[] fields = line.split(",");
        if (fields.length != FIELDS_PER_LINE) {
            throw new ManifestException(file, lineNumber,
                    "Expected 4 fields (vessel,container,type,weight), got " + fields.length);
        }
        String vessel = fields[0];
        String containerId = fields[1];
        String type = fields[2];
        long weightKg = parseWeight(file, lineNumber, fields[3]);
        return switch (type) {
            case "DOMESTIC" -> new Domestic(vessel, containerId, weightKg);
            case "EXPORT" -> new Export(vessel, containerId, weightKg);
            default -> throw new ManifestException(file, lineNumber,
                    "Unknown consignment type '" + type + "' for container " + containerId);
        };
    }

    private static long parseWeight(Path file, int lineNumber, String weightField)
            throws ManifestException {
        try {
            return Long.parseLong(weightField);
        } catch (NumberFormatException e) {
            throw new ManifestException(file, lineNumber, "Invalid weight value", e);
        }
    }

    /**
     * Lists all manifest files in the given directory, in name order.
     */
    private static List<Path> listManifests(Path dataDirectory) throws IOException {
        List<Path> manifests = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dataDirectory, "*.log")) {
            for (Path manifest : entries) {
                manifests.add(manifest);
            }
        }
        manifests.sort(Comparator.naturalOrder());
        return manifests;
    }

    /**
     * Opens a log file and tracks opened/closed counts for stress verification.
     */
    private static BufferedReader openLog(Path file) throws IOException {
        READERS_OPENED.incrementAndGet();
        return new BufferedReader(new FileReader(file.toFile())) {
            @Override
            public void close() throws IOException {
                READERS_CLOSED.incrementAndGet();
                super.close();
            }
        };
    }

    /**
     * Returns the count of log readers opened (for stress harness).
     */
    public static int getReadersOpened() {
        return READERS_OPENED.get();
    }

    /**
     * Returns the count of log readers closed (for stress harness).
     */
    public static int getReadersClosed() {
        return READERS_CLOSED.get();
    }

    /**
     * Resets the reader counters. Called once by the stress harness
     * before its run loop so counts accumulate across all runs.
     */
    public static void resetReaders() {
        READERS_OPENED.set(0);
        READERS_CLOSED.set(0);
    }
}
