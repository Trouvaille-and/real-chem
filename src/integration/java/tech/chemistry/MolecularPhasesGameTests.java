package tech.chemistry;

import java.math.BigDecimal;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MolecularPhasesGameTests {
    @GameTest(template = "test_empty")
    public static void solidTiersAndCryogenicPressure(GameTestHelper helper) {
        var catalog = TechChemistry.DATA.rules().catalog;
        for (var entry : Map.of("copper", 1173.15, "iron", 1773.15, "glass", 1773.15,
                "aluminum_oxide", 2273.15, "molybdenum", 2273.15, "gallium", 302.91).entrySet()) {
            check(helper, MolecularPhases.phase(catalog, entry.getKey(), entry.getValue() - .01, 1e9) == MolecularPhases.Phase.SOLID
                    && MolecularPhases.phase(catalog, entry.getKey(), entry.getValue() + .01, 1e9) == MolecularPhases.Phase.LIQUID,
                    "Unexpected fixed melting point for " + entry.getKey());
        }
        check(helper, MolecularPhases.phase(catalog, "nitrogen", 78, 100_000) == MolecularPhases.Phase.GAS
                && MolecularPhases.phase(catalog, "nitrogen", 70, 101.325) == MolecularPhases.Phase.LIQUID
                && MolecularPhases.phase(catalog, "nitrogen", 60, 101.325) == MolecularPhases.Phase.SOLID,
                "Nitrogen should switch phases at fixed temperatures");
        check(helper, MolecularPhases.phase(catalog, "helium", 3, 101.325) == MolecularPhases.Phase.GAS
                && MolecularPhases.phase(catalog, "helium", 3, 300) == MolecularPhases.Phase.LIQUID
                && MolecularPhases.phase(catalog, "helium", 1.1, 2_600) == MolecularPhases.Phase.SOLID,
                "Helium pressure gates were ignored");
        check(helper, MolecularPhases.phase(catalog, "fluorine", 255, 101.325)
                == MolecularPhases.phase(catalog, "chlorine", 255, 101.325),
                "Ordinary gases should inherit the chlorine diagram");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void defaultProfileFreezesFluidsButNotIons(GameTestHelper helper) {
        var rules = TechChemistry.DATA.rules();
        var vessel = new MixtureVessel();
        vessel.insert(new MixtureBatch(MixtureBatch.Form.LIQUID, 1000,
                Map.of("formic_acid", .9, "chloride_ion", .05, "sodium_ion", .05)));
        MolecularPhases.advance(vessel, pressureAt(250), .5, rules.catalog);
        check(helper, vessel.get(MixtureBatch.Form.POWDER).components().keySet().equals(java.util.Set.of("formic_acid")),
                "Default profile did not freeze neutral liquid or tried to freeze ions");
        check(helper, MolecularPhases.phase("methanol", 350, 101.325) == MolecularPhases.Phase.GAS
                && MolecularPhases.phase("formic_acid", 350, 101.325) == MolecularPhases.Phase.LIQUID,
                "Industrial and default profiles did not use distinct boiling points");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void waterDiagramHonorsSpecifiedAnchors(GameTestHelper helper) {
        check(helper, Math.abs(MolecularPhases.vaporPressure("water", 373.15) - 101.325) < 1e-8,
                "The 1 atm boiling anchor shifted");
        check(helper, Math.abs(MolecularPhases.vaporPressure("water", 500) - 100_000) < 1e-8,
                "The 100 MPa boiling anchor shifted");
        check(helper, MolecularPhases.phase("water", 272, 101.325) == MolecularPhases.Phase.SOLID,
                "Water did not freeze below 273.15 K");
        check(helper, MolecularPhases.phase("water", 200, .001) == MolecularPhases.Phase.GAS,
                "Sublimation below the melting point must follow the same sloped boundary");
        check(helper, MolecularPhases.phase("water", 300, 101.325) == MolecularPhases.Phase.LIQUID,
                "Water was not liquid at room temperature and atmospheric pressure");
        check(helper, MolecularPhases.phase("steam", 500, 100_000) == MolecularPhases.Phase.SUPERCRITICAL,
                "Water was not supercritical at the corner of the supplied rectangle");
        check(helper, MolecularPhases.phase("water", 600, 99_999) == MolecularPhases.Phase.GAS,
                "Supercritical water appeared below the pressure threshold");
        check(helper, MolecularPhases.phase("water", 600, 1_000_000_000) == MolecularPhases.Phase.SOLID,
                "The 1 TPa solid region did not take priority");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void boilingIsFastAndEvaporationIsGradual(GameTestHelper helper) {
        var cool = new MixtureVessel();
        cool.insert(MixtureBatch.pure(MixtureBatch.Form.GAS, 144, "nitrogen"));
        cool.insert(MixtureBatch.pure(MixtureBatch.Form.LIQUID, 1440, "water"));
        var hot = cool.copy();

        MolecularPhases.advance(cool, pressureAt(340), .5, TechChemistry.DATA.rules().catalog);
        MolecularPhases.advance(hot, pressureAt(400), .5, TechChemistry.DATA.rules().catalog);
        check(helper, cool.volume(MixtureBatch.Form.LIQUID).compareTo(BigDecimal.valueOf(1440)) < 0
                && cool.volume(MixtureBatch.Form.LIQUID).compareTo(BigDecimal.valueOf(1430)) > 0,
                "Water below boiling did not evaporate gradually");
        check(helper, hot.snapshot(MixtureBatch.Form.LIQUID) == null,
                "Water above boiling failed to vaporize in the current step");
        check(helper, Math.abs(amount(hot, MixtureBatch.Form.GAS, "steam").doubleValue() - 1440) < 1e-9,
                "Boiling failed to produce steam");
        check(helper, total(cool).compareTo(total(hot)) == 0, "Vaporization changed vessel quantity");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void hydrogenCanFreezeAndMeltWithoutMovingOtherSpecies(GameTestHelper helper) {
        var vessel = new MixtureVessel();
        vessel.insert(new MixtureBatch(MixtureBatch.Form.GAS, 288, Map.of("hydrogen", .5, "helium", .5)));
        MolecularPhases.advance(vessel, pressureAt(10), .5, TechChemistry.DATA.rules().catalog);
        check(helper, vessel.snapshot(MixtureBatch.Form.POWDER).composition().components().equals(Map.of("hydrogen", 1.0)),
                "Cryogenic hydrogen did not occupy the generic solid channel");
        check(helper, amount(vessel, MixtureBatch.Form.GAS, "helium").compareTo(BigDecimal.valueOf(144)) == 0,
                "Hydrogen phase change altered helium");
        MolecularPhases.advance(vessel, pressureAt(18), .5, TechChemistry.DATA.rules().catalog);
        check(helper, vessel.snapshot(MixtureBatch.Form.POWDER) == null && vessel.snapshot(MixtureBatch.Form.LIQUID) != null,
                "Solid hydrogen failed to melt at 18 K and 1 atm");
        check(helper, total(vessel).compareTo(BigDecimal.valueOf(288)) == 0, "Hydrogen phase changes lost quantity");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void fixedVolumeSteamReachesSaturationWithoutEmptyingWater(GameTestHelper helper) {
        var vessel = new MixtureVessel();
        vessel.insert(MixtureBatch.pure(MixtureBatch.Form.LIQUID, 1440, "water"));
        var control = new ReactorControl();
        MolecularPhases.advance(vessel, control, .5, TechChemistry.DATA.rules().catalog);
        check(helper, vessel.volume(MixtureBatch.Form.LIQUID).signum() > 0, "Fixed-volume boiling emptied the liquid");
        check(helper, Math.abs(control.pressure(vessel) - MolecularPhases.vaporPressure("water", control.temperature)) < 1e-8,
                "Boiling did not stop at the equilibrium pressure");
        check(helper, !MolecularPhases.advance(vessel, control, .5, TechChemistry.DATA.rules().catalog), "Equilibrated phases continued oscillating");
        check(helper, total(vessel).compareTo(BigDecimal.valueOf(1440)) == 0, "Boiling lost vessel quantity");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void legacyWaterVaporAndSteamCondenseIntoWater(GameTestHelper helper) {
        var vessel = new MixtureVessel();
        vessel.insert(new MixtureBatch(MixtureBatch.Form.GAS, 144, Map.of("steam", .75, "water", .25)));
        MolecularPhases.advance(vessel, pressureAt(298.15), .5, TechChemistry.DATA.rules().catalog);
        check(helper, vessel.snapshot(MixtureBatch.Form.GAS) == null,
                "Water vapor aliases did not condense together");
        check(helper, amount(vessel, MixtureBatch.Form.LIQUID, "water").compareTo(BigDecimal.valueOf(144)) == 0,
                "Condensation failed to restore the full water amount");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void rigidVesselCompressionDoesNotOscillateAtTheSolidBoundary(GameTestHelper helper) {
        var vessel = new MixtureVessel();
        var control = new ReactorControl();
        control.temperature = 600;
        vessel.insert(MixtureBatch.pure(MixtureBatch.Form.GAS, 1_000_000_000, "steam"));
        var quantity = total(vessel);
        check(helper, control.pressure(vessel) > 1_000_000_000, "Test gas did not reach the solid boundary");

        MolecularPhases.advance(vessel, control, .5, TechChemistry.DATA.rules().catalog);
        check(helper, vessel.volume(MixtureBatch.Form.POWDER).signum() > 0, "Compression left no solid water");
        check(helper, Math.abs(control.pressure(vessel) - 1_000_000_000) < 1e-3, "Pressure did not stabilize at 1 TPa");
        check(helper, !MolecularPhases.advance(vessel, control, .5, TechChemistry.DATA.rules().catalog), "Equilibrated compressed water oscillated");
        check(helper, total(vessel).compareTo(quantity) == 0, "Compression changed vessel quantity");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sharedVaporBudgetAndRegistry(GameTestHelper helper) {
        var registry = ChemistryApi.registry().orElseThrow();
        check(helper, registry.phaseAt("iron", 1800, 101.325) == ChemistryApi.State.LIQUID
                && registry.recipe("water_vaporization").isEmpty()
                && registry.material("water").isPresent(), "Registry mismatch");
        var batch = MixtureBatch.pure(MixtureBatch.Form.LIQUID, 100, "water");
        var result = ChemistryApi.advanceReactor(java.util.List.of(ChemistryApi.Phase.of(batch),
                ChemistryApi.Phase.of(MixtureBatch.pure(MixtureBatch.Form.OIL, 44, "water"))),
                new ChemistryApi.Conditions(600, 10, 101.325, true, 1, "", ChemistryApi.EquilibriumMethod.LOG, .5));
        check(helper, result.phases().size() == 1 && result.phases().getFirst().asBatch().orElseThrow().volume() == 144
                && result.phases().getFirst().unitComposition().components().containsKey("steam"), "Split water did not boil together");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void addonRegistration(GameTestHelper helper) {
        var data = ChemistryApi.registry().orElseThrow();
        check(helper, data.recipesFor("audit_ice").contains("audit_convert")
                && data.recipe("audit_convert").orElseThrow().outputs().containsKey("water")
                && data.phaseAt("audit_ice", 299, 101.325) == ChemistryApi.State.LIQUID,
                "Addon data was not merged into the registry");
        var batch = MixtureBatch.pure(MixtureBatch.Form.POWDER, 144, "audit_ice");
        var result = ChemistryApi.advanceReactor(java.util.List.of(ChemistryApi.Phase.of(batch)),
                new ChemistryApi.Conditions(290, 10, 101.325, true, 1, "", ChemistryApi.EquilibriumMethod.LOG, .5));
        check(helper, result.phases().stream().anyMatch(p -> p.unitComposition().components().containsKey("water")),
                "Addon recipe did not run");
        check(helper, result.phases().stream().anyMatch(p -> p.asBatch().isEmpty())
                && result.phases().stream().map(ChemistryApi.Phase::volume).reduce(BigDecimal.ZERO, BigDecimal::add)
                        .compareTo(BigDecimal.valueOf(144)) == 0, "Fractional solid should stay in the vessel");
        helper.succeed();
    }

    private static ReactorControl pressureAt(double kelvin) {
        var control = new ReactorControl();
        control.constantPressure = true;
        control.temperature = kelvin;
        return control;
    }

    private static BigDecimal amount(MixtureVessel vessel, MixtureBatch.Form form, String id) {
        return new ReactionEngine.Inventory(vessel).amount(form, id);
    }

    private static BigDecimal total(MixtureVessel vessel) {
        return MixtureVessel.CHANNELS.stream().map(vessel::volume).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) helper.fail(message);
    }
}
