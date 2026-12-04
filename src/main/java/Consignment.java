/**
 * A timber consignment record from a vessel manifest.
 * Sealed so that every permitted type is known to the compiler, and
 * exhaustive switches over this interface with no default branch
 * refuse to compile when a new type (e.g. Transhipment) is added
 * to the permits clause until it is handled.
 */
public sealed interface Consignment permits Domestic, Export {

    String vessel();

    String containerId();

    long weightKg();

    /**
     * Returns the legal weight limit for this consignment type.
     * Every new permitted type must implement this, so its own
     * weight rules cannot be forgotten.
     */
    long weightLimit();

    /**
     * Returns true if this consignment exceeds its legal weight limit.
     */
    default boolean isOverweight() {
        return weightKg() > weightLimit();
    }

    /**
     * Formats the overweight warning for any consignment, or returns
     * null if it is within its limit.
     *
     * The switch is exhaustive with NO default branch: when a new
     * consignment type is added to the permits clause, this method
     * stops compiling until the new case is written. A missed type
     * is a compile error, never a silent zero.
     */
    static String overweightWarning(Consignment consignment) {
        if (!consignment.isOverweight()) {
            return null;
        }
        String limitName = switch (consignment) {
            case Domestic domestic -> "domestic limit";
            case Export export -> "export limit";
        };
        return "Overweight: " + consignment.containerId() + " on " + consignment.vessel()
                + ", " + consignment.weightKg() + " kg (" + limitName + " "
                + consignment.weightLimit() + ")";
    }
}
