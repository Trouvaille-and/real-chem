package tech.chemistry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

final class MixtureVessel {
    static final List<MixtureBatch.Form> CHANNELS = List.of(
            MixtureBatch.Form.POWDER, MixtureBatch.Form.LIQUID, MixtureBatch.Form.GAS, MixtureBatch.Form.OIL);
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal CAPACITY = BigDecimal.valueOf(Long.MAX_VALUE);

    /** The volume is stored independently so a solid or liquid remnant below 1 mB survives. */
    record Portion(BigDecimal volume, MixtureBatch composition) {
        Portion {
            if (volume.signum() <= 0 || composition.exactVolume().compareTo(BigDecimal.ONE) != 0)
                throw new IllegalArgumentException("Invalid phase contents");
            if (volume.compareTo(CAPACITY) > 0) throw new ArithmeticException("Phase exceeds tank capacity");
            volume = volume.stripTrailingZeros();
            composition = LavaMixture.expandLegacy(composition);
        }

        static Portion of(MixtureBatch batch) {
            return new Portion(batch.exactVolume(), batch.withVolume(1));
        }

        Portion mix(Portion incoming) {
            var total = volume.add(incoming.volume);
            return new Portion(total, composition.blend(incoming.composition, BigDecimal.ONE,
                    volume.divide(total, PRECISION).doubleValue(),
                    incoming.volume.divide(total, PRECISION).doubleValue()));
        }
    }

    private final EnumMap<MixtureBatch.Form, Portion> contents = new EnumMap<>(MixtureBatch.Form.class);

    Portion snapshot(MixtureBatch.Form form) { return contents.get(form); }

    BigDecimal volume(MixtureBatch.Form form) {
        var part = contents.get(form);
        return part == null ? BigDecimal.ZERO : part.volume();
    }

    MixtureBatch get(MixtureBatch.Form form) {
        var stored = contents.get(form);
        if (form.isFluid()) return stored == null ? null : stored.composition().withVolume(stored.volume());
        long whole = volume(form).longValue();
        return whole == 0 ? null : contents.get(form).composition().withVolume(whole);
    }

    void restore(MixtureBatch.Form form, Portion part) {
        if (!CHANNELS.contains(form) || part.composition().form() != form)
            throw new IllegalArgumentException("Invalid phase snapshot");
        contents.put(form, part);
    }

    void insert(MixtureBatch batch) { insert(batch, id -> false); }

    void insert(MixtureBatch batch, Predicate<String> insoluble) {
        if (!CHANNELS.contains(batch.form())) throw new IllegalArgumentException("Only powder or fluid can enter the vessel.");
        insert(Portion.of(batch), insoluble);
    }

    void insert(Portion incoming, Predicate<String> insoluble) {
        var form = incoming.composition().form();
        if (!CHANNELS.contains(form)) throw new IllegalArgumentException("Only powder or fluid can enter the vessel.");
        if (form.isLiquid()) {
            var separated = separate(incoming, insoluble);
            if (separated != null) {
                var powder = plus(contents.get(MixtureBatch.Form.POWDER), separated.solid());
                var liquid = plus(contents.get(form), separated.liquid());
                contents.put(MixtureBatch.Form.POWDER, powder);
                if (liquid != null) contents.put(form, liquid);
                return;
            }
        }
        contents.merge(form, incoming, Portion::mix);
    }

    void settleLiquid(Predicate<String> insoluble) {
        var before = contents.get(MixtureBatch.Form.LIQUID);
        if (before == null) return;
        var separated = separate(before, insoluble);
        if (separated == null) return;
        var solids = plus(contents.get(MixtureBatch.Form.POWDER), separated.solid());
        contents.put(MixtureBatch.Form.POWDER, solids);
        if (separated.liquid() == null) contents.remove(MixtureBatch.Form.LIQUID);
        else contents.put(MixtureBatch.Form.LIQUID, separated.liquid());
    }

