package tech.chemistry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

final class ReactionEngine {
    record Result(int steps, double heat, double mass, double heatCapacity) {}
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final MathContext EXTENT = new MathContext(34, RoundingMode.DOWN);
    private static final double LOG_COMPLETE = Math.log(1_000_000);
    private static final double MIN_RATE = 1e-7;
    private static final double INSTANT_RATE = 4;
    private static final double SPEED = .085;
    private static final double NOMINAL_STEP_SECONDS = .5;
    private static final double EQUILIBRIUM_TOLERANCE = 1e-9;
    private static final double MIN_ACTIVITY = 1e-180;
    private static final double AQUEOUS_SPEED = 1.2;
    private static final Set<String> SOLVENTS = Set.of("water");

    static Result measure(MixtureVessel vessel, ReactionRules rules) {
        var amounts = new Inventory(vessel);
        return new Result(0, 0, amounts.weighted(rules::mass), amounts.weighted(rules::cp));
    }

    static Result ambient(MixtureVessel vessel, ReactionRules rules) {
        return simulate(vessel, rules, new ReactorControl(), 0, Mode.AMBIENT);
    }

    static Result advance(MixtureVessel vessel, ReactionRules rules, ReactorControl control, double seconds) {
        return simulate(vessel, rules, control, seconds, Mode.REACTOR);
    }

    static Result sinter(MixtureVessel vessel, ReactionRules rules, ReactorControl control, double seconds) {
        return simulate(vessel, rules, control, seconds, Mode.SINTERER);
    }

    static boolean solidifyLava(MixtureVessel vessel, double kelvin) {
        var liquid = vessel.snapshot(MixtureBatch.Form.LIQUID);
        if (kelvin >= LavaMixture.SOLIDIFICATION_KELVIN || liquid == null
                || liquid.composition().components().keySet().stream().noneMatch(LavaMixture.SOLID_BY_MELT::containsKey))
            return false;
        var work = new Inventory(vessel);
        if (!solidifyLava(work)) return false;
        work.commit(vessel);
        return true;
    }

    private static boolean solidifyLava(Inventory work) {
        boolean changed = false;
        for (var mapping : LavaMixture.SOLID_BY_MELT.entrySet()) {
            var quantity = work.amount(MixtureBatch.Form.LIQUID, mapping.getKey());
            if (quantity.signum() <= 0) continue;
            work.consume(MixtureBatch.Form.LIQUID, mapping.getKey(), quantity);
            work.produce(MixtureBatch.Form.POWDER, mapping.getValue(), quantity);
            changed = true;
        }
        return changed;
    }

    private enum Mode { AMBIENT, REACTOR, SINTERER }

