package tech.chemistry;

import java.math.BigDecimal;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static tech.chemistry.MixtureBatch.Form.*;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LiquidPartitionGameTests {
    @GameTest(template = "test_empty")
    public static void reactorSeparatesSolventsAndPumpsBothLayers(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        machine.store(MixtureBatch.pure(LIQUID, 1000, "water"), true);
        machine.store(MixtureBatch.pure(OIL, 1000, "carbon_tetrachloride"), true);
        var water = machine.vessel.get(LIQUID);
        var oil = machine.vessel.get(OIL);
        helper.assertTrue(water != null && oil != null && water.volume() == 1000 && oil.volume() == 1000,
                "Equal solvents should produce equal layers");
        close(helper, water.components().get("carbon_tetrachloride"), .1);
        close(helper, oil.components().get("water"), .1);

        machine.store(new MixtureBatch(POWDER, 144, Map.of("sodium_ion", .5, "chloride_ion", .5)), true);
        water = machine.vessel.get(LIQUID);
        oil = machine.vessel.get(OIL);
        helper.assertTrue(water.components().containsKey("sodium_ion") && water.components().containsKey("chloride_ion")
                && !oil.components().containsKey("sodium_ion") && !oil.components().containsKey("chloride_ion"),
                "Ions entered the oil layer or failed to dissolve");
        var port = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(pos), null);
        helper.assertTrue(port != null && port.getTanks() == 2, "Both liquid layers must be accessible");
        var pumped = MixtureFluids.decode(port.drain(port.getFluidInTank(1).copyWithAmount(125), FluidAction.EXECUTE));
        helper.assertTrue(pumped != null && pumped.form() == OIL && pumped.volume() == 125
                && machine.vessel.volume(LIQUID).compareTo(BigDecimal.valueOf(1144)) == 0,
                "Selective pumping changed the water layer");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void preferredSoluteFillsOilBeforeWater(GameTestHelper helper) {
        var vessel = new MixtureVessel();
        vessel.insert(MixtureBatch.pure(LIQUID, 1000, "water"));
        vessel.insert(MixtureBatch.pure(OIL, 1000, "carbon_tetrachloride"));
        vessel.insert(MixtureBatch.pure(POWDER, 50, "iodine"));
        var rules = TechChemistry.DATA.rules();
        LiquidPartition.apply(vessel, rules);
        var work = new ReactionEngine.Inventory(vessel);
        close(helper, work.amount(OIL, "iodine").doubleValue(), 50);
        close(helper, work.amount(LIQUID, "iodine").doubleValue(), 0);
        vessel.insert(MixtureBatch.pure(POWDER, 100, "iodine"));
        LiquidPartition.apply(vessel, rules);
        work = new ReactionEngine.Inventory(vessel);
        close(helper, work.amount(OIL, "iodine").doubleValue(), 100);
        close(helper, work.amount(LIQUID, "iodine").doubleValue(), 9);
        close(helper, work.amount(POWDER, "iodine").doubleValue(), 41);
        helper.succeed();
    }

    private static void close(GameTestHelper helper, double amount, double expected) {
        helper.assertTrue(Math.abs(amount - expected) < 1e-8, "Expected " + expected + " but measured " + amount);
    }
}
