package tech.chemistry;

import java.util.Locale;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class ChemistryCreativeTab {
    public enum Section {
        TOOLS, MACHINES, INGOTS, BLOCKS, POWDERS, NUGGETS, FLUIDS;

        public Component title() {
            return Component.translatable("itemGroup.tech_chemistry.chemistry.section." + name().toLowerCase(Locale.ROOT));
        }
    }

    private ChemistryCreativeTab() {}

    static void fill(CreativeModeTab.ItemDisplayParameters parameters, CreativeModeTab.Output output) {
        output.accept(TechChemistry.GOGGLES.get());
        output.accept(TechChemistry.MATERIAL_BOOK.get());
        output.accept(PaletteTool.item());
        for (var kind : MixtureMachineKind.values()) {
            if (kind != MixtureMachineKind.LEGACY_PACKER) output.accept(TechChemistry.machine(kind));
        }
        output.accept(TechChemistry.SUPPRESSOR_ITEM.get());
        addSolids(output, TechChemistry.INGOT.get(), MixtureBatch.Form.INGOT);
        addSolids(output, TechChemistry.MATERIAL_BLOCK.get().asItem(), MixtureBatch.Form.BLOCK);
        TechChemistry.OXIDATION_ITEMS.addToTab(output);
        addSolids(output, TechChemistry.POWDER.get(), MixtureBatch.Form.POWDER);
        addSolids(output, TechChemistry.NUGGET.get(), MixtureBatch.Form.NUGGET);
        output.accept(TechChemistry.FLUID_CELL.get());
        sampleTank(output, "water", MixtureBatch.Form.LIQUID, 300);
        sampleTank(output, "methanol", MixtureBatch.Form.LIQUID, 100);
        for (var element : TechChemistry.ELEMENT_TABLE.elements()) {
            if (element.solid()) continue;
            var form = element.phase().equals("liquid") ? MixtureBatch.Form.LIQUID : MixtureBatch.Form.GAS;
            sampleTank(output, element.id(), form, element.id().equals("nitrogen") ? 300 : 100);
        }
    }

    private static void addSolids(CreativeModeTab.Output output, Item generic, MixtureBatch.Form form) {
        output.accept(generic);
        TechChemistry.ELEMENT_ITEMS.addToTab(output, form);
    }

    private static void sampleTank(CreativeModeTab.Output output, String id, MixtureBatch.Form form, long volume) {
        var item = MixtureItems.cell(MixtureBatch.pure(form, volume, id));
        item.set(DataComponents.CUSTOM_NAME, Component.translatable("mixture.sample.tank", TechChemistry.mixtureName(id), volume));
        output.accept(item);
    }

    public static boolean isChemistryTab(CreativeModeTab tab) {
        return tab == TechChemistry.CHEMISTRY_TAB.get();
    }

    public static Section sectionStartingAt(ItemStack stack) {
        if (stack.is(TechChemistry.GOGGLES.get())) return Section.TOOLS;
        if (stack.is(TechChemistry.machine(MixtureMachineKind.GRINDER).asItem())) return Section.MACHINES;
        if (stack.is(TechChemistry.INGOT.get())) return Section.INGOTS;
        if (stack.is(TechChemistry.MATERIAL_BLOCK_ITEM.get())) return Section.BLOCKS;
        if (stack.is(TechChemistry.POWDER.get())) return Section.POWDERS;
        if (stack.is(TechChemistry.NUGGET.get())) return Section.NUGGETS;
        if (stack.is(TechChemistry.FLUID_CELL.get()) && MixtureItems.batch(stack) == null) return Section.FLUIDS;
        return null;
    }
}
