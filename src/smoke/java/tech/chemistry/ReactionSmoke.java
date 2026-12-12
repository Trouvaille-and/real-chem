package tech.chemistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static tech.chemistry.MixtureBatch.Form.*;

final class ReactionSmoke {
    static void run(Path fixtures, String substances, String reactions) throws Exception {
        var elements = ElementCatalog.parse(Files.readString(fixtures.getParent().resolve("elements.tsv")));
        var table = ChemistryCatalog.parse(elements.withFixtureSubstances(substances), reactions);
        var rules = ReactionRules.parse(table, elements, Files.readString(fixtures.resolve("kinetics.tsv")),
                Files.readString(fixtures.resolve("thermo.tsv")));
        var ambient = new MixtureVessel();
        ambient.insert(new MixtureBatch(LIQUID, 1440, Map.of("water", .75, "hydrogen_ion", .0625,
                "hydroxide_ion", .0625, "potassium_ion", .0625, "chloride_ion", .0625)));
        ReactionEngine.ambient(ambient, rules);
        var solution = ambient.get(LIQUID).components();
        check(!solution.containsKey("hydrogen_ion") && !solution.containsKey("hydroxide_ion"));
        check(solution.containsKey("potassium_ion") && solution.containsKey("chloride_ion"));
        var weak = new MixtureVessel();
        weak.insert(new MixtureBatch(LIQUID, 1152, Map.of("water", .875, "formic_acid", .125)));
        ReactionEngine.ambient(weak, rules);
        check(!weak.get(LIQUID).components().containsKey("formate_ion"));
        var room = new ReactorControl();
        for (int i = 0; i < 90; i++) ReactionEngine.advance(weak, rules, room, 1);
        var equilibrium = weak.snapshot(LIQUID).composition().components();
        check(equilibrium.containsKey("formate_ion") && equilibrium.get("formic_acid") > equilibrium.get("formate_ion"));
        check(Math.abs(equilibrium.get("hydrogen_ion") - equilibrium.get("formate_ion")) < 1e-7);
        var acidRule = rules.candidates(java.util.Set.of("formic_acid")).stream()
                .filter(rule -> rule.recipe().id().equals("formic_acid_ionization")).findFirst().orElseThrow();
        double ionQuotient = ReactionEngine.quotient(new ReactionEngine.Inventory(weak), rules, acidRule.recipe(), room, 0);
        check(Math.abs(ionQuotient - acidRule.logK(room.temperature)) < .02);
        var commonIon = new MixtureVessel();
        commonIon.insert(new MixtureBatch(LIQUID, 1440, Map.of("water", .7, "formic_acid", .1,
                "hydrogen_ion", .1, "chloride_ion", .1)));
        for (int i = 0; i < 90; i++) ReactionEngine.advance(commonIon, rules, room, 1);
        check(commonIon.snapshot(LIQUID).composition().components().get("formate_ion") < equilibrium.get("formate_ion"));
        var ammonia = new MixtureVessel();
        ammonia.insert(MixtureBatch.pure(LIQUID, 1296, "water"));
        ammonia.insert(MixtureBatch.pure(GAS, 144, "ammonia"));
        var ammoniaBefore = atoms(ammonia, rules);
        for (int i = 0; i < 90; i++) ReactionEngine.advance(ammonia, rules, room, 1);
        check(ammonia.snapshot(LIQUID).composition().components().containsKey("ammonium_ion"));
        check(ammonia.snapshot(GAS).composition().components().containsKey("ammonia"));
        verifyAtoms(ammoniaBefore, atoms(ammonia, rules));

        checkGasAcid(rules, room, "carbon_dioxide", "bicarbonate_ion", "carbonic_acid");
        checkGasAcid(rules, room, "sulfur_dioxide", "bisulfite_ion", "sulfurous_acid");

        check(ambient.volume(LIQUID).doubleValue() == 1350);
        var plain = new MixtureVessel();
        plain.insert(MixtureBatch.pure(POWDER, 144, "calcium_carbonate"));
        ReactionEngine.ambient(plain, rules);
        check(plain.get(POWDER).components().equals(Map.of("calcium_carbonate", 1.0)) && plain.get(GAS) == null);
        var cold = new ReactorControl();
        var smallK = new MixtureVessel();
        smallK.insert(MixtureBatch.pure(POWDER, 144, "copper_sulfide"));
        smallK.insert(MixtureBatch.pure(LIQUID, 1000, "water"));
        ReactionEngine.advance(smallK, rules, cold, 1);
        check(smallK.snapshot(LIQUID).composition().components().getOrDefault("copper_ion", 0.0) > 1e-17,
                "Small Ksp must still allow a trace of dissolved ions");
        check(smallK.snapshot(POWDER).composition().components().containsKey("copper_sulfide"));
        var sameConditions = new ReactorControl();
        sameConditions.temperature = 900;
        sameConditions.contact = 3;
        // A calibrated reaction near a step cap must also preserve elapsed time.
        sameConditions.rateScale = .3;
        var splitTime = new MixtureVessel();
        splitTime.insert(new MixtureBatch(GAS, 432, Map.of("hydrogen", 2.0 / 3, "oxygen", 1.0 / 3)));
        var wholeTime = splitTime.copy();
        ReactionEngine.advance(splitTime, rules, sameConditions, .5);
        ReactionEngine.advance(splitTime, rules, sameConditions, .5);
        ReactionEngine.advance(wholeTime, rules, sameConditions, 1);
        var twice = splitTime.get(GAS).components().get("steam");
        var once = wholeTime.get(GAS).components().get("steam");
        check(Math.abs(twice - once) < 1e-9, "First-order reaction should advance the same amount across equivalent elapsed time");
        var sodiumWater = new MixtureVessel();
        sodiumWater.insert(MixtureBatch.pure(POWDER, 144, "sodium"));
        sodiumWater.insert(MixtureBatch.pure(LIQUID, 1440, "water"));
        ReactionEngine.ambient(sodiumWater, rules);
        check(sodiumWater.snapshot(POWDER) != null && sodiumWater.snapshot(GAS) == null);
        cold.temperature = 287;
        var sodiumBefore = atoms(sodiumWater, rules);
        ReactionEngine.advance(sodiumWater, rules, cold, 0);
        check(sodiumWater.snapshot(GAS) == null, "Paused reactor must not advance solid–liquid reactions");
        ReactionEngine.advance(sodiumWater, rules, cold, 1);
        verifyAtoms(sodiumBefore, atoms(sodiumWater, rules));
        check(sodiumWater.snapshot(GAS) != null && sodiumWater.get(GAS).components().containsKey("hydrogen"),
                "Sodium must react with water inside an active reactor");
        check(sodiumWater.get(LIQUID).components().containsKey("sodium_ion")
                && sodiumWater.get(LIQUID).components().containsKey("hydroxide_ion"));
        check(sodiumWater.snapshot(POWDER) == null || sodiumWater.volume(POWDER).compareTo(java.math.BigDecimal.valueOf(144)) < 0);
        cold.temperature = ReactorControl.ROOM;

        ReactionEngine.advance(plain, rules, cold, 1);
        check(plain.get(GAS) == null);
        var hot = new ReactorControl();
        hot.temperature = 1200;
        var inReactor = plain.copy();
        ReactionEngine.advance(inReactor, rules, hot, 1);
        check(inReactor.get(GAS) == null
                && inReactor.get(LIQUID).components().equals(Map.of("calcium_carbonate", 1.0)),
                "The reactor should melt carbonate; decomposition belongs to the sinterer");
        var result = ReactionEngine.sinter(plain, rules, hot, 1);
        check(result.steps() > 0 && result.heat() < 0);
        check(plain.get(GAS).components().containsKey("carbon_dioxide"));
        check(plain.get(POWDER).components().containsKey("calcium_oxide"));
        var pressure = new ReactorControl();
        check(pressure.pressure(plain) > 0);
        pressure.constantPressure = true;
        check(pressure.pressure(plain) == pressure.targetPressure && pressure.gasVolume(plain) > 0);
        var dry = new MixtureVessel();
        dry.insert(MixtureBatch.pure(POWDER, 144, "sodium_hydroxide"));
        ReactionEngine.advance(dry, rules, cold, 1);
        check(dry.get(LIQUID) == null);
        dry.insert(MixtureBatch.pure(LIQUID, 1440, "water"));
        ReactionEngine.advance(dry, rules, cold, 1);
        check(dry.get(LIQUID).components().containsKey("sodium_ion"));

        var inherited = new MixtureVessel();
        inherited.insert(MixtureBatch.pure(POWDER, 144, "radium_carbonate"));
        var inheritedResult = ReactionEngine.sinter(inherited, rules, hot, 1);
        check(inheritedResult.steps() > 0);
        check(inherited.get(POWDER).components().containsKey("radium_oxide"));
        check(!inherited.get(POWDER).components().containsKey("barium_oxide"));

        var sampleVessel = new MixtureVessel();
        sampleVessel.insert(new MixtureBatch(POWDER, 288, Map.of("copper", .5, "zinc", .5)));
        var isolated = ReactionEngine.takeComponent(sampleVessel, POWDER, "copper", 144);
        check(isolated.volume() == 144 && isolated.components().equals(Map.of("copper", 1.0)));
        check(sampleVessel.get(POWDER).components().equals(Map.of("zinc", 1.0)));

        var vapor = new MixtureVessel();
        vapor.insert(MixtureBatch.pure(LIQUID, 1440, "water"));
        ReactionEngine.advance(vapor, rules, hot, 1);
        check(vapor.snapshot(GAS).composition().components().containsKey("steam"));
        var precipitate = new MixtureVessel();
        precipitate.insert(new MixtureBatch(LIQUID, 1440, Map.of("water", .8, "silver_ion", .1, "chloride_ion", .1)));
        ReactionEngine.advance(precipitate, rules, cold, 1);
        check(precipitate.snapshot(POWDER).composition().components().containsKey("silver_chloride"));
        for (String spectator : java.util.List.of("sodium_ion", "potassium_ion")) {
            var sharedIons = new MixtureVessel();
            sharedIons.insert(new MixtureBatch(LIQUID, 1440, Map.of("water", .5, spectator, .125,
                    "chloride_ion", .125, "silver_ion", .125, "nitrate_ion", .125)));
            for (int i = 0; i < 25; i++) ReactionEngine.advance(sharedIons, rules, room, 1);
            var solid = sharedIons.snapshot(POWDER).composition().components();
            check(solid.containsKey("silver_chloride"));
            var dissolved = sharedIons.snapshot(LIQUID).composition().components();
            check(dissolved.containsKey("nitrate_ion") && dissolved.containsKey(spectator));
        }
        var dissolvedSalt = new MixtureVessel();
        dissolvedSalt.insert(new MixtureBatch(LIQUID, 100, Map.of("water", .875, "sodium_ion", .0625, "chloride_ion", .0625)));
        var dissolvedBefore = atoms(dissolvedSalt, rules);
        for (int i = 0; i < 25; i++) ReactionEngine.advance(dissolvedSalt, rules, room, 1);
        check(dissolvedSalt.get(LIQUID).components().keySet().containsAll(java.util.Set.of("water", "sodium_ion", "chloride_ion")));
        check(!dissolvedSalt.get(LIQUID).components().containsKey("sodium_chloride"));
        verifyAtoms(dissolvedBefore, atoms(dissolvedSalt, rules));

        var iron = new MixtureVessel();
        iron.insert(MixtureBatch.pure(POWDER, 432, "iron_iii_oxide"));
        iron.insert(MixtureBatch.pure(GAS, 1296, "carbon_monoxide"));
        var ironBefore = atoms(iron, rules);
        var furnace = new ReactorControl();
        furnace.temperature = 950;
        for (int i = 0; i < 32; i++) ReactionEngine.sinter(iron, rules, furnace, 1);
        check(iron.get(POWDER).components().getOrDefault("iron_ii_iii_oxide", 0.0) > .9,
                "The lower-temperature iron reduction stage must produce magnetite");
        check(!iron.get(POWDER).components().containsKey("iron"));
        furnace.temperature = 1150;
        for (int i = 0; i < 32; i++) ReactionEngine.sinter(iron, rules, furnace, 1);
        check(iron.get(POWDER).components().getOrDefault("iron", 0.0) > .9,
                "The second iron reduction stage must produce iron");
        verifyAtoms(ironBefore, atoms(iron, rules));

        var tungsten = new MixtureVessel();
        tungsten.insert(new MixtureBatch(LIQUID, 1440, Map.of("water", .5625, "hydrogen_ion", .125,
                "chloride_ion", .125, "sodium_ion", .125, "tungstate_ion", .0625)));
        var tungstenBefore = atoms(tungsten, rules);
        ReactionEngine.ambient(tungsten, rules);
        for (int i = 0; i < 38; i++) ReactionEngine.advance(tungsten, rules, room, 1);
        check(tungsten.get(POWDER).components().containsKey("tungstic_acid"),
                "Dissolved tungstate and acid must give a solid precipitate");
        tungsten.insert(MixtureBatch.pure(GAS, 720, "hydrogen"));
        var tungstenWithGas = atoms(tungsten, rules);
        check(Math.abs(tungstenWithGas.get("W") - tungstenBefore.get("W")) < 1e-9);
        furnace.temperature = 1300;
        for (int i = 0; i < 42; i++) ReactionEngine.sinter(tungsten, rules, furnace, 1);
        check(tungsten.get(POWDER).components().getOrDefault("tungsten", 0.0) > .9,
                "The staged tungsten process must produce elemental tungsten");
        verifyAtoms(tungstenWithGas, atoms(tungsten, rules));

        var noble = new MixtureVessel();
        noble.insert(MixtureBatch.pure(LIQUID, 1440, "water"));
        noble.insert(MixtureBatch.pure(GAS, 144, "oganesson"));
        var nobleBefore = atoms(noble, rules);
        for (int i = 0; i < 40; i++) ReactionEngine.advance(noble, rules, room, 1);
        check(new ReactionEngine.Inventory(noble).ids().contains("oganesson"),
                "Phase changes must retain the canonical same-species ID");
        check(rules.catalog.substance("oganesson_solution") == null, "Gas partition uses the canonical species in both phases");
        verifyAtoms(nobleBefore, atoms(noble, rules));

        // All three approximations must retain the same side of the equilibrium.
        for (var approximation : ReactorControl.Approximation.values()) {
            check(ReactionEngine.driving(-2, approximation) < 0);
            check(ReactionEngine.driving(2, approximation) > 0);
            check(ReactionEngine.driving(0, approximation) == 0);
        }
        System.out.println("Ambient ions, trace equilibrium, first-order rate, solid–liquid reactions, industrial recipes and period-seven phase transfer checked");
    }

