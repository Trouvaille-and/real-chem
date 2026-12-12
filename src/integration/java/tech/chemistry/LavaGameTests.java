package tech.chemistry;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.player.Player;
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
public final class LavaGameTests {
    private record Reactor(MixtureMachineEntity machine, Player player, MixtureMachineMenu menu, BlockPos position) {}

    @GameTest(template = "test_empty")
    public static void lavaSolidifiesImmediatelyInColdReactor(GameTestHelper helper) {
        var reactor = reactor(helper);
        reactor.menu().getSlot(MixtureMachineMenu.INPUT).set(new ItemStack(Items.LAVA_BUCKET));
        if (!reactor.menu().clickMenuButton(reactor.player(), MixtureMachineMenu.STORE)
                || !reactor.menu().getSlot(MixtureMachineMenu.INPUT).getItem().is(Items.BUCKET))
            helper.fail("A cold reactor refused the lava bucket");
        var powder = reactor.machine().vessel.snapshot(MixtureBatch.Form.POWDER);
        if (reactor.machine().control.active || reactor.machine().vessel.snapshot(MixtureBatch.Form.LIQUID) != null
                || powder == null || powder.volume().compareTo(BigDecimal.valueOf(1000)) != 0
                || !powder.composition().components().equals(expected("")))
            helper.fail("Cold lava did not immediately yield the five solid components");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void coolingKeepsWaterAndConservesLavaThroughReactorPort(GameTestHelper helper) {
        var reactor = reactor(helper);
        reactor.menu().useTarget(reactor.player(), ReactorPayloads.Target.TEMPERATURE, 1273.15);
        var port = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, reactor.position(), Direction.NORTH);
        if (port == null || port.fill(new FluidStack(Fluids.WATER, 171), IFluidHandler.FluidAction.EXECUTE) != 171
                || port.fill(new FluidStack(Fluids.LAVA, 319), IFluidHandler.FluidAction.EXECUTE) != 319)
            helper.fail("The hot reactor refused its water or lava feed");
        if (reactor.machine().vessel.snapshot(MixtureBatch.Form.POWDER) != null || port.getFluidInTank(0).getAmount() != 490)
            helper.fail("Lava solidified at the configured threshold");
        reactor.menu().useTarget(reactor.player(), ReactorPayloads.Target.TEMPERATURE, 1273.14);
        var liquid = reactor.machine().vessel.snapshot(MixtureBatch.Form.LIQUID);
        var powder = reactor.machine().vessel.snapshot(MixtureBatch.Form.POWDER);
        if (reactor.machine().control.active || liquid == null || powder == null
                || !liquid.composition().components().equals(Map.of("water", 1.0))
                || liquid.volume().subtract(BigDecimal.valueOf(171)).abs().doubleValue() > 1e-10
                || powder.volume().subtract(BigDecimal.valueOf(319)).abs().doubleValue() > 1e-10)
            helper.fail("Cooling moved water or lost part of the lava");
        if (!powder.composition().components().keySet().equals(expected("").keySet())
                || powder.composition().components().values().stream().anyMatch(ratio -> Math.abs(ratio - .2) > 1e-12))
            helper.fail("Cooling changed the solid lava ratios");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void legacyLavaAndFractionalVolumeSurviveTemperatureAwareApi(GameTestHelper helper) {
        var old = new CompoundTag();
        old.putString("form", "liquid");
        old.putLong("volume", 1);
        var components = new CompoundTag();
        components.putDouble("vanilla_lava", 1);
        old.put("components", components);
        var decoded = MixtureComponent.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow();
        if (!decoded.components().equals(expected("molten_"))) helper.fail("Old saved lava did not migrate");
        var amount = new BigDecimal("0.125");
        var inputs = List.of(new ChemistryApi.Phase(amount, decoded));
        var environment = new ChemistryApi.Conditions(293.15, 25, 101.325, false, 1, "", ChemistryApi.EquilibriumMethod.LOG, 0);
        var output = ChemistryApi.advanceReactor(inputs, environment).phases();
        if (output.size() != 1 || output.getFirst().unitComposition().form() != MixtureBatch.Form.POWDER
                || !output.getFirst().unitComposition().components().equals(expected(""))
                || output.getFirst().volume().compareTo(amount) != 0)
            helper.fail("Temperature-aware API lost a fractional frozen batch");
        helper.succeed();
    }

    static Map<String, Double> expected(String prefix) {
        return Map.of(prefix + "silicon_dioxide", .2, prefix + "iron_ii_oxide", .2,
                prefix + "aluminum_oxide", .2, prefix + "calcium_oxide", .2, prefix + "calcium_silicate", .2);
    }

    private static Reactor reactor(GameTestHelper helper) {
        var position = new BlockPos(2, 2, 2);
        helper.setBlock(position, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(position);
        var absolute = helper.absolutePos(position);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.REACTOR, machine);
        return new Reactor(machine, player, menu, absolute);
    }
}
