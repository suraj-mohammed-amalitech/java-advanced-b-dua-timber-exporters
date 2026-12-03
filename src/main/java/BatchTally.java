import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

// Dua Timber Exporters: daily manifest tally.
// Reads the port's manifest files, one per vessel, totals the weight loaded on each
// vessel, and flags every container over its legal limit before the ship sails.
// Domestic and export consignments have different limits. It works in a quiet week.
// Run "stress" to see the trouble the clerks keep hitting.
public class BatchTally {

    static final int FILES = 150;
    static final int RECORDS_PER_FILE = 60;
    static final Path DATA = Paths.get("data");

    // Shared tallies, now genuinely thread-safe
    final Map<String, Long> totals = new ConcurrentHashMap<>();      // kilograms loaded per vessel
    final AtomicLong overweightContainers = new AtomicLong();        // containers over their legal limit
    final Set<String> warnings = ConcurrentHashMap.newKeySet();      // one flag per overweight container

    // Tracks records processed for completeness check
    final AtomicInteger recordsProcessed = new AtomicInteger();
    
    // Counts every log reader opened and closed. The stress mode reports them.
    static final AtomicInteger READERS_OPENED = new AtomicInteger();
    static final AtomicInteger READERS_CLOSED = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        switch (cmd) {
            case "generate" -> generate();
            case "stress" -> stress(args.length > 1 ? Integer.parseInt(args[1]) : 200,
                                    args.length > 2 ? Integer.parseInt(args[2]) : 16);
            default -> new BatchTally().runOnce();
        }
    }

    // Read one log file and add its records to the shared tallies.
    void processFile(Path f) throws IOException {
        try (BufferedReader r = openLog(f)) {
            String line;
            while ((line = r.readLine()) != null) {
                recordsProcessed.incrementAndGet();
                String[] p = line.split(",");
                String key = p[0];
                String id = p[1];
                String type = p[2];
                long value = Long.parseLong(p[3]);
                if (type.equals("DOMESTIC")) {
                    totals.merge(key, value, Long::sum);
                    if (value > 28000) {
                        overweightContainers.incrementAndGet();
                        addWarning("Overweight: " + id + " on " + key + ", " + value + " kg (domestic limit 28000)");
                    }
                } else if (type.equals("EXPORT")) {
                    totals.merge(key, value, Long::sum);
                    if (value > 26000) {
                        overweightContainers.incrementAndGet();
                        addWarning("Overweight: " + id + " on " + key + ", " + value + " kg (export limit 26000)");
                    }
                } else {
                    throw new IllegalArgumentException("Unknown consignment type '" + type + "' in " + f + " for container " + id);
                }
            }
        }
    }

    void addWarning(String msg) {
        warnings.add(msg);  // Set.add is atomic and naturally rejects duplicates
    }

    long tally(int threads) throws Exception {
        totals.clear(); overweightContainers.set(0); warnings.clear(); recordsProcessed.set(0);
        List<Callable<Void>> tasks = new ArrayList<>();
        for (Path f : listData()) {
            tasks.add(() -> { processFile(f); return null; });
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (Future<Void> result : pool.invokeAll(tasks)) {
                result.get();   // rethrows any task failure as ExecutionException
            }
        } finally {
            pool.shutdown();
            if (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
                throw new TimeoutException("Tally pool did not finish within 1 minute");
            }
        }
        long grand = 0;
        for (long v : totals.values()) grand += v;
        return grand;
    }

    void runOnce() throws Exception {
        long grand = tally(8);
        int filesRead = totals.size();
        int recordsRead = recordsProcessed.get();
        int expectedRecords = FILES * RECORDS_PER_FILE;
        
        System.out.println(filesRead + " vessels loaded, " + grand + " kg in total.");
        System.out.println(overweightContainers + " containers over their legal limit, for example:");
        warnings.stream().limit(5).forEach(w -> System.out.println("  " + w));
        
        // Completeness check: verify all files and records processed
        if (filesRead != FILES || recordsRead != expectedRecords) {
            System.err.println("\nWARNING: Incomplete run detected!");
            System.err.println("  Expected: " + FILES + " files, " + expectedRecords + " records");
            System.err.println("  Actual:   " + filesRead + " files, " + recordsRead + " records");
            System.exit(2);  // Exit code 2 = incomplete data (distinct from crash = 1)
        }
    }

    static BufferedReader openLog(Path f) throws IOException {
        READERS_OPENED.incrementAndGet();
        return new BufferedReader(new FileReader(f.toFile())) {
            @Override public void close() throws IOException {
                READERS_CLOSED.incrementAndGet();
                super.close();
            }
        };
    }

    static List<Path> listData() throws IOException {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) out.add(p);
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    // ---------------------------------------------------------------- generate
    static void generate() throws IOException {
        Files.createDirectories(DATA);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) Files.delete(p);
        }
        Random rnd = new Random(42);
        long expectedGrand = 0, expectedScalar = 0;
        Set<String> expectedWarnings = new HashSet<>();
        for (int i = 0; i < FILES; i++) {
            StringBuilder sb = new StringBuilder();
            String vessel = String.format("VESSEL_%03d", i + 1);
            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String container = String.format("DUA%03d-%02d", i + 1, j + 1);
                boolean export = rnd.nextBoolean();
                long kg = 16000 + rnd.nextInt(10600);
                long limit = export ? 26000 : 28000;
                sb.append(vessel).append(',').append(container).append(export ? ",EXPORT," : ",DOMESTIC,").append(kg).append('\n');
                expectedGrand += kg;
                if (kg > limit) {
                    expectedScalar++;
                    expectedWarnings.add("Overweight: " + container + " on " + vessel + ", " + kg + " kg ("
                            + (export ? "export limit 26000" : "domestic limit 28000") + ")");
                }
            }
            Files.writeString(DATA.resolve(vessel + "_manifest.log"), sb.toString());
        }
        Files.writeString(DATA.resolve("EXPECTED.txt"),
                expectedGrand + "," + expectedScalar + "," + expectedWarnings.size() + "\n");
        System.out.println("Generated " + FILES + " files. Expected: grand total " + expectedGrand
                + ", overweight containers " + expectedScalar + ", " + expectedWarnings.size() + " overweight flags.");
    }

    // ---------------------------------------------------------------- stress
    static void stress(int runs, int threads) throws Exception {
        String[] e = Files.readString(DATA.resolve("EXPECTED.txt")).trim().split(",");
        long expGrand = Long.parseLong(e[0]), expScalar = Long.parseLong(e[1]);
        int expWarnings = Integer.parseInt(e[2]);
        AtomicInteger crashedWorkers = new AtomicInteger();
        Thread.setDefaultUncaughtExceptionHandler((t, ex) -> crashedWorkers.incrementAndGet());
        READERS_OPENED.set(0);
        READERS_CLOSED.set(0);
        int wrong = 0, crashedRuns = 0, shown = 0;
        for (int i = 0; i < runs; i++) {
            int before = crashedWorkers.get();
            BatchTally job = new BatchTally();
            long grand = job.tally(threads);
            boolean crashed = crashedWorkers.get() > before;
            boolean bad = grand != expGrand || job.overweightContainers.get() != expScalar || job.warnings.size() != expWarnings;
            if (crashed) crashedRuns++;
            if (bad) wrong++;
            if ((crashed || bad) && shown++ < 10) {
                System.out.println("run " + i + ": grand " + grand + " (expected " + expGrand + "), overweight containers "
                        + job.overweightContainers + " (expected " + expScalar + "), overweight flags " + job.warnings.size()
                        + " (expected " + expWarnings + ")" + (crashed ? ", a worker thread crashed" : ""));
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + READERS_OPENED.get() + ", closed: " + READERS_CLOSED.get());
    }
}
