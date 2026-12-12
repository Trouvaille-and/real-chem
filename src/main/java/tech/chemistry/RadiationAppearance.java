package tech.chemistry;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.item.ItemStack;

/** Gameplay radiation grades, weighted by atomic fraction within each species and volume across species. */
record RadiationAppearance(double halo, double noise) {
    static final RadiationAppearance NONE = new RadiationAppearance(0, 0);
    private static final Map<String, RadiationAppearance> BY_SYMBOL = new HashMap<>();
    private static final Map<String, RadiationAppearance> ELEMENTS = new HashMap<>();
    static {
        for (var element : TechChemistry.ELEMENT_TABLE.elements()) {
            int z = element.atomicNumber();
            var grade = z < 92 ? NONE : new RadiationAppearance(
                    Math.min(1, (z - 91) / 12.0), Math.clamp((z - 103) / 15.0, 0, 1));
            BY_SYMBOL.put(element.symbol(), grade);
            ELEMENTS.put(element.id(), grade);
        }
    }

    static RadiationAppearance of(ItemStack stack) {
        var batch = MixtureItems.batch(stack);
        return batch == null ? NONE : of(batch);
    }

    static RadiationAppearance of(MixtureBatch batch) {
        double halo = 0, noise = 0;
        for (var entry : batch.components().entrySet()) {
            var grade = ELEMENTS.get(entry.getKey());
            if (grade == null) grade = compounds.getOrDefault(entry.getKey(), NONE);
            halo += grade.halo * entry.getValue();
            noise += grade.noise * entry.getValue();
        }
        return halo == 0 ? NONE : new RadiationAppearance(Math.min(1, halo), Math.min(1, noise));
    }

    private static RadiationAppearance atoms(Map<String, Integer> atoms) {
        int count = 0;
        double halo = 0, noise = 0;
        for (var atom : atoms.entrySet()) {
            var grade = BY_SYMBOL.getOrDefault(atom.getKey(), NONE);
            count += atom.getValue();
            halo += grade.halo * atom.getValue();
            noise += grade.noise * atom.getValue();
        }
        return halo == 0 ? NONE : new RadiationAppearance(halo / count, noise / count);
    }

    private static volatile Map<String, RadiationAppearance> compounds = Map.of();

    static Map<String, RadiationAppearance> compounds() { return compounds; }

    static void setCompounds(Map<String, RadiationAppearance> grades) { compounds = Map.copyOf(grades); }

    static void reload(ChemistryCatalog catalog) {
        Map<String, RadiationAppearance> grades = new HashMap<>();
        for (String id : catalog.substanceIds()) {
            var grade = atoms(catalog.substance(id).atoms());
            if (grade != NONE) grades.put(id, grade);
        }
        compounds = Map.copyOf(grades);
    }
}
