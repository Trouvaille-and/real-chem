package tech.chemistry.mixin.client;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tech.chemistry.ChemistryCreativeTab;

@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeInventorySectionsMixin extends AbstractContainerScreen<CreativeModeInventoryScreen.ItemPickerMenu> {
    @Unique private static final int TECH_CHEMISTRY_COLUMNS = 9;
    @Unique private static final int TECH_CHEMISTRY_VISIBLE_ROWS = 5;
    @Shadow private static CreativeModeTab selectedTab;
    @Shadow private float scrollOffs;
    @Unique private final Map<Integer, ChemistryCreativeTab.Section> techChemistry$headings = new HashMap<>();

    protected CreativeInventorySectionsMixin(CreativeModeInventoryScreen.ItemPickerMenu menu,
                                              Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "selectTab", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$ItemPickerMenu;scrollTo(F)V"))
    private void techChemistry$layoutSelectedTab(CreativeModeTab tab, CallbackInfo ci) {
        techChemistry$layout();
    }

    @Inject(method = "refreshCurrentTabContents", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$ItemPickerMenu;getScrollForRowIndex(I)F"))
    private void techChemistry$layoutRefreshedTab(Collection<ItemStack> items, CallbackInfo ci) {
        techChemistry$layout();
    }

    @Unique
    private void techChemistry$layout() {
        techChemistry$headings.clear();
        if (!ChemistryCreativeTab.isChemistryTab(selectedTab)) return;

        // These empty slots are local to the screen. The tab and search lists contain only real items.
        var entries = List.copyOf(menu.items);
        menu.items.clear();
        for (var stack : entries) {
            var heading = ChemistryCreativeTab.sectionStartingAt(stack);
            if (heading != null) {
                while (menu.items.size() % TECH_CHEMISTRY_COLUMNS != 0) menu.items.add(ItemStack.EMPTY);
                techChemistry$headings.put(menu.items.size() / TECH_CHEMISTRY_COLUMNS, heading);
                for (int column = 0; column < TECH_CHEMISTRY_COLUMNS; column++) menu.items.add(ItemStack.EMPTY);
            }
            menu.items.add(stack);
        }
    }

    @Inject(method = "renderBg", at = @At("TAIL"))
    private void techChemistry$renderHeadings(GuiGraphics graphics, float partialTick, int mouseX, int mouseY, CallbackInfo ci) {
        if (techChemistry$headings.isEmpty()) return;
        int left = leftPos + menu.slots.getFirst().x - 1;
        int right = leftPos + menu.slots.get(TECH_CHEMISTRY_COLUMNS - 1).x + 17;
        for (int row = 0; row < TECH_CHEMISTRY_VISIBLE_ROWS; row++) {
            var heading = techChemistry$headingAt(row);
            if (heading == null) continue;
            int top = topPos + menu.slots.get(row * TECH_CHEMISTRY_COLUMNS).y - 1;
            graphics.fill(left, top, right, top + 18, 0xFF393440);
            graphics.drawString(font, heading.title(), left + 5, top + 5, 0xFFEDE7F3, false);
        }
    }

    @Unique
    private ChemistryCreativeTab.Section techChemistry$headingAt(int visibleRow) {
        int extraRows = Math.ceilDiv(menu.items.size(), TECH_CHEMISTRY_COLUMNS) - TECH_CHEMISTRY_VISIBLE_ROWS;
        int firstRow = Math.max(0, Math.round(scrollOffs * extraRows));
        return techChemistry$headings.get(firstRow + visibleRow);
    }

    @Unique
    private boolean techChemistry$isHeading(Slot slot) {
        return !techChemistry$headings.isEmpty()
                && slot != null && slot.index >= 0
                && slot.index < TECH_CHEMISTRY_COLUMNS * TECH_CHEMISTRY_VISIBLE_ROWS
                && techChemistry$headingAt(slot.index / TECH_CHEMISTRY_COLUMNS) != null;
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics graphics, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!techChemistry$isHeading(slot)) super.renderSlotHighlight(graphics, slot, mouseX, mouseY, partialTick);
    }

    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void techChemistry$ignoreHeadingClicks(Slot slot, int slotId, int mouseButton, ClickType type, CallbackInfo ci) {
        if (techChemistry$isHeading(slot)) ci.cancel();
    }
}
