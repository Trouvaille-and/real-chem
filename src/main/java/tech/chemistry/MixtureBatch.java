package tech.chemistry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** One homogeneous batch. Volume uses mB-equivalents; fractions use double precision. */
public record MixtureBatch(Form form, BigDecimal exactVolume, Map<String, Double> components) {
    private static final java.util.regex.Pattern COMPONENT_ID = java.util.regex.Pattern.compile("[a-z0-9_.:/-]+");
    public static final long POWDER_VOLUME = 144;
    public enum Form {
        POWDER, LIQUID, GAS, INGOT, NUGGET, BLOCK, OIL;
        public boolean isLiquid() { return this == LIQUID || this == OIL; }
        public boolean isFluid() { return isLiquid() || this == GAS; }
    }

    public record Split(MixtureBatch taken, MixtureBatch remaining) {}
    public MixtureBatch(Form form, long volume, Map<String, Double> components) {
        this(form, BigDecimal.valueOf(volume), components);
    }

    /** Whole mB for existing callers. Creative fluid transfers use exactVolume(). */
    public long volume() { return exactVolume.longValue(); }

    public MixtureBatch {
        if (form == null || exactVolume == null || exactVolume.signum() <= 0 || components == null || components.isEmpty())
            throw new IllegalArgumentException("Invalid material batch");
        exactVolume = exactVolume.stripTrailingZeros();
        if (exactVolume.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0)
            throw new ArithmeticException("Material volume exceeds capacity");
        if (!form.isFluid() && exactVolume.scale() > 0)
            throw new IllegalArgumentException("Solid item batches use whole mB");
        if (Math.abs(validate(components) - 1) > 1e-12)
            throw new IllegalArgumentException("Component fractions must sum to one");
        components = Map.copyOf(components);
    }

    private static double validate(Map<String, Double> amounts) {
        double total = 0;
        for (var entry : amounts.entrySet()) {
            if (!COMPONENT_ID.matcher(entry.getKey()).matches() || !Double.isFinite(entry.getValue())
                    || entry.getValue() <= 0 || entry.getValue() > 1)
                throw new IllegalArgumentException("Invalid component: " + entry.getKey());
            total += entry.getValue();
        }
        return total;
    }

    /** All components of this mixture. */
    public Map<String, Double> materials() { return components; }

    public static MixtureBatch pure(Form form, long volume, String id) {
        return new MixtureBatch(form, volume, Map.of(id, 1.0));
    }

    public MixtureBatch withVolume(long amount) { return withVolume(BigDecimal.valueOf(amount)); }

    public MixtureBatch withVolume(BigDecimal amount) {
        return new MixtureBatch(form, amount, components);
    }

    MixtureBatch withForm(Form target) { return new MixtureBatch(target, exactVolume, components()); }

    public MixtureBatch asForm(Form target, long amount) {
        return new MixtureBatch(target, amount, components);
    }

    public MixtureBatch mix(MixtureBatch other) {
        if (form != other.form || (form != Form.POWDER && !form.isFluid()))
            throw new IllegalArgumentException("Only powder/powder, liquid/liquid and gas/gas can be mixed");
        return combine(other);
    }

    private MixtureBatch combine(MixtureBatch other) {
        var total = exactVolume.add(other.exactVolume);
        return blend(other, total, exactVolume.divide(total, MathContext.DECIMAL128).doubleValue(),
                other.exactVolume.divide(total, MathContext.DECIMAL128).doubleValue());
    }

    MixtureBatch blend(MixtureBatch other, BigDecimal amount, double ownWeight, double otherWeight) {
        if (components.equals(other.components)) return withVolume(amount);
        Map<String, Double> combined = new TreeMap<>();
        accumulate(combined, components, ownWeight);
        accumulate(combined, other.components, otherWeight);
        return new MixtureBatch(form, amount, combined);
    }

    private static void accumulate(Map<String, Double> combined, Map<String, Double> source, double weight) {
        source.forEach((id, fraction) -> {
            double share = fraction * weight;
            if (share > 0) combined.merge(id, share, Double::sum);
        });
    }

    public Split split(long amount) {
        var remaining = exactVolume.subtract(BigDecimal.valueOf(amount));
        if (amount <= 0 || remaining.signum() < 0) throw new IllegalArgumentException("Invalid split amount");
        return new Split(withVolume(amount), remaining.signum() == 0 ? null : withVolume(remaining));
    }

    public String describe() {
        var entries = components.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Double>, Double>comparing(Map.Entry::getValue).reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> entry.getKey() + " " + Double.toString(entry.getValue() * 100) + "%").toList();
        return form.name().toLowerCase(Locale.ROOT) + " " + exactVolume.toPlainString() + " mB | " + String.join(", ", entries);
    }
}
