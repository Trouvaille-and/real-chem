package tech.chemistry;

import java.math.BigDecimal;
import java.util.List;

/** Integration surface for fluid, inventory, and world implementations in other mods. */
public final class ChemistryApi {
    private ChemistryApi() {}

    public record Phase(BigDecimal volume, MixtureBatch unitComposition) {
        public Phase {
            if (volume.signum() <= 0 || !MixtureVessel.CHANNELS.contains(unitComposition.form())
                    || unitComposition.exactVolume().compareTo(BigDecimal.ONE) != 0)
                throw new IllegalArgumentException("Expected a positive volume and a unit phase composition");
        }

        public static Phase of(MixtureBatch batch) {
            return new Phase(batch.exactVolume(), batch.withVolume(1));
        }

        /** A partial mB of solid must remain in the vessel, never round it to an item. */
        public java.util.Optional<MixtureBatch> asBatch() {
            if (!unitComposition.form().isFluid() && volume.stripTrailingZeros().scale() > 0)
                return java.util.Optional.empty();
            return java.util.Optional.of(unitComposition.withVolume(volume));
        }
    }

    public enum State { SOLID, LIQUID, GAS, SUPERCRITICAL }
    public record Material(String id, String name, String formula, String normalPhase, int charge,
                           java.util.Map<String, Integer> atoms, int baseRgb, String tags) {}
    public record Recipe(String id, String scope, String inputPhase, java.util.Map<String, Integer> inputs,
                         java.util.Map<String, Integer> outputs, String conditions) {}

    /** Read-only snapshot of the registered data. Reacquire after a server data reload. */
    public static final class Registry {
        private final ChemistryCatalog catalog;
        private Registry(ChemistryCatalog catalog) { this.catalog = catalog; }
        public java.util.Set<String> materials() { return catalog.substanceIds(); }
        public java.util.Set<String> recipes() { return catalog.reactionIds(); }
        public java.util.Set<String> recipesFor(String id) { return java.util.Set.copyOf(catalog.reactionsFor(id)); }

        public java.util.Optional<Material> material(String id) {
            return java.util.Optional.ofNullable(catalog.substance(id)).map(s -> new Material(s.id(), s.name(),
                    s.formula(), s.phase(), s.charge(), java.util.Map.copyOf(s.atoms()), s.color(), s.tags()));
        }

        public java.util.Optional<Recipe> recipe(String id) {
            return java.util.Optional.ofNullable(catalog.reaction(id)).map(r -> new Recipe(r.id(), r.scope(),
                    r.phase(), java.util.Map.copyOf(r.inputs()), java.util.Map.copyOf(r.outputs()), r.conditions()));
        }

        /** Bulk phase for a neutral molecule, independent of dissolution and evaporation rates. */
        public State phaseAt(String id, double kelvin, double kPa) {
            var s = catalog.substance(id);
            if (s == null || s.charge() != 0 || !Double.isFinite(kelvin) || kelvin <= 0
                    || !Double.isFinite(kPa) || kPa < 0) throw new IllegalArgumentException("Invalid phase query: " + id);
            return State.valueOf(MolecularPhases.phase(catalog, id, kelvin, kPa).name());
        }
    }

    public static java.util.Optional<Registry> registry() {
        return java.util.Optional.ofNullable(TechChemistry.DATA.rules()).map(r -> new Registry(r.catalog));
    }

    /** Composition per item, without consuming the stack. */
    public static java.util.Optional<MixtureBatch> item(net.minecraft.world.item.ItemStack stack) {
        return stack.isEmpty() ? java.util.Optional.empty() : java.util.Optional.ofNullable(MixtureItems.batch(stack));
    }

