import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Tests building, merging and immutability of per-file results.
 */
class ManifestResultTest {

    @Test
    void builderCountsRecordsAndOverweightContainers() {
        ManifestResult result = ManifestResult.builder()
                .addConsignment(new Export("VESSEL_001", "DUA001-01", 26500))
                .addConsignment(new Domestic("VESSEL_001", "DUA001-02", 20000))
                .build();

        assertAll(
                () -> assertEquals(46500L, result.vesselTotals().get("VESSEL_001")),
                () -> assertEquals(2, result.recordsProcessed()),
                () -> assertEquals(1, result.overweightCount()),
                () -> assertEquals(1, result.warnings().size()),
                () -> assertEquals(1, result.filesProcessed()));
    }

    @Test
    void mergeAddsWeightsForTheSameVessel() {
        ManifestResult first = singleRecord("VESSEL_001", 10000);
        ManifestResult second = singleRecord("VESSEL_001", 15000);

        ManifestResult merged = first.merge(second);

        assertEquals(25000L, merged.vesselTotals().get("VESSEL_001"));
    }

    @Test
    void mergeAddsFileAndRecordCounts() {
        ManifestResult merged = ManifestResult.empty()
                .merge(singleRecord("VESSEL_001", 10000))
                .merge(singleRecord("VESSEL_002", 12000));

        assertAll(
                () -> assertEquals(2, merged.filesProcessed()),
                () -> assertEquals(2, merged.recordsProcessed()));
    }

    @Test
    void vesselTotalsCannotBeModified() {
        ManifestResult result = singleRecord("VESSEL_001", 10000);

        assertThrows(UnsupportedOperationException.class,
                () -> result.vesselTotals().put("VESSEL_999", 1L));
    }

    @Test
    void warningsCannotBeModified() {
        ManifestResult result = singleRecord("VESSEL_001", 10000);

        assertThrows(UnsupportedOperationException.class,
                () -> result.warnings().add("forged warning"));
    }

    private static ManifestResult singleRecord(String vessel, long weightKg) {
        return ManifestResult.builder()
                .addConsignment(new Domestic(vessel, "DUA000-01", weightKg))
                .build();
    }
}
