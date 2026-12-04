/**
 * Represents a domestic timber consignment with a 28,000 kg weight limit.
 */
public record Domestic(String vessel, String containerId, long weightKg) implements Consignment {
    
    public static final long DOMESTIC_LIMIT = 28000;
    
    @Override
    public long weightLimit() {
        return DOMESTIC_LIMIT;
    }
}
