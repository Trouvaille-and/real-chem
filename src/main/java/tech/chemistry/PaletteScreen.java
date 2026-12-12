package tech.chemistry;

import java.awt.Color;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class PaletteScreen extends AbstractContainerScreen<PaletteMenu> {
    private static final int SLIDER_WIDTH = 154;
    private final ColorSlider[] sliders = new ColorSlider[3];
    private Button previous;
    private Button next;
    private int selection;
    private int rgb;
    private boolean initialized;

    PaletteScreen(PaletteMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 280;
        imageHeight = 166;
    }

    @Override protected void init() {
        super.init();
        if (!initialized) {
            if (!menu.choices().isEmpty()) rgb = menu.choices().getFirst().rgb();
            initialized = true;
        }
        previous = addRenderableWidget(Button.builder(Component.literal("<"), click -> select(selection - 1))
                .bounds(leftPos + 14, topPos + 31, 22, 18).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), click -> select(selection + 1))
                .bounds(leftPos + 244, topPos + 31, 22, 18).build());
        sliders[0] = addRenderableWidget(new ColorSlider("hue", 360, "°", 64));
        sliders[1] = addRenderableWidget(new ColorSlider("saturation", 100, "%", 89));
        sliders[2] = addRenderableWidget(new ColorSlider("value", 100, "%", 114));
        var save = addRenderableWidget(Button.builder(Component.translatable("mixture.palette.save"), click ->
                        PalettePayloads.save(menu.containerId, selection, PaletteColors.normalize(rgb)))
                .bounds(leftPos + 179, topPos + 137, 87, 19).build());
        save.active = !menu.choices().isEmpty();
        configSliders();
    }

    private void select(int selection) {
        if (selection < 0 || selection >= menu.choices().size()) return;
        this.selection = selection;
        rgb = menu.choices().get(selection).rgb();
        configSliders();
    }

    private void configSliders() {
        var hsv = Color.RGBtoHSB((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, null);
        for (int i = 0; i < sliders.length; i++) {
            sliders[i].reset(hsv[i]);
            sliders[i].active = !menu.choices().isEmpty();
        }
        previous.active = selection > 0;
        next.active = selection + 1 < menu.choices().size();
    }

    @Override protected void renderBg(GuiGraphics g, float tick, int mouseX, int mouseY) {
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF191623);
        g.fill(leftPos + 1, topPos + 1, leftPos + imageWidth - 1, topPos + 23, 0xFF3A2850);
        g.renderOutline(leftPos, topPos, imageWidth, imageHeight, 0xFF9775BA);
        if (menu.choices().isEmpty()) return;
        for (int channel = 0; channel < sliders.length; channel++) {
            final int cells = 36;
            for (int i = 0; i < cells; i++) {
                float ratio = (float) i / (cells - 1);
                float hue = channel == 0 ? ratio : sliders[0].ratio();
                float saturation = channel == 1 ? ratio : channel == 0 ? 1 : sliders[1].ratio();
                int color = Color.HSBtoRGB(hue, saturation, channel == 2 ? ratio : 1);
                int x = leftPos + 14 + SLIDER_WIDTH * i / cells;
                g.fill(x, topPos + 59 + channel * 25, leftPos + 14 + SLIDER_WIDTH * (i + 1) / cells,
                        topPos + 62 + channel * 25, color);
            }
        }
        g.fill(leftPos + 179, topPos + 62, leftPos + 266, topPos + 89, 0xFF000000 | PaletteColors.normalize(rgb));
        g.renderOutline(leftPos + 179, topPos + 62, 87, 27, 0xFF9775BA);
        var sample = menu.sampleBatch();
        if (sample != null && sample.components().size() > 1) {
            int preview = PaletteColors.preview(sample, menu.choices().get(selection).id(), PaletteColors.normalize(rgb),
                    id -> PaletteColors.color(id, PaletteColors.UNKNOWN));
            g.fill(leftPos + 179, topPos + 111, leftPos + 266, topPos + 128, 0xFF000000 | preview);
            g.renderOutline(leftPos + 179, topPos + 111, 87, 17, 0xFF9775BA);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 12, 8, 0xF3E8FF, false);
        if (menu.choices().isEmpty()) {
            g.drawCenteredString(font, Component.translatable("mixture.palette.sample_required"),
                    imageWidth / 2, 85, 0xE6D7F4);
            return;
        }
        var name = TechChemistry.mixtureName(menu.choices().get(selection).id()).getString();
        String selected = Component.translatable("mixture.palette.constituent").getString() + "  " + name;
        g.drawCenteredString(font, font.plainSubstrByWidth(selected, 196), imageWidth / 2, 36, 0xF3E8FF);
        g.drawCenteredString(font, Component.translatable("mixture.palette.preview"), 222, 51, 0xE6D7F4);
        g.drawCenteredString(font, String.format(Locale.ROOT, "#%06X", PaletteColors.normalize(rgb)), 222, 92, 0xE6D7F4);
        var sample = menu.sampleBatch();
        if (sample != null && sample.components().size() > 1)
            g.drawCenteredString(font, Component.translatable("mixture.palette.sample_preview"), 222, 102, 0xE6D7F4);
    }

    private final class ColorSlider extends AbstractSliderButton {
        private final String key;
        private final int steps;
        private final String suffix;

        ColorSlider(String key, int steps, String suffix, int offset) {
            super(PaletteScreen.this.leftPos + 14, PaletteScreen.this.topPos + offset, SLIDER_WIDTH, 19, Component.empty(), 0);
            this.key = key;
            this.steps = steps;
            this.suffix = suffix;
        }

        float ratio() { return (float) value; }

        void reset(float ratio) {
            value = ratio;
            updateMessage();
        }

        @Override protected void updateMessage() {
            setMessage(Component.translatable("mixture.palette." + key).append("  " + Math.round(value * steps) + suffix));
        }

        @Override protected void applyValue() {
            rgb = Color.HSBtoRGB(sliders[0].ratio(), sliders[1].ratio(), sliders[2].ratio()) & 0xFFFFFF;
        }
    }
}
