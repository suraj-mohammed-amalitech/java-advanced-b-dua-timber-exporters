/**
 * Represents an export timber consignment with a 26,000 kg weight limit.
 */
public record Export(String vessel, String containerId, long weightKg) implements Consignment {
    
    public static final long EXPORT_LIMIT = 26000;
    
    @Override
    public long weightLimit() {
        return EXPORT_LIMIT;
    }
}
