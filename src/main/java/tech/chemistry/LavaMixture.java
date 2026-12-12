package tech.chemistry;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

final class LavaMixture {
    static final double SOLIDIFICATION_KELVIN = 1273.15;
    static final Map<String, String> SOLID_BY_MELT = Map.of(
            "molten_silicon_dioxide", "silicon_dioxide",
            "molten_iron_ii_oxide", "iron_ii_oxide",
            "molten_aluminum_oxide", "aluminum_oxide",
            "molten_calcium_oxide", "calcium_oxide",
            "molten_calcium_silicate", "calcium_silicate");
    private static final double SHARE = 1.0 / SOLID_BY_MELT.size();
    private static final Map<String, Double> MOLTEN = SOLID_BY_MELT.keySet().stream()
            .collect(Collectors.toUnmodifiableMap(id -> id, id -> SHARE));
    private static final String LEGACY_ID = "vanilla_lava";

    private LavaMixture() {}

    static MixtureBatch molten(int amount) {
        return new MixtureBatch(MixtureBatch.Form.LIQUID, amount, MOLTEN);
    }

    static MixtureBatch expandLegacy(MixtureBatch batch) {
        var lavaShare = batch.components().get(LEGACY_ID);
        if (lavaShare == null) return batch;
        var components = new HashMap<>(batch.components());
        components.remove(LEGACY_ID);
        var constituents = batch.form() == MixtureBatch.Form.LIQUID ? SOLID_BY_MELT.keySet() : SOLID_BY_MELT.values();
        for (var id : constituents) components.merge(id, lavaShare * SHARE, Double::sum);
        return new MixtureBatch(batch.form(), batch.exactVolume(), components);
    }
}
