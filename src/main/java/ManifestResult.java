import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Immutable tally result. Each worker builds one for a single manifest
 * file; the main thread merges them into the result for the whole run.
 */
public record ManifestResult(
    Map<String, Long> vesselTotals,
    long overweightCount,
    Set<String> warnings,
    int recordsProcessed,
    int filesProcessed
) {

    /**
     * Creates an empty result, used as the starting point for merging.
     */
    public static ManifestResult empty() {
        return new ManifestResult(Map.of(), 0, Set.of(), 0, 0);
    }

    /**
     * Creates a new builder for one manifest file.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Ensures immutability by copying collections.
     */
    public ManifestResult {
        vesselTotals = Map.copyOf(vesselTotals);
        warnings = Set.copyOf(warnings);
    }

    /**
     * Returns the total weight loaded across all vessels.
     */
    public long grandTotalKg() {
        long grandTotal = 0;
        for (long vesselWeight : vesselTotals.values()) {
            grandTotal += vesselWeight;
        }
        return grandTotal;
    }

    /**
     * Merges two results into a new one.
     */
    public ManifestResult merge(ManifestResult other) {
        Map<String, Long> merged = new HashMap<>(this.vesselTotals);
        other.vesselTotals.forEach((vessel, weight) ->
            merged.merge(vessel, weight, Long::sum));

        Set<String> allWarnings = new HashSet<>(this.warnings);
        allWarnings.addAll(other.warnings);

        return new ManifestResult(
            merged,
            this.overweightCount + other.overweightCount,
            allWarnings,
            this.recordsProcessed + other.recordsProcessed,
            this.filesProcessed + other.filesProcessed
        );
    }

    /**
     * Builder for one manifest file (mutable while building, confined to one worker).
     */
    public static class Builder {
        private final Map<String, Long> vesselTotals = new HashMap<>();
        private long overweightCount = 0;
        private final Set<String> warnings = new HashSet<>();
        private int recordsProcessed = 0;

        public Builder addConsignment(Consignment consignment) {
            vesselTotals.merge(consignment.vessel(), consignment.weightKg(), Long::sum);
            recordsProcessed++;

            String warning = Consignment.overweightWarning(consignment);
            if (warning != null) {
                overweightCount++;
                warnings.add(warning);
            }

            return this;
        }

        /**
         * One builder is one file, so filesProcessed is always 1 here.
         */
        public ManifestResult build() {
            return new ManifestResult(vesselTotals, overweightCount, warnings, recordsProcessed, 1);
        }
    }
}
