package tech.chemistry;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToIntFunction;

/** Ionic amounts use the same mole-equivalent fractions as other mixtures. */
final class SaltMixtures {
    private SaltMixtures() {}

    static MixtureBatch pair(String anion, int anionCharge, String cation, int cationCharge, long volume) {
        if (anion.equals(cation) || anionCharge >= 0 || cationCharge <= 0)
            throw new IllegalArgumentException("Salt requires an anion and a cation");
        long negative = -(long) anionCharge;
        long common = gcd(negative, cationCharge);
        long anionCount = cationCharge / common;
        long cationCount = negative / common;
        long total = anionCount + cationCount;
        return new MixtureBatch(MixtureBatch.Form.POWDER, volume,
                Map.of(anion, (double) anionCount / total, cation, (double) cationCount / total));
    }

    static MixtureBatch powder(Map<String, Integer> counts, ToIntFunction<String> charges, long volume) {
        return new MixtureBatch(MixtureBatch.Form.POWDER, volume, fractions(counts, charges));
    }

    static Map<String, Double> fractions(Map<String, Integer> counts, ToIntFunction<String> charges) {
        long total = 0, charge = 0;
        for (var entry : counts.entrySet()) {
            int count = entry.getValue();
            int ionCharge = charges.applyAsInt(entry.getKey());
            if (count <= 0 || ionCharge == 0) throw new IllegalArgumentException("Salt requires positive counts of ions");
            total = Math.addExact(total, count);
            charge = Math.addExact(charge, (long) count * ionCharge);
        }
        if (total == 0 || charge != 0) throw new IllegalArgumentException("Salt must have zero net charge");
        Map<String, Double> result = new TreeMap<>();
        for (var entry : counts.entrySet())
            result.put(entry.getKey(), (double) entry.getValue() / total);
        return result;
    }

    private static long gcd(long first, long second) {
        while (second != 0) {
            long remainder = first % second;
            first = second;
            second = remainder;
        }
        return first;
    }
}
