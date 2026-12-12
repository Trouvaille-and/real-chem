package tech.chemistry;

import java.math.BigDecimal;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MixtureContainerGameTests {
    @GameTest(template = "test_empty")
    public static void creativeTankExportsOnlyWholeMillibuckets(GameTestHelper helper) {
        var initial = new MixtureBatch(MixtureBatch.Form.LIQUID, new BigDecimal("1000.125"),
                Map.of("water", .875, "methanol", .125));
        var stack = MixtureItems.cell(initial);
        var handler = stack.getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(handler != null, "Creative tank has no standard fluid item capability");
        var simulated = handler.drain(1000, FluidAction.SIMULATE);
        helper.assertTrue(simulated.getAmount() == 1000 && MixtureItems.batch(stack).equals(initial),
                "Simulating a drain changed the creative tank");
        var drained = handler.drain(1000, FluidAction.EXECUTE);
        helper.assertTrue(drained.getAmount() == 1000, "Creative tank did not supply a whole-mB transfer");
        var residue = MixtureItems.batch(handler.getContainer());
        helper.assertTrue(residue != null && residue.exactVolume().compareTo(new BigDecimal("0.125")) == 0
                        && residue.components().equals(initial.components()),
                "Creative tank lost its sub-millibucket residue");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void vanillaBucketPreservesMixtureThroughCapabilities(GameTestHelper helper) {
        var liquid = new MixtureBatch(MixtureBatch.Form.LIQUID, new BigDecimal("1000.125"),
                Map.of("water", .875, "methanol", .125));
        var fluid = MixtureFluids.encode(liquid, 1000);
        var empty = new ItemStack(Items.BUCKET).getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(empty.fill(fluid.copyWithAmount(999), FluidAction.EXECUTE) == 0,
                "A vanilla bucket accepted a partial mixture fill");
        helper.assertTrue(empty.fill(fluid, FluidAction.SIMULATE) == 1000 && empty.getContainer().is(Items.BUCKET),
                "Simulating bucket fill changed the container");
        helper.assertTrue(empty.fill(fluid, FluidAction.EXECUTE) == 1000 && empty.getContainer().is(MixtureContainers.bucket()),
                "Filling a vanilla bucket did not produce a standard mixture bucket");
        var full = empty.getContainer().getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(full.drain(999, FluidAction.EXECUTE).isEmpty() && full.getContainer().is(MixtureContainers.bucket()),
                "A partial bucket drain changed its contents");
        var transferred = full.drain(1000, FluidAction.EXECUTE);
        helper.assertTrue(transferred.getAmount() == 1000 && liquid.equals(MixtureFluids.decode(transferred))
                        && full.getContainer().is(Items.BUCKET), "Bucket drain lost mixture, amount, or vanilla empty bucket");
        var water = new ItemStack(Items.BUCKET).getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(water.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE) == 1000
                        && water.getContainer().is(Items.WATER_BUCKET), "Vanilla water buckets changed");
        var lava = new ItemStack(Items.BUCKET).getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(lava.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.EXECUTE) == 1000
                        && lava.getContainer().is(Items.LAVA_BUCKET), "Vanilla lava buckets changed");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void manualTransferUpdatesPlayerAndTankExactlyOnce(GameTestHelper helper) {
        var liquid = new MixtureBatch(MixtureBatch.Form.LIQUID, new BigDecimal("2000.25"),
                Map.of("water", .875, "methanol", .125));
        var tank = new FluidTank(4000);
        tank.fill(MixtureFluids.encode(liquid, 2000), FluidAction.EXECUTE);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET, 2));
        helper.assertTrue(MixtureContainers.transfer(player, InteractionHand.MAIN_HAND, tank), "Manual bucket fill failed");
        helper.assertTrue(player.getMainHandItem().is(Items.BUCKET) && player.getMainHandItem().getCount() == 1
                        && tank.getFluidAmount() == 1000, "Manual fill consumed or drained more than one bucket");
        int filledSlot = player.getInventory().findSlotMatchingItem(MixtureContainers.filledBucket(tank.getFluid()));
        helper.assertTrue(filledSlot >= 0, "A filled bucket was missing from the player's inventory");
        var filled = player.getInventory().removeItem(filledSlot, 1);
        var returnedFluid = filled.getCapability(Capabilities.FluidHandler.ITEM).drain(1000, FluidAction.SIMULATE);
        helper.assertTrue(FluidStack.isSameFluidSameComponents(returnedFluid, tank.getFluid()),
                "A partial bucket transfer changed the fluid identity despite preserving its exact ratio");
        player.setItemInHand(InteractionHand.OFF_HAND, filled);
        helper.assertTrue(MixtureContainers.transfer(player, InteractionHand.OFF_HAND, tank), "Manual bucket pour failed");
        helper.assertTrue(player.getOffhandItem().is(Items.BUCKET) && tank.getFluidAmount() == 2000
                        && liquid.equals(MixtureFluids.decode(tank.getFluid())), "Manual pour changed volume or bucket identity");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void bulkFillKeepsEquivalentVolumeAndRespectsCapacity(GameTestHelper helper) {
        var little = new MixtureBatch(MixtureBatch.Form.LIQUID, new BigDecimal("0.125"),
                Map.of("water", .875, "methanol", .125));
        var stack = MixtureItems.cell(little);
        var handler = stack.getCapability(Capabilities.FluidHandler.ITEM);
        var payload = MixtureFluids.encode(little.withVolume(new BigDecimal("1000.125")), 1000);
        helper.assertTrue(handler.fill(payload, FluidAction.SIMULATE) == 1000 && little.equals(MixtureItems.batch(stack)),
                "Simulating a fill modified the existing residue");
        helper.assertTrue(handler.fill(payload, FluidAction.EXECUTE) == 1000
                        && MixtureItems.batch(stack).exactVolume().compareTo(new BigDecimal("1000.25")) == 0,
                "Bulk fill did not preserve exact equivalent volume");
        var cap = BigDecimal.valueOf(Integer.MAX_VALUE);
        var almostFull = little.withVolume(cap.subtract(new BigDecimal("0.25")));
        var full = MixtureItems.cell(almostFull);
        var nearCapacity = full.getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(nearCapacity.fill(payload, FluidAction.EXECUTE) == 0 && almostFull.equals(MixtureItems.batch(full)),
                "A whole transport mB overflowed the fractional headroom");
        var limited = MixtureItems.cell(little.withVolume(cap.subtract(new BigDecimal("2.75"))));
        var limitedHandler = limited.getCapability(Capabilities.FluidHandler.ITEM);
        var denser = MixtureFluids.encode(little.withVolume(new BigDecimal("3.75")), 3);
        helper.assertTrue(limitedHandler.fill(denser, FluidAction.SIMULATE) == 2, "Near-capacity simulation selected an incorrect transfer size");
        helper.assertTrue(limitedHandler.fill(denser, FluidAction.EXECUTE) == 2
                        && MixtureItems.batch(limited).exactVolume().compareTo(cap.subtract(new BigDecimal("0.25"))) == 0,
                "A partial fill changed the accepted equivalent volume");
        var gas = MixtureItems.cell(MixtureBatch.pure(MixtureBatch.Form.GAS, 1000, "nitrogen"));
        var gasPort = gas.getCapability(Capabilities.FluidHandler.ITEM);
        helper.assertTrue(gasPort.drain(1000, FluidAction.EXECUTE).isEmpty() && gasPort.fill(payload, FluidAction.EXECUTE) == 0
                        && MixtureItems.batch(gas).components().equals(Map.of("nitrogen", 1.0)),
                "Fluid transfer erased the creative tank's gas phase");
        helper.succeed();
    }
}
