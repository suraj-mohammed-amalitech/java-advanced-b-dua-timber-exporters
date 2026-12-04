import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * Generates deterministic sample manifest data and the expected answer for the stress harness.
 */
public class DataGenerator {

    public static final int FILES = 150;
    public static final int RECORDS_PER_FILE = 60;

    private static final long SEED = 42;
    private static final int MIN_WEIGHT_KG = 16000;
    private static final int WEIGHT_RANGE_KG = 10600;

    /**
     * Rewrites the manifest files and EXPECTED.txt in the data directory.
     */
    public static void generate() throws IOException {
        Path dataDirectory = ManifestTally.DATA;
        deleteOldManifests(dataDirectory);

        Random random = new Random(SEED);
        ExpectedAnswer expected = new ExpectedAnswer();
        for (int vesselNumber = 1; vesselNumber <= FILES; vesselNumber++) {
            String vessel = String.format("VESSEL_%03d", vesselNumber);
            String manifest = buildManifest(vessel, vesselNumber, random, expected);
            Files.writeString(dataDirectory.resolve(vessel + "_manifest.log"), manifest);
        }

        Files.writeString(dataDirectory.resolve("EXPECTED.txt"), expected.toCsvLine());
        System.out.println("Generated " + FILES + " files. Expected: grand total "
                + expected.grandTotalKg + ", overweight containers " + expected.overweightCount
                + ", " + expected.warnings.size() + " overweight flags.");
    }

    private static void deleteOldManifests(Path dataDirectory) throws IOException {
        Files.createDirectories(dataDirectory);
        try (DirectoryStream<Path> manifests = Files.newDirectoryStream(dataDirectory, "*.log")) {
            for (Path manifest : manifests) {
                Files.delete(manifest);
            }
        }
    }

    private static String buildManifest(String vessel, int vesselNumber, Random random,
            ExpectedAnswer expected) {
        StringBuilder manifest = new StringBuilder();
        for (int recordNumber = 1; recordNumber <= RECORDS_PER_FILE; recordNumber++) {
            String container = String.format("DUA%03d-%02d", vesselNumber, recordNumber);
            boolean export = random.nextBoolean();
            long weightKg = MIN_WEIGHT_KG + random.nextInt(WEIGHT_RANGE_KG);
            manifest.append(vessel).append(',')
                    .append(container)
                    .append(export ? ",EXPORT," : ",DOMESTIC,")
                    .append(weightKg)
                    .append('\n');
            expected.record(vessel, container, weightKg, export);
        }
        return manifest.toString();
    }

    /**
     * Running expected totals. Deliberately computed here, independently of
     * Consignment and ManifestResult, so EXPECTED.txt is an independent check
     * on the tally rather than a copy of its own logic.
     */
    private static final class ExpectedAnswer {
        private long grandTotalKg;
        private long overweightCount;
        private final Set<String> warnings = new HashSet<>();

        void record(String vessel, String container, long weightKg, boolean export) {
            grandTotalKg += weightKg;
            long limitKg = export ? Export.LIMIT_KG : Domestic.LIMIT_KG;
            if (weightKg > limitKg) {
                overweightCount++;
                String limitName = export ? "export limit " : "domestic limit ";
                warnings.add("Overweight: " + container + " on " + vessel + ", " + weightKg
                        + " kg (" + limitName + limitKg + ")");
            }
        }

        String toCsvLine() {
            return grandTotalKg + "," + overweightCount + "," + warnings.size() + "\n";
        }
    }
}
