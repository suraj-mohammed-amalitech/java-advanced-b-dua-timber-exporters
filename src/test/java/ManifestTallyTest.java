import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the parallel tally against the committed sample data and against
 * small hand-written manifests in a temporary directory.
 */
class ManifestTallyTest {

    private static final Path SAMPLE_DATA = Paths.get("data");
    private static final int STRESS_THREADS = 16;
    private static final int SAMPLE_FILES = 150;

    @TempDir
    Path manifestDirectory;

    @BeforeEach
    void resetReaderCounters() {
        ManifestTally.resetReaders();
    }

    @RepeatedTest(20)
    void sampleDataTotalsMatchExpectedOnSixteenThreads() throws Exception {
        String[] expected = Files.readString(SAMPLE_DATA.resolve("EXPECTED.txt")).trim().split(",");
        long expectedGrandTotal = Long.parseLong(expected[0]);
        long expectedOverweight = Long.parseLong(expected[1]);
        int expectedFlags = Integer.parseInt(expected[2]);

        ManifestResult result = ManifestTally.tally(SAMPLE_DATA, STRESS_THREADS);

        long grandTotal = result.vesselTotals().values().stream().mapToLong(Long::longValue).sum();
        assertAll(
                () -> assertEquals(expectedGrandTotal, grandTotal),
                () -> assertEquals(expectedOverweight, result.overweightCount()),
                () -> assertEquals(expectedFlags, result.warnings().size()));
    }

    @Test
    void everyReaderOpenedOnSampleDataIsClosed() throws Exception {
        ManifestTally.tally(SAMPLE_DATA, STRESS_THREADS);

        assertAll(
                () -> assertEquals(SAMPLE_FILES, ManifestTally.getReadersOpened()),
                () -> assertEquals(SAMPLE_FILES, ManifestTally.getReadersClosed()));
    }

    @Test
    void unknownConsignmentTypeFailsTheRunNamingFileAndLine() throws Exception {
        writeManifest("VESSEL_001,DUA001-01,TRANSHIPMENT,20000\n");

        ManifestException cause = tallyFailure();

        assertAll(
                () -> assertEquals(1, cause.getLineNumber()),
                () -> assertTrue(cause.getMessage().contains("TRANSHIPMENT")),
                () -> assertTrue(cause.getFile().endsWith("VESSEL_001_manifest.log")));
    }

    @Test
    void nonNumericWeightFailsTheRunNamingTheLine() throws Exception {
        writeManifest("VESSEL_001,DUA001-01,EXPORT,20000\nVESSEL_001,DUA001-02,EXPORT,heavy\n");

        ManifestException cause = tallyFailure();

        assertAll(
                () -> assertEquals(2, cause.getLineNumber()),
                () -> assertTrue(cause.getMessage().contains("Invalid weight value")));
    }

    @Test
    void lineWithMissingFieldsFailsTheRun() throws Exception {
        writeManifest("VESSEL_001,DUA001-01\n");

        ManifestException cause = tallyFailure();

        assertTrue(cause.getMessage().contains("Expected 4 fields"));
    }

    @Test
    void readerIsClosedWhenManifestIsInvalid() throws Exception {
        writeManifest("VESSEL_001,DUA001-01,TRANSHIPMENT,20000\n");

        tallyFailure();

        assertAll(
                () -> assertEquals(1, ManifestTally.getReadersOpened()),
                () -> assertEquals(1, ManifestTally.getReadersClosed()));
    }

    @Test
    void emptyDirectoryProcessesNoFiles() throws Exception {
        ManifestResult result = ManifestTally.tally(manifestDirectory, STRESS_THREADS);

        assertAll(
                () -> assertEquals(0, result.filesProcessed()),
                () -> assertEquals(0, result.recordsProcessed()));
    }

    @Test
    void emptyManifestCountsAsAFileWithNoRecords() throws Exception {
        writeManifest("");

        ManifestResult result = ManifestTally.tally(manifestDirectory, STRESS_THREADS);

        assertAll(
                () -> assertEquals(1, result.filesProcessed()),
                () -> assertEquals(0, result.recordsProcessed()));
    }

    private void writeManifest(String content) throws IOException {
        Files.writeString(manifestDirectory.resolve("VESSEL_001_manifest.log"), content);
    }

    private ManifestException tallyFailure() {
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> ManifestTally.tally(manifestDirectory, STRESS_THREADS));
        return assertInstanceOf(ManifestException.class, failure.getCause());
    }
}
