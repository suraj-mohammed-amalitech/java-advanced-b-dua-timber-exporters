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
 * Parallel manifest tally using thread confinement pattern.
 * Each worker processes one file and returns an immutable ManifestResult.
 * The main thread merges results sequentially (no shared mutable state).
 */
public class ManifestTally {
    
    private static final Path DATA = Paths.get("data");
    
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
        List<Path> files = listManifests(dataDirectory);
        List<Callable<ManifestResult>> tasks = new ArrayList<>();
        
        for (Path file : files) {
            tasks.add(() -> processManifest(file));
        }
        
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<ManifestResult>> futures = pool.invokeAll(tasks);
            
            // Merge results sequentially in main thread (no concurrency)
            ManifestResult merged = ManifestResult.empty();
            for (Future<ManifestResult> future : futures) {
                merged = merged.merge(future.get());  // throws if any task failed
            }
            
            return merged;
            
        } finally {
            pool.shutdown();
            if (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
                throw new TimeoutException("Tally pool did not finish within 1 minute");
            }
        }
    }
    
    /**
     * Processes a single manifest file and returns its result.
     * Thread-confined: no shared state, pure function.
     */
    private static ManifestResult processManifest(Path file) throws ManifestException, IOException {
        ManifestResult.Builder builder = ManifestResult.builder();
        
        try (BufferedReader reader = openLog(file)) {
            String line;
            int lineNumber = 0;
            
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                Consignment consignment = parseLine(file, lineNumber, line);
                builder.addConsignment(consignment);
            }
        }
        
        return builder.build();
    }
    
    /**
     * Parses a CSV line into a Consignment record.
     * Uses sealed types to ensure exhaustive handling.
     */
    private static Consignment parseLine(Path file, int lineNumber, String line) throws ManifestException {
        try {
            String[] parts = line.split(",");
            if (parts.length != 4) {
                throw new ManifestException(file, lineNumber, 
                    "Expected 4 fields (vessel,container,type,weight), got " + parts.length);
            }
            
            String vessel = parts[0];
            String containerId = parts[1];
            String type = parts[2];
            long weight = Long.parseLong(parts[3]);
            
            return switch (type) {
                case "DOMESTIC" -> new Domestic(vessel, containerId, weight);
                case "EXPORT" -> new Export(vessel, containerId, weight);
                default -> throw new ManifestException(file, lineNumber, 
                    "Unknown consignment type '" + type + "' for container " + containerId);
            };
            
        } catch (NumberFormatException e) {
            throw new ManifestException(file, lineNumber, "Invalid weight value", e);
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new ManifestException(file, lineNumber, "Malformed line", e);
        }
    }
    
    /**
     * Lists all manifest files in the given directory.
     */
    private static List<Path> listManifests(Path dataDirectory) throws IOException {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dataDirectory, "*.log")) {
            for (Path p : ds) {
                out.add(p);
            }
        }
        out.sort(Comparator.naturalOrder());
        return out;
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
