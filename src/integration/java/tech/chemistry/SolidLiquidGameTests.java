package tech.chemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SolidLiquidGameTests {
    @GameTest(template = "test_empty")
    public static void sodiumAndWaterReactThroughDevice(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.REACTOR, machine);
        menu.useTarget(player, ReactorPayloads.Target.TEMPERATURE, 287);
        // Dilution keeps the exothermic reaction below water's fast-boiling region.
        menu.getSlot(MixtureMachineMenu.INPUT).set(MixtureItems.cell(
                MixtureBatch.pure(MixtureBatch.Form.LIQUID, 10_000, "water")));
        if (!menu.clickMenuButton(player, MixtureMachineMenu.STORE)) helper.fail("Reactor refused the water");
        menu.getSlot(MixtureMachineMenu.INPUT).set(MixtureItems.sample(TechChemistry.DATA.substance("sodium"), MaterialBookMenu.Shape.POWDER));
        if (!menu.clickMenuButton(player, MixtureMachineMenu.STORE)) helper.fail("Reactor refused the sodium powder");
        if (machine.vessel.snapshot(MixtureBatch.Form.GAS) != null) helper.fail("Paused reactor reacted");
        if (!menu.clickMenuButton(player, MixtureMachineMenu.START)) helper.fail("Could not start the reactor");
        helper.succeedWhen(() -> {
            var gas = machine.vessel.get(MixtureBatch.Form.GAS);
            var liquid = machine.vessel.get(MixtureBatch.Form.LIQUID);
            if (gas == null || liquid == null || !gas.components().containsKey("hydrogen")
                    || !liquid.components().containsKey("sodium_ion") || !liquid.components().containsKey("hydroxide_ion"))
                helper.fail("Sodium and water have not reached the reactor products (T=" + machine.control.temperature
                        + ", steps=" + machine.control.steps + ", gas=" + gas + ", liquid=" + liquid + ")");
            if (machine.vessel.snapshot(MixtureBatch.Form.POWDER) != null) helper.fail("Sodium powder was left in the reactor");
            menu.getSlot(MixtureMachineMenu.AUX).set(new ItemStack(TechChemistry.FLUID_CELL.get()));
            if (!menu.clickMenuButton(player, MixtureMachineMenu.TAKE_GAS)) helper.fail("Could not collect hydrogen");
            if (!MixtureItems.batch(menu.getSlot(MixtureMachineMenu.OUTPUT).getItem()).components().containsKey("hydrogen"))
                helper.fail("The reaction gas did not reach the receiver");
        });
    }
}
