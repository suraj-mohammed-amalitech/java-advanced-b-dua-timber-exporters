import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Tests the completeness rule behind exit code 2.
 */
class BatchTallyTest {

    private static final int EXPECTED_FILES = 150;
    private static final int EXPECTED_RECORDS = 9000;

    @Test
    void runWithAllFilesAndRecordsIsComplete() {
        assertTrue(BatchTally.isComplete(resultWith(EXPECTED_FILES, EXPECTED_RECORDS)));
    }

    @Test
    void runWithAMissingFileIsIncomplete() {
        assertFalse(BatchTally.isComplete(resultWith(EXPECTED_FILES - 1, EXPECTED_RECORDS - 60)));
    }

    @Test
    void runWithAllFilesButMissingRecordsIsIncomplete() {
        assertFalse(BatchTally.isComplete(resultWith(EXPECTED_FILES, EXPECTED_RECORDS - 30)));
    }

    @Test
    void runWithNoFilesIsIncomplete() {
        assertFalse(BatchTally.isComplete(resultWith(0, 0)));
    }

    private static ManifestResult resultWith(int files, int records) {
        return new ManifestResult(Map.of(), 0, Set.of(), records, files);
    }
}
