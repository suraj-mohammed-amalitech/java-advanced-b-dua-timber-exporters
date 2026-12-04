import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests the weight limits and warning text of each consignment type.
 */
class ConsignmentTest {

    @Test
    void domesticAtItsLimitIsNotOverweight() {
        assertFalse(new Domestic("VESSEL_001", "DUA001-01", 28000).isOverweight());
    }

    @Test
    void domesticOneKilogramOverItsLimitIsOverweight() {
        assertTrue(new Domestic("VESSEL_001", "DUA001-01", 28001).isOverweight());
    }

    @Test
    void exportAtItsLimitIsNotOverweight() {
        assertFalse(new Export("VESSEL_001", "DUA001-01", 26000).isOverweight());
    }

    @Test
    void exportOneKilogramOverItsLimitIsOverweight() {
        assertTrue(new Export("VESSEL_001", "DUA001-01", 26001).isOverweight());
    }

    @Test
    void overweightDomesticWarningNamesContainerVesselAndLimit() {
        Domestic consignment = new Domestic("VESSEL_002", "DUA002-07", 28500);

        String warning = Consignment.overweightWarning(consignment);

        assertEquals("Overweight: DUA002-07 on VESSEL_002, 28500 kg (domestic limit 28000)",
                warning);
    }

    @Test
    void overweightExportWarningNamesContainerVesselAndLimit() {
        Export consignment = new Export("VESSEL_003", "DUA003-11", 26100);

        String warning = Consignment.overweightWarning(consignment);

        assertEquals("Overweight: DUA003-11 on VESSEL_003, 26100 kg (export limit 26000)", warning);
    }

    @Test
    void consignmentWithinItsLimitHasNoWarning() {
        assertNull(Consignment.overweightWarning(new Export("VESSEL_001", "DUA001-01", 20000)));
    }
}