    private static Result simulate(MixtureVessel vessel, ReactionRules rules, ReactorControl control, double seconds, Mode mode) {
        boolean phaseChanged = mode == Mode.REACTOR && seconds > 0 && MolecularPhases.advance(vessel, control, seconds, rules.catalog);
        int ambientSteps = mode != Mode.SINTERER ? applyAmbientTable(vessel, rules) : 0;
        if (mode != Mode.SINTERER) LiquidPartition.apply(vessel, rules, mode == Mode.REACTOR && seconds > 0 ? control : null);
        var work = new Inventory(vessel);
        int steps = mode == Mode.REACTOR && control.temperature < LavaMixture.SOLIDIFICATION_KELVIN
                && solidifyLava(work) ? 1 : 0;
        if (mode != Mode.AMBIENT && seconds <= 0) {
            if (steps > 0) work.commit(vessel);
            return new Result(steps + ambientSteps, 0, work.weighted(rules::mass), work.weighted(rules::cp));
        }
        double heat = 0;
        for (int pass = 0; pass < 8; pass++) {
            int events = 0;
            for (var rule : rules.candidates(work.ids())) {
                var recipe = rule.recipe();
                if (recipe.scope().equals("ambient")) {
                    if (mode != Mode.SINTERER && applyAmbientRule(work, rules, recipe)) events++;
                    continue;
                }
                boolean fast = immediate(rule);
                if (mode == Mode.AMBIENT && (!fast || !recipe.phase().equals("liquid"))) continue;
                if ((mode == Mode.SINTERER) != recipe.scope().equals("sintering")) continue;
                if (!fast && pass > 0) continue;
                if (control.temperature < rule.profile().minimumT()
                        || (rule.profile().minimumP() > 0 && pressure(work, control) < rule.profile().minimumP())) continue;
                if (requiresWater(recipe, rules) && !hasWater(work)) continue;

                double logK = rule.logK(control.temperature);
                if (!fast && Double.isNaN(logK)) continue;
                boolean complete = fast || completeForward(rule, logK);
                double k = fast ? 0 : rate(rule, control);
                if (!fast && k < MIN_RATE) continue;
                // An unavailable reactant must not be replaced by a numerical activity floor.
                var forwardLimit = limiting(work, rules, recipe, recipe.inputs());
                var reverseLimit = rule.profile().reverse() && !fast
                        ? limiting(work, rules, recipe, recipe.outputs()) : BigDecimal.ZERO;
                if (forwardLimit.signum() == 0 && reverseLimit.signum() == 0) continue;

                var activities = complete ? null : activities(work, rules, recipe, control);
                double difference = complete ? -1 : activities.logQ(0) - logK;
                if (!complete && Math.abs(difference) < EQUILIBRIUM_TOLERANCE) continue;
                boolean forward = difference < 0;
                var inputs = forward ? recipe.inputs() : recipe.outputs();
                var outputs = forward ? recipe.outputs() : recipe.inputs();
                var available = forward ? solventLimit(work, rules, rule, forwardLimit) : reverseLimit;
                if (available.signum() <= 0) continue;
                double approach = fast ? 1 : progress(k, control.maxFraction, seconds);
                double fraction = complete ? approach : equilibrium(activities, available, logK, forward) * approach;
                if (fraction <= 0) continue;
                BigDecimal extent = fraction >= 1 ? available : available.multiply(BigDecimal.valueOf(fraction), EXTENT);
                if (extent.signum() == 0) continue;
                apply(work, rules, recipe, inputs, outputs, extent);
                heat -= (forward ? 1 : -1) * rule.deltaH() * (extent.doubleValue() / ReactorControl.MB_PER_MOL) * 1000;
                events++;
            }
            steps += events;
            if (events == 0) break;
        }
        if (steps > 0) {
            work.commit(vessel);
            // Products can be born above their boiling/melting points. Do not spend evaporation time twice.
            if (mode == Mode.REACTOR) MolecularPhases.settle(vessel, control, 0, rules.catalog);
            if (mode != Mode.SINTERER) LiquidPartition.apply(vessel, rules, mode == Mode.REACTOR ? control : null);
        }
        var results = steps > 0 && mode != Mode.SINTERER ? new Inventory(vessel) : work;
        return new Result(steps + ambientSteps + (phaseChanged ? 1 : 0), heat, results.weighted(rules::mass), results.weighted(rules::cp));
    }

    private static int applyAmbientTable(MixtureVessel vessel, ReactionRules rules) {
        if (vessel.snapshot(MixtureBatch.Form.LIQUID) == null) return 0;
        var work = new Inventory(vessel);
        int steps = 0;
        for (var rule : rules.ambientRules)
            if (applyAmbientRule(work, rules, rule.recipe())) steps++;
        if (steps > 0) work.commit(vessel);
        return steps;
    }

    private static boolean applyAmbientRule(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe) {
        var extent = limiting(work, rules, recipe, recipe.inputs());
        if (extent.signum() <= 0) return false;
        apply(work, rules, recipe, recipe.inputs(), recipe.outputs(), extent);
        return true;
    }

    private static void apply(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe,
                              Map<String, Integer> inputs, Map<String, Integer> outputs, BigDecimal extent) {
        inputs.forEach((id, coefficient) -> {
            int net = coefficient - outputs.getOrDefault(id, 0);
            if (net > 0) consume(work, rules, recipe, id, extent.multiply(BigDecimal.valueOf(net)));
        });
        outputs.forEach((id, coefficient) -> {
            int net = coefficient - inputs.getOrDefault(id, 0);
            if (net > 0) work.produce(form(rules, id), id, extent.multiply(BigDecimal.valueOf(net)));
        });
    }

    static boolean completeForward(ReactionRules.Rule rule, double logK) {
        return !rule.profile().reverse() && logK >= LOG_COMPLETE;
    }

    static boolean belowRateThreshold(ReactionRules.Rule rule, ReactorControl control) {
        return !immediate(rule) && rate(rule, control) < MIN_RATE;
    }

    private static double rate(ReactionRules.Rule rule, ReactorControl control) {
        double baseline = rule.recipe().scope().equals("aqueous") || rule.recipe().scope().equals("ambient") ? AQUEOUS_SPEED : SPEED;
        double catalyst = rule.profile().catalysts().getOrDefault(control.catalyst, 1.0);
        double thermal = Math.pow(control.temperature / ReactorControl.ROOM, rule.profile().exponent());
        return baseline * rule.profile().rateMultiplier() * control.rateScale * control.contact * catalyst * thermal;
    }

