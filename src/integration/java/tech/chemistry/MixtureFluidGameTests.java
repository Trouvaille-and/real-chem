package tech.chemistry;

import java.math.BigDecimal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MixtureFluidGameTests {
    @GameTest(template = "test_empty")
    public static void fluidCopiesAndSerializationKeepComposition(GameTestHelper helper) {
        var water = MixtureFluids.decode(new FluidStack(Fluids.WATER, 1000));
        var methanol = MixtureBatch.pure(MixtureBatch.Form.LIQUID, 500, "methanol");
        var mixture = MixtureFluids.mix(water, methanol);
        var encoded = MixtureFluids.encode(mixture.withVolume(new BigDecimal("1500.125")), 1500);
        var saved = encoded.save(helper.getLevel().registryAccess());
        var decodedStack = FluidStack.parse(helper.getLevel().registryAccess(), saved).orElseThrow();
        var whole = MixtureFluids.decode(decodedStack);
        var taken = MixtureFluids.decode(decodedStack.copyWithAmount(1000));
        var remainder = MixtureFluids.decode(decodedStack.copyWithAmount(500));
        if (!MixtureFluids.isCarrier(decodedStack) || !whole.components().equals(mixture.components())
                || whole.exactVolume().compareTo(new BigDecimal("1500.125")) != 0)
            helper.fail("Fluid serialization changed its composition");
        if (taken.exactVolume().add(remainder.exactVolume()).subtract(whole.exactVolume()).abs()
                .compareTo(new BigDecimal("1e-28")) > 0)
            helper.fail("Fluid splitting lost fractional equivalent contents");
        if (Math.abs(taken.components().getOrDefault("methanol", 0.0) - 1.0 / 3) > 1e-10)
            helper.fail("Fluid splitting changed the mixture ratio");
        if (MixtureFluids.tint(decodedStack) != (0xFF000000 | TechChemistry.DATA.tint(mixture)))
            helper.fail("Copied fluid lost its calculated mixture color");
        var wholeBasis = MixtureFluids.encode(mixture.withVolume(new BigDecimal("2000.25")), 2000);
        var bucketBasis = MixtureFluids.encode(mixture.withVolume(new BigDecimal("1000.125")), 1000);
        if (!FluidStack.isSameFluidSameComponents(wholeBasis, bucketBasis))
            helper.fail("Equivalent transport ratios are not canonical");
        var lava = MixtureFluids.decode(new FluidStack(Fluids.LAVA, 500));
        if (lava == null || !lava.components().equals(LavaGameTests.expected("molten_")))
            helper.fail("Vanilla lava must decode to five equal molten components");
        var blend = MixtureFluids.mix(water, lava);
        var dyed = MixtureFluids.encode(blend);
        if (MixtureFluids.tint(dyed) != (0xFF000000 | TechChemistry.DATA.tint(blend)))
            helper.fail("Two distinct fluids did not produce the weighted render color");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void reactorTransfersThroughBucketAndPipeCapability(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var absolute = helper.absolutePos(pos);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.REACTOR, machine);
        menu.getSlot(MixtureMachineMenu.INPUT).set(new ItemStack(Items.WATER_BUCKET));
        if (!menu.clickMenuButton(player, MixtureMachineMenu.STORE) || !menu.getSlot(MixtureMachineMenu.INPUT).getItem().is(Items.BUCKET))
            helper.fail("The reactor did not accept the vanilla bucket");
        var port = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, absolute, Direction.NORTH);
        if (port == null) throw new IllegalStateException("The reactor did not expose a liquid port");
        var methanol = MixtureFluids.encode(MixtureBatch.pure(MixtureBatch.Form.LIQUID, 500, "methanol"));
        if (port.fill(methanol, IFluidHandler.FluidAction.SIMULATE) != 500 || port.getFluidInTank(0).getAmount() != 1000)
            helper.fail("Simulated pipe fill mutated the reactor contents");
        if (port.fill(methanol, IFluidHandler.FluidAction.EXECUTE) != 500) helper.fail("Reactor refused a carrier liquid");
        menu.getSlot(MixtureMachineMenu.AUX).set(new ItemStack(Items.BUCKET));
        if (!menu.clickMenuButton(player, MixtureMachineMenu.TAKE_LIQUID)) helper.fail("Reactor could not fill an ordinary bucket");
        var collected = MixtureContainers.contents(menu.getSlot(MixtureMachineMenu.OUTPUT).getItem());
        var remaining = MixtureFluids.decode(port.drain(1000, IFluidHandler.FluidAction.EXECUTE));
        if (collected == null || remaining == null || collected.volume() != 1000 || remaining.volume() != 500)
            helper.fail("Bucket and machine drain received the wrong amounts");
        if (!collected.components().equals(remaining.components()) || port.getFluidInTank(0).getAmount() != 0)
            helper.fail("Bucket and machine drain received different mixture ratios");
        helper.succeed();
    }
}
