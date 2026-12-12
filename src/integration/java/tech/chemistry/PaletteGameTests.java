package tech.chemistry;

import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PaletteGameTests {
    @GameTest(template = "test_empty")
    public static void palettePersistsAndDoesNotChangeMixtureIdentity(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        var stored = new PaletteData();
        helper.assertTrue(stored.store("water", 0x4367A2), "Valid palette color was rejected");
        helper.assertTrue(stored.store("methanol", 0xFFFFFF), "Pure white should be normalized");
        helper.assertTrue(!stored.store("hydrogen", -1), "Out-of-range palette color was accepted");
        var restored = PaletteData.load(stored.save(new CompoundTag(), registries), registries);
        helper.assertTrue(restored.colors().equals(Map.of("water", 0x4367A2, "methanol", 0xFEFEFE)),
                "Saved palette lost or changed the selected colors");

        var water = MixtureBatch.pure(MixtureBatch.Form.LIQUID, 1000, "water");
        var oldCell = MixtureItems.cell(water);
        var oldLiquid = MixtureFluids.encode(water);
        var previous = PaletteData.get(helper.getLevel().getServer()).colors();
        try {
            PaletteColors.setServer(restored.colors());
            helper.assertTrue(TechChemistry.DATA.tint(water) == 0x4367A2, "Server presentation ignored palette change");
            helper.assertTrue(ItemStack.isSameItemSameComponents(oldCell, MixtureItems.cell(water)),
                    "Recoloring made matching item stacks incompatible");
            helper.assertTrue(FluidStack.isSameFluidSameComponents(oldLiquid, MixtureFluids.encode(water)),
                    "Recoloring made matching fluids incompatible");
            PaletteColors.setClient(Map.of("water", 0x0000FF, "methanol", 0x888888), restored.colors());
            var mixture = new MixtureBatch(MixtureBatch.Form.LIQUID, 1000, Map.of("water", .75, "methanol", .25));
            helper.assertTrue(PaletteColors.clientTint(water, 0x10) == 0x4367A2
                            && PaletteColors.clientTint(mixture, 0x10) == 0x728DB9,
                    "Client did not recolor existing samples with the synced composition palette");
        } finally {
            PaletteColors.setServer(previous);
            PaletteColors.clearClient();
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void paletteSelectionRequiresTheSameHandSample(GameTestHelper helper) {
        var liquid = new MixtureBatch(MixtureBatch.Form.LIQUID, 1000, Map.of("water", .75, "methanol", .25));
        var sample = MixtureItems.cell(liquid);
        var choices = PaletteMenu.choicesFor(sample);
        helper.assertTrue(choices.stream().map(PaletteMenu.Choice::id).toList().equals(java.util.List.of("water", "methanol")),
                "Mixture did not expose each substance for selection");
        var menu = new PaletteMenu(1, sample, choices);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PaletteTool.item()));
        player.setItemInHand(InteractionHand.OFF_HAND, sample);
        helper.assertTrue(menu.stillValid(player), "Palette rejected a valid creative player with both hand items");
        player.setItemInHand(InteractionHand.OFF_HAND, MixtureItems.cell(liquid.withVolume(500)));
        helper.assertTrue(!menu.stillValid(player), "Palette stayed active after changing the sample");
        var survival = helper.makeMockPlayer(GameType.SURVIVAL);
        survival.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PaletteTool.item()));
        survival.setItemInHand(InteractionHand.OFF_HAND, sample);
        helper.assertTrue(!menu.stillValid(survival), "Survival player could use the creative palette");
        helper.succeed();
    }
}