    private static double progress(double k, double maxFraction, double seconds) {
        if (k >= INSTANT_RATE) return 1;
        double cappedRate = -Math.log1p(-maxFraction) / NOMINAL_STEP_SECONDS;
        return -Math.expm1(-Math.min(k, cappedRate) * seconds);
    }

    private static double pressure(Inventory work, ReactorControl control) {
        double gas = work.volume(MixtureBatch.Form.GAS).doubleValue();
        return control.constantPressure ? control.targetPressure
                : gas / ReactorControl.MB_PER_MOL * ReactorControl.GAS_CONSTANT * control.temperature / control.fixedVolume;
    }

    static BigDecimal solventLimit(Inventory work, ReactionRules rules, ReactionRules.Rule rule, BigDecimal extent) {
        if (rule.profile().waterCapacity() == 0) return extent;
        var recipe = rule.recipe();
        var occupied = recipe.outputs().entrySet().stream()
                .filter(term -> !SOLVENTS.contains(term.getKey()) && form(rules, term.getKey()) == MixtureBatch.Form.LIQUID)
                .map(term -> work.amount(MixtureBatch.Form.LIQUID, term.getKey())
                        .divide(BigDecimal.valueOf(term.getValue()), EXTENT))
                .min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        var capacity = work.amount(MixtureBatch.Form.LIQUID, "water").multiply(BigDecimal.valueOf(rule.profile().waterCapacity()), MC);
        return extent.min(capacity.subtract(occupied)).max(BigDecimal.ZERO);
    }

    static MixtureBatch takeComponent(MixtureVessel vessel, MixtureBatch.Form form, String id, long limit) {
        var work = new Inventory(vessel);
        var available = work.amount(form, id).min(BigDecimal.valueOf(limit));
        if (form == MixtureBatch.Form.POWDER) {
            long whole = available.longValue();
            available = BigDecimal.valueOf(whole - whole % MixtureBatch.POWDER_VOLUME);
        }
        if (available.signum() <= 0) return null;
        work.consume(form, id, available);
        work.commit(vessel);
        return MixtureBatch.pure(form, 1, id).withVolume(available);
    }

    static boolean immediate(ReactionRules.Rule rule) {
        return !rule.profile().reverse() && (rule.recipe().scope().equals("ambient")
                || (rule.recipe().scope().equals("phase_transfer") && rule.recipe().phase().equals("liquid")
                    && rule.profile().waterCapacity() == 0 && rule.profile().exponent() == 0));
    }

    static boolean hasWater(Inventory work) {
        return work.amount(MixtureBatch.Form.LIQUID, "water").signum() > 0;
    }

    static boolean requiresWater(ChemistryCatalog.Reaction recipe, ReactionRules rules) {
        return recipe.scope().equals("aqueous") || (recipe.scope().equals("phase_transfer")
                && Stream.concat(recipe.inputs().keySet().stream(), recipe.outputs().keySet().stream())
                        .anyMatch(id -> rules.catalog.substance(id).charge() != 0));
    }

    static BigDecimal limiting(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe, Map<String, Integer> inputs) {
        var outputs = inputs == recipe.inputs() ? recipe.outputs() : recipe.inputs();
        BigDecimal limit = null;
        for (var term : inputs.entrySet()) {
            var amount = available(work, rules, recipe, term.getKey());
            if (amount.signum() == 0) return BigDecimal.ZERO;
            int net = term.getValue() - outputs.getOrDefault(term.getKey(), 0);
            if (net <= 0) continue;
            var extent = amount.divide(BigDecimal.valueOf(net), EXTENT);
            limit = limit == null ? extent : limit.min(extent);
        }
        return limit == null ? BigDecimal.ZERO : limit;
    }

    private static boolean alsoDissolved(ReactionRules rules, ChemistryCatalog.Reaction recipe, String id) {
        var phase = form(rules, id);
        if (phase == MixtureBatch.Form.LIQUID) return false;
        if (phase == MixtureBatch.Form.POWDER && recipe.scope().equals("phase_transfer")
                && recipe.inputs().containsKey(id)
                && recipe.outputs().keySet().stream().allMatch(output -> form(rules, output) == MixtureBatch.Form.LIQUID))
            return true;
        return !recipe.scope().equals("sintering") && participatesInIonExchange(recipe, rules);
    }

    private static boolean participatesInIonExchange(ChemistryCatalog.Reaction recipe, ReactionRules rules) {
        return Stream.concat(recipe.inputs().keySet().stream(), recipe.outputs().keySet().stream())
                .anyMatch(id -> rules.catalog.substance(id).charge() != 0);
    }