    private record Separation(Portion solid, Portion liquid) {}

    private static Separation separate(Portion incoming, Predicate<String> insoluble) {
        // A single material already in the liquid form can be a melt rather than a suspension.
        if (incoming.composition().components().size() == 1) return null;
        var solid = group(incoming.composition(), insoluble);
        var liquid = group(incoming.composition(), insoluble.negate());
        var solidWeight = weight(solid);
        var liquidWeight = weight(liquid);
        if (solidWeight.signum() == 0) return null;
        if (liquidWeight.signum() == 0)
            return new Separation(canonical(MixtureBatch.Form.POWDER, incoming.volume(), solid, solidWeight), null);
        var combinedWeight = solidWeight.add(liquidWeight);
        BigDecimal solidVolume;
        BigDecimal liquidVolume;
        if (solidWeight.compareTo(liquidWeight) <= 0) {
            solidVolume = incoming.volume().multiply(solidWeight).divide(combinedWeight, PRECISION);
            liquidVolume = incoming.volume().subtract(solidVolume);
        } else {
            liquidVolume = incoming.volume().multiply(liquidWeight).divide(combinedWeight, PRECISION);
            solidVolume = incoming.volume().subtract(liquidVolume);
        }
        return new Separation(canonical(MixtureBatch.Form.POWDER, solidVolume, solid, solidWeight),
                canonical(incoming.composition().form(), liquidVolume, liquid, liquidWeight));
    }

    private static BigDecimal weight(Map<String, Double> components) {
        return components.values().stream().map(BigDecimal::valueOf).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Map<String, Double> group(MixtureBatch batch, Predicate<String> belongs) {
        Map<String, Double> result = new TreeMap<>();
        batch.components().forEach((id, part) -> {
            if (belongs.test(id)) result.put(id, part);
        });
        return result;
    }

    private static Portion canonical(MixtureBatch.Form form, BigDecimal volume, Map<String, Double> components, BigDecimal weight) {
        components.replaceAll((id, fraction) -> BigDecimal.valueOf(fraction).divide(weight, PRECISION).doubleValue());
        return new Portion(volume, new MixtureBatch(form, 1, components));
    }

    private static Portion plus(Portion base, Portion incoming) {
        return base == null ? incoming : incoming == null ? base : base.mix(incoming);
    }

    MixtureBatch drainFluid(MixtureBatch.Form form) {
        if (!form.isFluid()) throw new IllegalArgumentException("Invalid fluid phase");
        var batch = get(form);
        contents.remove(form);
        return batch;
    }

    MixtureBatch take(MixtureBatch.Form form, long amount) {
        var stored = contents.get(form);
        if (stored == null) return null;
        if (amount <= 0 || (form == MixtureBatch.Form.POWDER && amount % MixtureBatch.POWDER_VOLUME != 0))
            throw new IllegalArgumentException("Invalid phase extraction amount");
        var remaining = stored.volume().subtract(BigDecimal.valueOf(amount));
        if (remaining.signum() < 0) throw new IllegalArgumentException("Invalid phase extraction amount");
        if (remaining.signum() == 0) contents.remove(form);
        else contents.put(form, new Portion(remaining, stored.composition()));
        return stored.composition().withVolume(amount);
    }

    MixtureBatch takePowder(int maximumItems) {
        long count = Math.min(maximumItems, volume(MixtureBatch.Form.POWDER).longValue() / MixtureBatch.POWDER_VOLUME);
        return count == 0 ? null : take(MixtureBatch.Form.POWDER, count * MixtureBatch.POWDER_VOLUME);
    }

    void clear(MixtureBatch.Form form) { contents.remove(form); }
    void clear() { contents.clear(); }

    MixtureVessel copy() {
        var copy = new MixtureVessel();
        copy.contents.putAll(contents);
        return copy;
    }

    void replaceWith(MixtureVessel replacement) {
        contents.clear();
        contents.putAll(replacement.contents);
    }
}