    public enum EquilibriumMethod { LOG, RECIPROCAL, SQRT }
    public record Conditions(double kelvin, double fixedVolumeLiters, double pressureKPa, boolean constantPressure,
                             double contact, String catalyst, EquilibriumMethod method, double seconds) {
        public Conditions {
            if (!inRange(kelvin, 1, 5000) || !inRange(fixedVolumeLiters, 1, 100000)
                    || !inRange(pressureKPa, .001, ReactorControl.MAX_PRESSURE) || !inRange(contact, .25, 16)
                    || !inRange(seconds, 0, 60) || catalyst == null || method == null)
                throw new IllegalArgumentException("Invalid reactor conditions");
        }
        private static boolean inRange(double value, double min, double max) {
            return Double.isFinite(value) && value >= min && value <= max;
        }
    }

    public record Step(List<Phase> phases, int reactions, double heatJoules, double massGrams,
                       double heatCapacity, double pressureKPa, double headspaceLiters) {}

    /** Run a timed reactor step. Callers own the reactor inventory and apply all returned phases together. */
    public static Step advanceReactor(List<Phase> input, Conditions conditions) {
        return advance(input, conditions, false);
    }

    /** Run a timed step for recipes assigned to the sintering furnace. */
    public static Step advanceSintering(List<Phase> input, Conditions conditions) {
        return advance(input, conditions, true);
    }

    private static Step advance(List<Phase> input, Conditions conditions, boolean sintering) {
        var vessel = new MixtureVessel();
        for (var phase : input) {
            var form = phase.unitComposition().form();
            if (vessel.snapshot(form) != null) throw new IllegalArgumentException("Duplicate reactor phase: " + form);
            vessel.restore(form, new MixtureVessel.Portion(phase.volume(), phase.unitComposition()));
        }
        var control = new ReactorControl();
        control.temperature = conditions.kelvin();
        control.fixedVolume = conditions.fixedVolumeLiters();
        control.targetPressure = conditions.pressureKPa();
        control.constantPressure = conditions.constantPressure();
        control.contact = conditions.contact();
        control.catalyst = conditions.catalyst();
        control.approximation = ReactorControl.Approximation.valueOf(conditions.method().name());
        var rules = TechChemistry.DATA.rules();
        if (rules == null) throw new IllegalStateException("Chemistry data is not ready");
        vessel.settleLiquid(MixtureItems::insoluble);
        var result = sintering ? ReactionEngine.sinter(vessel, rules, control, conditions.seconds())
                : ReactionEngine.advance(vessel, rules, control, conditions.seconds());
        return new Step(phaseResult(vessel), result.steps(), result.heat(), result.mass(), result.heatCapacity(),
                control.pressure(vessel), control.gasVolume(vessel));
    }

    /** Mix compatible batches, settle insoluble material, and apply the ambient reaction table. */
    public static List<Phase> mixAmbient(MixtureBatch first, MixtureBatch second) {
        if (first.form().isLiquid() && second.form().isLiquid()) second = second.withForm(first.form());
        return phaseResult(reactAmbient(first.mix(second)));
    }

    /** Apply ambient chemistry to a material batch, without forcing distinct phases into a single stack. */
    public static List<Phase> ambient(MixtureBatch batch) {
        return phaseResult(reactAmbient(batch));
    }

    private static List<Phase> phaseResult(MixtureVessel vessel) {
        return MixtureVessel.CHANNELS.stream().map(vessel::snapshot).filter(java.util.Objects::nonNull)
                .map(phase -> new Phase(phase.volume(), phase.composition())).toList();
    }

    static MixtureVessel reactAmbient(MixtureBatch batch) {
        var vessel = new MixtureVessel();
        vessel.insert(batch, MixtureItems::insoluble);
        var rules = TechChemistry.DATA.rules();
        if (rules != null) ReactionEngine.ambient(vessel, rules);
        return vessel;
    }

    static MixtureBatch tankResult(MixtureBatch batch) {
        if (!batch.form().isLiquid()) return batch;
        var products = ambient(batch);
        if (products.size() != 1 || !products.getFirst().unitComposition().form().isLiquid())
            throw new IllegalArgumentException("mixture.error.separates");
        var output = products.getFirst();
        return output.asBatch().orElseThrow();
    }
}
