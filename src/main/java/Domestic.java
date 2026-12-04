/**
 * A domestic timber consignment, with a 28,000 kg weight limit.
 */
public record Domestic(String vessel, String containerId, long weightKg) implements Consignment {

    public static final long LIMIT_KG = 28000;

    @Override
    public long weightLimit() {
        return LIMIT_KG;
    }
}