    private static BigDecimal available(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe, String id) {
        var amount = work.amount(form(rules, id), id);
        return alsoDissolved(rules, recipe, id) ? amount.add(work.amount(MixtureBatch.Form.LIQUID, id)) : amount;
    }

    private static void consume(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe, String id, BigDecimal extent) {
        if (alsoDissolved(rules, recipe, id)) {
            var dissolved = extent.min(work.amount(MixtureBatch.Form.LIQUID, id));
            if (dissolved.signum() > 0) work.consume(MixtureBatch.Form.LIQUID, id, dissolved);
            extent = extent.subtract(dissolved);
        }
        if (extent.signum() > 0) work.consume(form(rules, id), id, extent);
    }

    static double driving(double logRatio, ReactorControl.Approximation method) {
        double safe = ReactorControl.clamp(logRatio, -80, 80);
        return switch (method) {
            case LOG -> safe;
            case RECIPROCAL -> -Math.expm1(-safe);
            case SQRT -> Math.expm1(safe / 2);
        };
    }

    private static double equilibrium(Activities activities, BigDecimal available, double logK, boolean forward) {
        double extent = (forward ? 1 : -1) * available.doubleValue();
        if (extent == 0) return 0;
        if (favors(activities.logQ(extent) - logK, forward)) return 1;
        double start = 0, end = 1;
        // Near a tiny Ksp, the root can be far below the resolution of a fixed 42-step search.
        for (int i = 0; i < 160; i++) {
            double middle = (start + end) / 2;
            if (middle == start || middle == end) break;
            var difference = activities.logQ(middle * extent) - logK;
            if (Math.abs(difference) < EQUILIBRIUM_TOLERANCE) return middle;
            if (favors(difference, forward)) start = middle;
            else end = middle;
        }
        return start;
    }

    private static boolean favors(double logRatio, boolean forward) {
        return forward ? logRatio <= 0 : logRatio >= 0;
    }

    static double quotient(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe, ReactorControl control, double offset) {
        return activities(work, rules, recipe, control).logQ(offset);
    }

    private record ActivityTerm(MixtureBatch.Form phase, int change, double amount) {}
    private record DissolvedSolid(int change, double amount) {}

    private record Activities(double liquidVolume, double gasVolume, int liquidChange, int gasChange,
                              boolean constantPressure, double pressureScale, List<ActivityTerm> terms,
                              List<DissolvedSolid> dissolved) {
        double logQ(double extent) {
            double liquid = Math.fma(liquidChange, extent, liquidVolume);
            double gas = Math.fma(gasChange, extent, gasVolume);
            if (extent > 0) for (var solid : dissolved) liquid -= Math.min(solid.amount(), -extent * solid.change());
            double log = 0;
            for (var term : terms) {
                double amount = Math.fma(term.change(), extent, term.amount());
                double activity = term.phase() == MixtureBatch.Form.LIQUID
                        ? amount * (1000 / ReactorControl.MB_PER_MOL) / Math.max(MIN_ACTIVITY, liquid)
                        : pressureScale * amount / (constantPressure ? Math.max(MIN_ACTIVITY, gas) : 1);
                log += term.change() * Math.log(Math.max(MIN_ACTIVITY, activity));
            }
            return log;
        }
    }

    private static Activities activities(Inventory work, ReactionRules rules, ChemistryCatalog.Reaction recipe, ReactorControl control) {
        var terms = new ArrayList<ActivityTerm>();
        var dissolved = new ArrayList<DissolvedSolid>();
        var ids = new java.util.TreeSet<>(recipe.inputs().keySet());
        ids.addAll(recipe.outputs().keySet());
        int liquidChange = 0, gasChange = 0;
        for (var id : ids) {
            int net = recipe.outputs().getOrDefault(id, 0) - recipe.inputs().getOrDefault(id, 0);
            if (net == 0) continue;
            var phase = form(rules, id);
            if (net < 0 && alsoDissolved(rules, recipe, id)) {
                double amount = work.amount(MixtureBatch.Form.LIQUID, id).doubleValue();
                if (amount > 0 && work.amount(phase, id).signum() == 0
                        && !recipe.scope().equals("phase_transfer")) phase = MixtureBatch.Form.LIQUID;
                else if (amount > 0 && phase == MixtureBatch.Form.POWDER)
                    dissolved.add(new DissolvedSolid(net, amount));
            }
            if (phase == MixtureBatch.Form.POWDER) continue;
            if (phase == MixtureBatch.Form.GAS) gasChange += net;
            else liquidChange += net;
            if (!SOLVENTS.contains(id)) terms.add(new ActivityTerm(phase, net, work.amount(phase, id).doubleValue()));
        }
        double scale = control.constantPressure ? control.targetPressure / 101.325
                : ReactorControl.GAS_CONSTANT * control.temperature / (ReactorControl.MB_PER_MOL * control.fixedVolume * 101.325);
        return new Activities(work.volume(MixtureBatch.Form.LIQUID).doubleValue(), work.volume(MixtureBatch.Form.GAS).doubleValue(),
                liquidChange, gasChange, control.constantPressure, scale, terms, dissolved);
    }

