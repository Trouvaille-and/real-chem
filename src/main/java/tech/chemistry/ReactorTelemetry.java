package tech.chemistry;

import java.util.Comparator;
import java.util.Map;

final class ReactorTelemetry {
    static ReactorPayloads.Status status(int menu, MixtureVessel vessel, ReactionRules rules, ReactorControl control, boolean sintering) {
        var amounts = new ReactionEngine.Inventory(vessel);
        java.util.List<ReactorPayloads.InventoryRow> inventory = new java.util.ArrayList<>();
        for (var phase : MixtureVessel.CHANNELS) {
            var data = amounts.phase(phase);
            for (var id : data.keySet()) {
                var substance = rules.catalog.substance(id);
                double moles = data.get(id).doubleValue() / ReactorControl.MB_PER_MOL;
                inventory.add(new ReactorPayloads.InventoryRow(id, substance == null ? id : substance.formula(), phase,
                        moles, moles * rules.mass(id), TechChemistry.DATA.color(id)));
            }
        }
        var known = amounts.ids();
        double pressure = control.pressure(vessel);
        var recipes = rules.candidates(known).stream().filter(rule -> rule.recipe().scope().equals("sintering") == sintering)
                .filter(rule -> relevant(rule, known))
                .map(rule -> {
                    var recipe = rule.recipe();
                    double delta = ReactionEngine.quotient(amounts, rules, recipe, control, 0) - rule.logK(control.temperature);
                    double g = ReactorControl.GAS_CONSTANT * control.temperature * ReactionEngine.driving(delta, control.approximation) / 1000;
                    var state = state(rule, rules, amounts, control, pressure, delta);
                    return new ReactorPayloads.ReactionRow(equationSide(rules, recipe.inputs())
                            + (rule.profile().reverse() ? " ⇌ " : " → ") + equationSide(rules, recipe.outputs()), g,
                            rule.thermoKnown() ? rule.deltaH() : Double.NaN, state, rule.profile().minimumT(), rule.profile().minimumP());
                }).sorted(Comparator.comparingInt(row -> row.state().ordinal())).limit(256).toList();
        return new ReactorPayloads.Status(menu, inventory.stream().limit(1024).toList(), recipes, control.rateScale,
                control.maxFraction, vessel.volume(MixtureBatch.Form.POWDER).toString(), pressure, control.gasVolume(vessel), control.temperature);
    }

    private static boolean relevant(ReactionRules.Rule rule, java.util.Set<String> known) {
        var recipe = rule.recipe();
        if (recipe.inputs().keySet().stream().allMatch(known::contains)) return true;
        if (rule.profile().reverse() && recipe.outputs().keySet().stream().allMatch(known::contains)) return true;
        return recipe.inputs().keySet().stream().anyMatch(id -> known.contains(id)
                && !id.equals("water") && !id.equals("hydrogen_ion") && !id.equals("hydroxide_ion") && !id.equals("oxygen"));
    }

    private static ReactorPayloads.ReactionState state(ReactionRules.Rule rule, ReactionRules rules,
                                                        ReactionEngine.Inventory amounts, ReactorControl control,
                                                        double pressure, double delta) {
        var recipe = rule.recipe();
        if (ReactionEngine.requiresWater(recipe, rules) && !ReactionEngine.hasWater(amounts))
            return ReactorPayloads.ReactionState.NO_WATER;
        var forwardLimit = ReactionEngine.limiting(amounts, rules, recipe, recipe.inputs());
        boolean forwardAvailable = forwardLimit.signum() > 0;
        boolean reverseAvailable = rule.profile().reverse()
                && ReactionEngine.limiting(amounts, rules, recipe, recipe.outputs()).signum() > 0;
        if (!forwardAvailable && !reverseAvailable) return ReactorPayloads.ReactionState.MISSING_INPUT;
        if (control.temperature < rule.profile().minimumT()) return ReactorPayloads.ReactionState.TOO_COLD;
        if (pressure < rule.profile().minimumP()) return ReactorPayloads.ReactionState.LOW_PRESSURE;
        if (ReactionEngine.belowRateThreshold(rule, control)) return ReactorPayloads.ReactionState.EQUILIBRIUM;
        boolean complete = ReactionEngine.immediate(rule) || ReactionEngine.completeForward(rule, rule.logK(control.temperature));
        if (!complete && (Double.isNaN(delta) || Math.abs(delta) < 1e-9))
            return ReactorPayloads.ReactionState.EQUILIBRIUM;
        boolean forward = complete || delta < 0;
        if (forward ? ReactionEngine.solventLimit(amounts, rules, rule, forwardLimit).signum() == 0 : !reverseAvailable)
            return ReactorPayloads.ReactionState.EQUILIBRIUM;
        return ReactorPayloads.ReactionState.READY;
    }

    private static String equationSide(ReactionRules rules, Map<String, Integer> terms) {
        return terms.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry ->
                (entry.getValue() == 1 ? "" : entry.getValue() + " ")
                        + rules.catalog.substance(entry.getKey()).formula()).collect(java.util.stream.Collectors.joining(" + "));
    }
}
