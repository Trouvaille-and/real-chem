package tech.chemistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class MaterialBookScreen extends AbstractContainerScreen<MaterialBookMenu> {
    private enum View { CATALOG, ANION, CATION }

    private static final int PAGE_SIZE = 6;
    private final List<Button> rows = new ArrayList<>();
    private final List<Button> shapes = new ArrayList<>();
    private List<Integer> matching = List.of();
    private List<MaterialBookMenu.Entry> displayed = List.of();
    private EditBox search;
    private Button previous, next, switchView, saltBack, saltAction;
    private View view = View.CATALOG;
    private int chosenAnion = -1;
    private int selected = -1, page = 0;
    private int category = -1;
    private final List<Button> categoryButtons = new ArrayList<>();

    MaterialBookScreen(MaterialBookMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 320;
        imageHeight = 239;
    }

    @Override protected void init() {
        String lastQuery = search == null ? "" : search.getValue();
        super.init();
        rows.clear();
        shapes.clear();
        categoryButtons.clear();
        search = new EditBox(font, leftPos + 12, topPos + 25, 220, 17, Component.translatable("mixture.book.search"));
        search.setMaxLength(64);
        search.setHint(Component.translatable("mixture.book.search"));
        search.setValue(lastQuery);
        search.setResponder(query -> { page = 0; rebuild(); });
        addRenderableWidget(search);
        switchView = addRenderableWidget(Button.builder(Component.empty(), click -> {
            chosenAnion = -1;
            changeView(view == View.CATALOG ? View.ANION : View.CATALOG);
        }).bounds(leftPos + 238, topPos + 25, 70, 17).build());
        for (int i = -1; i < SubstanceCategory.values().length; i++) {
            int filter = i;
            String name = i < 0 ? "all" : SubstanceCategory.values()[i].name().toLowerCase(Locale.ROOT);
            categoryButtons.add(addRenderableWidget(Button.builder(Component.translatable("mixture.book.category." + name),
                    click -> { category = filter; page = 0; rebuild(); })
                    .bounds(leftPos + 8 + (i + 1) * 38, topPos + 46, 37, 19).build()));
        }
        for (int i = 0; i < PAGE_SIZE; i++) {
            int row = i;
            rows.add(addRenderableWidget(Button.builder(Component.empty(), click -> {
                selected = matching.get(page * PAGE_SIZE + row);
                refreshButtons();
            }).bounds(leftPos + 12, topPos + 70 + i * 17, 296, 16).build()));
        }
        previous = addRenderableWidget(Button.builder(Component.literal("<"), click -> { page--; refreshButtons(); })
                .bounds(leftPos + 12, topPos + 175, 28, 17).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), click -> { page++; refreshButtons(); })
                .bounds(leftPos + 280, topPos + 175, 28, 17).build());
        for (var shape : MaterialBookMenu.Shape.values()) {
            shapes.add(addRenderableWidget(Button.builder(Component.translatable("mixture.book." + shape.name().toLowerCase(Locale.ROOT)), click -> {
                if (selected >= 0) send(selected * shapes.size() + shape.ordinal());
            }).bounds(leftPos + 12 + shape.ordinal() * 59, topPos + 208, 57, 20).build()));
        }
        saltBack = addRenderableWidget(Button.builder(Component.translatable("mixture.book.salt.back"),
                click -> changeView(View.ANION)).bounds(leftPos + 12, topPos + 208, 91, 20).build());
        saltAction = addRenderableWidget(Button.builder(Component.empty(), click -> chooseIon())
                .bounds(leftPos + 181, topPos + 208, 127, 20).build());
        setInitialFocus(search);
        rebuild();
    }

    private void changeView(View nextView) {
        view = nextView;
        selected = -1;
        page = 0;
        search.setValue("");
        rebuild();
    }

    private void chooseIon() {
        if (selected < 0) return;
        if (view == View.ANION) {
            chosenAnion = selected;
            changeView(View.CATION);
        } else if (view == View.CATION && chosenAnion >= 0 && chosenAnion < menu.anions().size()) {
            send(MaterialBookMenu.saltButton(chosenAnion, selected));
        }
    }

    private void send(int button) {
        if (minecraft != null && minecraft.gameMode != null)
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    private List<MaterialBookMenu.Entry> currentRows() {
        return switch (view) {
            case CATALOG -> menu.entries();
            case ANION -> menu.anions();
            case CATION -> menu.cations();
        };
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (search.isFocused() && keyCode != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE)
            return search.keyPressed(keyCode, scanCode, modifiers) || search.canConsumeInput();
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void rebuild() {
        displayed = currentRows();
        String query = search.getValue().strip().toLowerCase(Locale.ROOT);
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < displayed.size(); i++) {
            var row = displayed.get(i);
            if (view == View.CATALOG && category >= 0 && (row.categories() & SubstanceCategory.values()[category].bit()) == 0) continue;
            if (matches(row.id(), query) || matches(row.name(), query) || matches(row.formula(), query)
                    || matches(TechChemistry.mixtureName(row.id()).getString(), query))
                result.add(i);
        }
        matching = result;
        if (!matching.contains(selected)) selected = matching.isEmpty() ? -1 : matching.getFirst();
        page = Math.min(page, Math.max(0, pages() - 1));
        refreshButtons();
    }

    private static boolean matches(String value, String query) { return value.toLowerCase(Locale.ROOT).contains(query); }
    private int pages() { return Math.max(1, (matching.size() + PAGE_SIZE - 1) / PAGE_SIZE); }

    private void refreshButtons() {
        if (previous == null) return;
        for (int i = 0; i < rows.size(); i++) {
            var panel = rows.get(i);
            int index = page * PAGE_SIZE + i;
            panel.active = panel.visible = index < matching.size();
            if (panel.visible) {
                int picked = matching.get(index);
                var row = displayed.get(picked);
                String name = Component.translatableWithFallback("material.tech_chemistry." + row.id(), row.name()).getString();
                panel.setMessage(Component.literal(font.plainSubstrByWidth(
                        (picked == selected ? "> " : "") + name + "  ·  " + row.formula(), 250)));
            }
        }
        boolean catalog = view == View.CATALOG;
        switchView.setMessage(Component.translatable(catalog ? "mixture.book.salt.open" : "mixture.book.salt.catalog"));
        for (int i = 0; i < categoryButtons.size(); i++) {
            categoryButtons.get(i).visible = catalog;
            categoryButtons.get(i).active = catalog && i != category + 1;
        }
        previous.active = page > 0;
        next.active = page + 1 < pages();
        for (var shape : MaterialBookMenu.Shape.values()) {
            var button = shapes.get(shape.ordinal());
            button.visible = catalog;
            button.active = catalog && selected >= 0 && displayed.get(selected).supports(shape);
        }
        saltBack.active = saltBack.visible = view == View.CATION;
        saltAction.visible = !catalog;
        saltAction.active = !catalog && selected >= 0 && (view == View.ANION || chosenAnion >= 0);
        saltAction.setMessage(Component.translatable(view == View.ANION ? "mixture.book.salt.choose_anion" : "mixture.book.salt.create"));
    }

    @Override public void render(GuiGraphics graphics, int x, int y, float partialTick) {
        if (displayed != currentRows()) rebuild();
        super.render(graphics, x, y, partialTick);
    }

    @Override protected void renderBg(GuiGraphics g, float tick, int x, int y) {
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF191623);
        g.fill(leftPos + 1, topPos + 1, leftPos + imageWidth - 1, topPos + 23, 0xFF3A2850);
        g.renderOutline(leftPos, topPos, imageWidth, imageHeight, 0xFF9775BA);
    }

    @Override protected void renderLabels(GuiGraphics g, int x, int y) {
        g.drawString(font, title, 12, 8, 0xF3E8FF, false);
        g.drawCenteredString(font, Component.translatable("mixture.book.page", page + 1, pages(), matching.size()),
                imageWidth / 2, 180, 0xE4CFFB);
        if (view == View.ANION)
            g.drawString(font, Component.translatable("mixture.book.salt.anions"), 12, 53, 0xE4CFFB, false);
        else if (view == View.CATION && chosenAnion >= 0 && chosenAnion < menu.anions().size())
            g.drawString(font, Component.translatable("mixture.book.salt.cations", menu.anions().get(chosenAnion).formula()),
                    12, 53, 0xE4CFFB, false);
        if (matching.isEmpty()) g.drawCenteredString(font, Component.translatable("mixture.book.none"), imageWidth / 2, 110, 0xC6AFDD);
    }
}