    static MixtureBatch.Form form(ReactionRules rules, String id) {
        return switch (rules.catalog.substance(id).phase()) {
            case "solid" -> MixtureBatch.Form.POWDER;
            case "gas" -> MixtureBatch.Form.GAS;
            default -> MixtureBatch.Form.LIQUID;
        };
    }

    static final class Inventory {
        private final EnumMap<MixtureBatch.Form, Map<String, BigDecimal>> phases = new EnumMap<>(MixtureBatch.Form.class);
        private final Set<MixtureBatch.Form> changed = EnumSet.noneOf(MixtureBatch.Form.class);

        Inventory(MixtureVessel vessel) {
            for (var form : MixtureVessel.CHANNELS) {
                Map<String, BigDecimal> data = new TreeMap<>();
                phases.put(form, data);
                var state = vessel.snapshot(form);
                if (state == null) continue;
                var fractions = state.composition().components();
                if (fractions.size() == 1) {
                    data.put(fractions.keySet().iterator().next(), state.volume());
                    continue;
                }
                var sum = fractions.values().stream().map(BigDecimal::valueOf).reduce(BigDecimal.ZERO, BigDecimal::add);
                var largest = fractions.entrySet().stream().max(Map.Entry.<String, Double>comparingByValue()
                        .thenComparing(Map.Entry.comparingByKey())).orElseThrow().getKey();
                BigDecimal remaining = state.volume();
                for (var entry : fractions.entrySet()) {
                    if (entry.getKey().equals(largest)) continue;
                    var amount = state.volume().multiply(BigDecimal.valueOf(entry.getValue())).divide(sum, EXTENT);
                    data.put(entry.getKey(), amount);
                    remaining = remaining.subtract(amount);
                }
                data.put(largest, remaining);
            }
        }

        Map<String, BigDecimal> phase(MixtureBatch.Form form) { return phases.get(form); }

        Set<String> ids() {
            var all = new java.util.HashSet<String>();
            phases.values().forEach(data -> all.addAll(data.keySet()));
            return all;
        }

        BigDecimal amount(MixtureBatch.Form form, String id) { return phase(form).getOrDefault(id, BigDecimal.ZERO); }

        BigDecimal volume(MixtureBatch.Form form) { return phase(form).values().stream().reduce(BigDecimal.ZERO, BigDecimal::add); }

        void consume(MixtureBatch.Form form, String id, BigDecimal quantity) {
            var remaining = amount(form, id).subtract(quantity);
            if (remaining.signum() < 0) throw new IllegalArgumentException("Reaction extent exceeds reactant amount: " + id);
            if (remaining.signum() == 0) phase(form).remove(id);
            else phase(form).put(id, remaining);
            changed.add(form);
        }

        void produce(MixtureBatch.Form form, String id, BigDecimal quantity) {
            phase(form).merge(id, quantity, BigDecimal::add);
            changed.add(form);
        }

        double weighted(java.util.function.ToDoubleFunction<String> property) {
            double result = 0;
            for (var phase : phases.values()) for (var entry : phase.entrySet())
                result += entry.getValue().doubleValue() / ReactorControl.MB_PER_MOL * property.applyAsDouble(entry.getKey());
            return result;
        }

        void commit(MixtureVessel vessel) {
            Map<MixtureBatch.Form, MixtureVessel.Portion> proposed = new EnumMap<>(MixtureBatch.Form.class);
            for (var form : changed) {
                var volume = volume(form);
                if (volume.signum() > 0) {
                    var data = phases.get(form);
                    var contents = new MixtureBatch(form, 1, fractions(data, volume));
                    proposed.put(form, new MixtureVessel.Portion(volume, contents));
                }
            }
            for (var form : changed) {
                var part = proposed.get(form);
                if (part == null) vessel.clear(form);
                else vessel.restore(form, part);
            }
        }

        private static Map<String, Double> fractions(Map<String, BigDecimal> amounts, BigDecimal volume) {
            Map<String, Double> result = new TreeMap<>();
            amounts.forEach((id, amount) -> {
                double ratio = amount.divide(volume, MC).doubleValue();
                if (ratio > 0) result.put(id, ratio);
            });
            return result;
        }

    }
}
