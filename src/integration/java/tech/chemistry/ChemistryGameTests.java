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
public final class ChemistryGameTests {
    @GameTest(template = "test_empty")
    public static void pickingCompoundBlockPreservesMaterial(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        var block = TechChemistry.MATERIAL_BLOCK.get();
        var level = helper.getLevel();
        var absolute = helper.absolutePos(pos);
        helper.setBlock(pos, block);

        var batch = MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, "silicon_dioxide");
        var stack = MixtureItems.withBatch(new ItemStack(TechChemistry.MATERIAL_BLOCK_ITEM.get()), batch);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var state = level.getBlockState(absolute);
        block.setPlacedBy(level, absolute, state, player, stack);

        var picked = block.getCloneItemStack(level, absolute, state);
        require(helper, batch.equals(MixtureItems.batch(picked)), "Picked block lost its stored composition");
        require(helper, java.util.Objects.equals(stack.get(net.minecraft.core.component.DataComponents.DYED_COLOR),
                picked.get(net.minecraft.core.component.DataComponents.DYED_COLOR)), "Picked block lost its stored color");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void bookGrantsSolidsAndFluids(GameTestHelper helper) {
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(TechChemistry.MATERIAL_BOOK.get()));
        var book = new MaterialBookMenu(1, TechChemistry.DATA.bookEntries(), TechChemistry.DATA.bookIons());
        var hydrogenSulfide = book.entries().stream().filter(row -> row.id().equals("hydrogen_sulfide")).findFirst().orElseThrow();
        int dualCategory = SubstanceCategory.HYDRIDE.bit() | SubstanceCategory.SULFIDE.bit();
        require(helper, (hydrogenSulfide.categories() & dualCategory) == dualCategory, "Book lost overlapping categories");
        int solid = button(book, "silicon_dioxide", MaterialBookMenu.Shape.BLOCK);
        int gas = button(book, "nitrogen", MaterialBookMenu.Shape.TANK);
        int prohibited = button(book, "nitrogen", MaterialBookMenu.Shape.INGOT);
        require(helper, !book.clickMenuButton(player, prohibited), "Fluid must not grant a separate ingot");
        require(helper, book.clickMenuButton(player, solid), "Book did not grant a compound block");
        require(helper, book.clickMenuButton(player, gas), "Book did not grant a gas sample");
        boolean foundGas = player.getInventory().items.stream().map(MixtureItems::batch)
                .anyMatch(batch -> batch != null && batch.form() == MixtureBatch.Form.GAS && batch.components().containsKey("nitrogen"));
        require(helper, foundGas, "Product inventory did not receive the nitrogen composition");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void reactorMenuKeepsIonsAndSeparatesSolid(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.REACTOR, machine);
        feed(helper, player, menu, MixtureItems.sample(TechChemistry.DATA.substance("water"), MaterialBookMenu.Shape.TANK));
        var acid = new MixtureBatch(MixtureBatch.Form.LIQUID, 1000,
                java.util.Map.of("water", .8, "hydrogen_ion", .1, "chloride_ion", .1));
        var base = new MixtureBatch(MixtureBatch.Form.LIQUID, 1000,
                java.util.Map.of("water", .8, "sodium_ion", .1, "hydroxide_ion", .1));
        feed(helper, player, menu, MixtureItems.cell(acid));
        feed(helper, player, menu, MixtureItems.cell(base));
        var liquid = machine.vessel.snapshot(MixtureBatch.Form.LIQUID).composition().components();
        require(helper, liquid.containsKey("sodium_ion") && liquid.containsKey("chloride_ion"), "Missing spectator ions");
        require(helper, !liquid.containsKey("hydrogen_ion") && !liquid.containsKey("hydroxide_ion"), "Neutralization failed");
        menu.getSlot(MixtureMachineMenu.AUX).set(MixtureItems.cell(MixtureBatch.pure(MixtureBatch.Form.LIQUID, 100, "water")));
        require(helper, menu.clickMenuButton(player, MixtureMachineMenu.TAKE_LIQUID), "Could not drain liquid");
        var output = MixtureItems.batch(menu.getSlot(MixtureMachineMenu.OUTPUT).getItem());
        require(helper, output != null && Math.abs(output.exactVolume().doubleValue() - 3000) < 1e-8, "Incorrect drained volume");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void reactorTargetsPreservePhaseOnInvalidDrain(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        machine.vessel.insert(MixtureBatch.pure(MixtureBatch.Form.GAS, 144, "nitrogen"));
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.REACTOR, machine);
        require(helper, machine.control.mass > 0 && machine.control.heatCapacity > 0, "Reopened menu reported empty thermodynamics");
        machine.vessel.clear(MixtureBatch.Form.GAS);
        menu.getSlot(MixtureMachineMenu.INPUT).set(MixtureItems.sample(TechChemistry.DATA.substance("water"), MaterialBookMenu.Shape.TANK));
        menu.useTarget(player, ReactorPayloads.Target.TEMPERATURE, 425);
        require(helper, machine.control.temperature == 425, "Numeric temperature target was ignored");
        menu.useTarget(player, ReactorPayloads.Target.MOLES, 2);
        menu.useTarget(player, ReactorPayloads.Target.GRAMS, TechChemistry.DATA.rules().mass("water"));
        require(helper, !menu.getSlot(MixtureMachineMenu.INPUT).getItem().isEmpty(), "Creative selector was consumed");
        require(helper, machine.vessel.get(MixtureBatch.Form.LIQUID).volume() == 432, "Incorrect molar or mass dose");
        menu.getSlot(MixtureMachineMenu.AUX).set(MixtureItems.cell(MixtureBatch.pure(MixtureBatch.Form.GAS, 100, "nitrogen")));
        require(helper, !menu.clickMenuButton(player, MixtureMachineMenu.TAKE_LIQUID), "Liquid was combined with gas");
        require(helper, machine.vessel.get(MixtureBatch.Form.LIQUID).volume() == 432, "Rejected drain lost fluid");
        require(helper, MixtureItems.batch(menu.getSlot(MixtureMachineMenu.AUX).getItem()).volume() == 100, "Rejected drain modified the tank");
        machine.vessel.clear(MixtureBatch.Form.LIQUID);
        var exact = new java.math.BigDecimal("0.273");
        machine.vessel.restore(MixtureBatch.Form.LIQUID, new MixtureVessel.Portion(exact,
                new MixtureBatch(MixtureBatch.Form.LIQUID, 1, java.util.Map.of("water", .8, "sodium_ion", .1, "chloride_ion", .1))));
        menu.getSlot(MixtureMachineMenu.AUX).set(MixtureItems.cell(MixtureBatch.pure(MixtureBatch.Form.LIQUID, 100, "water")));
        require(helper, menu.clickMenuButton(player, MixtureMachineMenu.TAKE_LIQUID), "Fractional phase stayed trapped");
        require(helper, machine.vessel.snapshot(MixtureBatch.Form.LIQUID) == null, "Fractional drain left liquid in the vessel");
        var output = menu.getSlot(MixtureMachineMenu.OUTPUT).getItem();
        var drained = MixtureItems.batch(output);
        for (String id : java.util.List.of("sodium_ion", "chloride_ion")) {
            var ionVolume = drained.exactVolume().multiply(java.math.BigDecimal.valueOf(drained.components().get(id)));
            require(helper, Math.abs(ionVolume.doubleValue() - .0273) < 1e-12, "Draining changed the amount of " + id);
        }
        require(helper, drained.components().keySet().equals(java.util.Set.of("water", "sodium_ion", "chloride_ion")),
                "Draining changed which components were stored");
        var tag = MixtureComponent.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, drained).getOrThrow();
        require(helper, MixtureComponent.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow().equals(drained),
                "Saved tank lost fractional volume or composition");
        menu.getSlot(MixtureMachineMenu.OUTPUT).set(ItemStack.EMPTY);
        feed(helper, player, menu, output);
        require(helper, machine.vessel.volume(MixtureBatch.Form.LIQUID).compareTo(exact.add(java.math.BigDecimal.valueOf(100))) == 0,
                "Fractional volume was lost while reinserting the tank");
        var gas = MixtureBatch.pure(MixtureBatch.Form.GAS, 1, "nitrogen").withVolume(exact);
        machine.vessel.insert(gas);
        menu.getSlot(MixtureMachineMenu.AUX).set(new ItemStack(TechChemistry.FLUID_CELL.get()));
        require(helper, menu.clickMenuButton(player, MixtureMachineMenu.TAKE_GAS), "Fractional gas stayed trapped");
        var gasOutput = MixtureItems.batch(menu.getSlot(MixtureMachineMenu.OUTPUT).getItem());
        require(helper, gasOutput.equals(gas) && machine.vessel.snapshot(MixtureBatch.Form.GAS) == null, "Incorrect gas drain");
        require(helper, machine.vessel.snapshot(MixtureBatch.Form.LIQUID) != null, "Gas drain changed the liquid phase");

        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sintererUsesActualBlockTicker(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.SINTERER));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.SINTERER, machine);
        var sample = MixtureItems.sample(TechChemistry.DATA.substance("calcium_carbonate"), MaterialBookMenu.Shape.POWDER);
        sample.setCount(8);
        feed(helper, player, menu, sample);
        require(helper, menu.clickMenuButton(player, MixtureMachineMenu.START), "Could not enable sinterer");
        require(helper, menu.clickMenuButton(player, MixtureMachineMenu.TEMP_UP), "Sintering temperature button rejected");
        menu.useTarget(player, ReactorPayloads.Target.TEMPERATURE, 1200);
        require(helper, machine.control.temperature == 1200, "Sinterer rejected numeric temperature");

        helper.succeedWhen(() -> {
            var gas = machine.vessel.snapshot(MixtureBatch.Form.GAS);
            require(helper, gas != null && gas.composition().components().containsKey("carbon_dioxide"), "Sinterer has not produced gas");
        });
    }

    @GameTest(template = "test_empty")
    public static void legacyBatchPreservesStoredComponents(GameTestHelper helper) {
        var saved = new net.minecraft.nbt.CompoundTag();
        saved.putString("form", "liquid");
        saved.putLong("volume", 100);
        saved.putString("exact_volume", "100.125");
        saved.putString("grade", "analytical");
        var components = new net.minecraft.nbt.CompoundTag();
        components.putDouble("water", .875);
        components.putDouble("radioactive_impurity", .015625);
        saved.put("components", components);
        var remainder = new net.minecraft.nbt.CompoundTag();
        remainder.putDouble("water", .0625);
        remainder.putDouble("sodium_chloride", .03125);
        remainder.putDouble("impurity", .015625);
        saved.put("impurities", remainder);
        var loaded = MixtureComponent.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved).getOrThrow();
        require(helper, loaded.exactVolume().compareTo(new java.math.BigDecimal("100.125")) == 0,
                "Legacy load lost exact liquid volume");
        require(helper, loaded.components().equals(java.util.Map.of(
                "water", .9375, "sodium_ion", .015625, "chloride_ion", .015625,
                "radioactive_impurity", .015625, "impurity", .015625)),
                "Legacy load did not preserve recorded fractions and split the dissolved salt");
        var rewritten = (net.minecraft.nbt.CompoundTag) MixtureComponent.CODEC.encodeStart(
                net.minecraft.nbt.NbtOps.INSTANCE, loaded).getOrThrow();
        require(helper, !rewritten.contains("grade") && !rewritten.contains("impurities"),
                "New saves still write purity metadata");
        require(helper, MixtureComponent.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, rewritten).getOrThrow().equals(loaded),
                "Reloading canonical mixture changed volume or components");
        helper.succeed();
    }


    @GameTest(template = "test_empty")
    public static void legacyPackerCannotProcessMixtures(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.LEGACY_PACKER));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var menu = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.LEGACY_PACKER, machine);
        var input = MixtureItems.powder(new MixtureBatch(MixtureBatch.Form.POWDER, 144,
                java.util.Map.of("copper", .875, "silicon_dioxide", .125)), 1);
        menu.getSlot(MixtureMachineMenu.INPUT).set(input.copy());
        require(helper, !menu.clickMenuButton(player, MixtureMachineMenu.STORE), "Legacy packer still processes material");
        require(helper, ItemStack.matches(input, menu.getSlot(MixtureMachineMenu.INPUT).getItem()),
                "Legacy packer changed the input");
        require(helper, menu.getSlot(MixtureMachineMenu.OUTPUT).getItem().isEmpty(), "Legacy packer created output");
        var debug = helper.getLevel().getServer().getCommands().getDispatcher().getRoot().getChild("mixture").getChild("debug");
        require(helper, debug.getChild("pack") == null, "Packing command is still registered");
        helper.succeed();
    }

    private static void feed(GameTestHelper helper, net.minecraft.world.entity.player.Player player,
                             MixtureMachineMenu menu, ItemStack sample) {
        menu.getSlot(MixtureMachineMenu.INPUT).set(sample);
        require(helper, menu.clickMenuButton(player, MixtureMachineMenu.STORE), "Machine would not accept sample");
    }

    private static int button(MaterialBookMenu menu, String id, MaterialBookMenu.Shape shape) {
        for (int i = 0; i < menu.entries().size(); i++) {
            if (menu.entries().get(i).id().equals(id)) return i * MaterialBookMenu.Shape.values().length + shape.ordinal();
        }
        throw new IllegalArgumentException("Missing sample " + id);
    }

    private static void require(GameTestHelper helper, boolean value, String message) {
        if (!value) helper.fail(message);
    }
}
