import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * Generates deterministic sample manifest data for testing.
 */
public class DataGenerator {
    
    public static final int FILES = 150;
    public static final int RECORDS_PER_FILE = 60;
    private static final Path DATA = Paths.get("data");
    
    /**
     * Generates sample manifest files in the data directory.
     * Uses seed 42 for deterministic output.
     */
    public static void generate() throws IOException {
        Files.createDirectories(DATA);
        
        // Clear existing manifest files
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) {
                Files.delete(p);
            }
        }
        
        Random rnd = new Random(42);
        long expectedGrand = 0;
        long expectedScalar = 0;
        Set<String> expectedWarnings = new HashSet<>();
        
        for (int i = 0; i < FILES; i++) {
            StringBuilder sb = new StringBuilder();
            String vessel = String.format("VESSEL_%03d", i + 1);
            
            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String container = String.format("DUA%03d-%02d", i + 1, j + 1);
                boolean export = rnd.nextBoolean();
                long kg = 16000 + rnd.nextInt(10600);
                long limit = export ? Export.EXPORT_LIMIT : Domestic.DOMESTIC_LIMIT;
                
                sb.append(vessel).append(',')
                  .append(container)
                  .append(export ? ",EXPORT," : ",DOMESTIC,")
                  .append(kg)
                  .append('\n');
                
                expectedGrand += kg;
                
                if (kg > limit) {
                    expectedScalar++;
                    expectedWarnings.add("Overweight: " + container + " on " + vessel 
                        + ", " + kg + " kg (" 
                        + (export ? "export limit " + Export.EXPORT_LIMIT 
                                  : "domestic limit " + Domestic.DOMESTIC_LIMIT) + ")");
                }
            }
            
            Files.writeString(DATA.resolve(vessel + "_manifest.log"), sb.toString());
        }
        
        // Write expected values for stress harness
        Files.writeString(DATA.resolve("EXPECTED.txt"),
            expectedGrand + "," + expectedScalar + "," + expectedWarnings.size() + "\n");
        
        System.out.println("Generated " + FILES + " files. Expected: grand total " 
            + expectedGrand + ", overweight containers " + expectedScalar 
            + ", " + expectedWarnings.size() + " overweight flags.");
    }
}