    private static void checkGasAcid(ReactionRules rules, ReactorControl control, String gas, String anion, String obsolete) {
        check(rules.catalog.substance(obsolete) == null, "The reaction must use canonical gas and aqueous ions");
        var absorption = new MixtureVessel();
        absorption.insert(MixtureBatch.pure(GAS, 144, gas));
        absorption.insert(MixtureBatch.pure(LIQUID, 1440, "water"));
        var beforeAbsorption = atoms(absorption, rules);
        for (int i = 0; i < 90; i++) ReactionEngine.advance(absorption, rules, control, 1);
        check(absorption.get(LIQUID).components().keySet().containsAll(java.util.Set.of("hydrogen_ion", anion)),
                "Gas absorption must produce the acid's first ions");
        check(absorption.get(GAS).components().containsKey(gas), "A weak acid equilibrium must leave some gas");
        var rule = rules.candidates(java.util.Set.of(gas)).stream()
                .filter(candidate -> candidate.recipe().id().equals(gas + "_ionization")).findFirst().orElseThrow();
        double quotient = ReactionEngine.quotient(new ReactionEngine.Inventory(absorption), rules, rule.recipe(), control, 0);
        check(Math.abs(quotient - rule.logK(control.temperature)) < .02, "Gas absorption must settle at equilibrium");
        verifyAtoms(beforeAbsorption, atoms(absorption, rules));

        var outgassing = new MixtureVessel();
        outgassing.insert(new MixtureBatch(LIQUID, 1440, Map.of("water", .875, "hydrogen_ion", .0625, anion, .0625)));
        var beforeOutgassing = atoms(outgassing, rules);
        for (int i = 0; i < 90; i++) ReactionEngine.advance(outgassing, rules, control, 1);
        check(outgassing.get(GAS).components().containsKey(gas), "Acidifying the hydrogen anion must release gas");
        verifyAtoms(beforeOutgassing, atoms(outgassing, rules));
    }

    private static Map<String, Double> atoms(MixtureVessel vessel, ReactionRules rules) {
        Map<String, Double> total = new java.util.TreeMap<>();
        var inventory = new ReactionEngine.Inventory(vessel);
        for (var phase : MixtureVessel.CHANNELS) inventory.phase(phase).forEach((id, amount) ->
                rules.catalog.substance(id).atoms().forEach((symbol, count) -> total.merge(symbol,
                        amount.doubleValue() * count / ReactorControl.MB_PER_MOL, Double::sum)));
        return total;
    }

    private static void verifyAtoms(Map<String, Double> before, Map<String, Double> after) {
        check(before.keySet().equals(after.keySet()), "Reaction added or lost an element");
        before.forEach((symbol, quantity) -> check(Math.abs(after.get(symbol) - quantity) < 1e-9, "Reaction lost atoms: " + symbol));
    }

    private static void check(boolean condition) {
        check(condition, "Chemical reaction expectation failed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
