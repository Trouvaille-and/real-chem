package tech.chemistry;

import java.math.BigDecimal;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

final class MixtureMachineScreen extends AbstractContainerScreen<MixtureMachineMenu> {
    private final java.util.List<Button> phaseButtons = new java.util.ArrayList<>();
    private final java.util.List<Button> tabs = new java.util.ArrayList<>();
    private EditBox targetValue;
    private final java.util.List<Button> targets = new java.util.ArrayList<>();
    private Button run, mode, heating, method, catalyst, pvDown, pvUp;
    private Button applyTarget, clearButton, units, style;
    private static final int CELSIUS = ReactorPayloads.Target.values().length;
    private ReactorPayloads.Status cachedStatus;
    private boolean cachedMass;
    private java.util.List<ReactorPayloads.InventoryRow> cachedRows;
    private int monitor, offset, targetOrdinal;
    private boolean byMass = true, area, confirmClear;

    MixtureMachineScreen(MixtureMachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = menu.kind.reactionVessel() ? 320 : 224;
        imageHeight = menu.kind == MixtureMachineKind.REACTOR ? 240 : 264;
    }

    @Override protected void init() {
        super.init();
        phaseButtons.clear();
        tabs.clear();
        targets.clear();
        if (menu.kind == MixtureMachineKind.SINTERER) {
            button(84, 38, 98, "mixture.action.sinter_store", MixtureMachineMenu.STORE);
            button(117, 70, 42, "mixture.action.take_one", MixtureMachineMenu.TAKE_POWDER);
            button(163, 70, 47, "mixture.action.take_ingot", MixtureMachineMenu.TAKE_INGOT);
            button(159, 114, 49, "mixture.action.take_gas", MixtureMachineMenu.TAKE_GAS);
            button(224, 45, 88, "mixture.action.sinter_start", MixtureMachineMenu.START);
            button(224, 89, 42, "mixture.action.temp_down", MixtureMachineMenu.TEMP_DOWN);
            button(270, 89, 42, "mixture.action.temp_up", MixtureMachineMenu.TEMP_UP);
            targetValue = numberField(225, 117, 86);
            action(Component.translatable("mixture.monitor.apply"), click -> submitTarget(), 225, 140, 86, 18);
        } else if (menu.kind == MixtureMachineKind.REACTOR) {
            button(84, 38, 98, "mixture.action.store", MixtureMachineMenu.STORE);
            phaseButton(115, 70, 42, "mixture.action.take_one", MixtureMachineMenu.TAKE_POWDER);
            phaseButton(161, 70, 47, "mixture.action.take_stack", MixtureMachineMenu.TAKE_STACK);
            phaseButton(159, 92, 49, "mixture.action.take_liquid", MixtureMachineMenu.TAKE_LIQUID);
            phaseButton(159, 114, 49, "mixture.action.take_gas", MixtureMachineMenu.TAKE_GAS);
            phaseButton(159, 136, 49, "mixture.action.take_oil", MixtureMachineMenu.TAKE_OIL);
            phaseButton(222, 215, 92, "mixture.action.take_component", MixtureMachineMenu.TAKE_COMPONENT);
            initMonitoring();
            run = button(222, 29, 92, "mixture.action.run", MixtureMachineMenu.START);
            button(222, 71, 45, "mixture.action.temp_down", MixtureMachineMenu.TEMP_DOWN);
            button(269, 71, 45, "mixture.action.temp_up", MixtureMachineMenu.TEMP_UP);
            pvDown = button(222, 101, 45, "mixture.action.pv_down", MixtureMachineMenu.PV_DOWN);
            pvUp = button(269, 101, 45, "mixture.action.pv_up", MixtureMachineMenu.PV_UP);
            button(222, 131, 45, "mixture.action.contact_down", MixtureMachineMenu.CONTACT_DOWN);
            button(269, 131, 45, "mixture.action.contact_up", MixtureMachineMenu.CONTACT_UP);
            mode = button(222, 151, 45, "mixture.action.mode", MixtureMachineMenu.MODE);
            heating = button(269, 151, 45, "mixture.action.heat", MixtureMachineMenu.HEAT);
            method = button(222, 170, 92, "mixture.action.method", MixtureMachineMenu.METHOD);
            catalyst = button(222, 189, 92, "mixture.action.catalyst", MixtureMachineMenu.CATALYST);
            heating.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("mixture.action.heat")));
            mode.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("mixture.action.mode")));
            catalyst.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("mixture.panel.catalyst_tip")));
            updatePanel();
        } else if (menu.kind != MixtureMachineKind.LEGACY_PACKER) {
            button(84, 38, 98, "mixture.action." + menu.kind.name().toLowerCase(java.util.Locale.ROOT), MixtureMachineMenu.STORE);
        }
    }

    private Button button(int x, int y, int width, String key, int id) {
        return action(Component.translatable(key), ignored -> {
            if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }, x, y, width, y >= 40 && x >= 222 ? 17 : 18);
    }

    private Button action(Component text, Button.OnPress click, int x, int y, int width, int height) {
        return addRenderableWidget(new Button(leftPos + x, topPos + y, width, height, text, click, narration -> narration.get()) {
            @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                int x = getX(), y = getY();
                boolean focused = isHoveredOrFocused();
                int background = !active ? 0xFF24423D : focused ? 0xFF2C4A53 : 0xFF202D38;
                int border = !active ? 0xFF75CABC : focused ? 0xFF9DDED7 : 0xFF43606A;
                g.fill(x, y, x + getWidth(), y + getHeight(), background);
                g.renderOutline(x, y, getWidth(), getHeight(), border);
                g.drawCenteredString(font, font.plainSubstrByWidth(getMessage().getString(), getWidth() - 4),
                        x + getWidth() / 2, y + (getHeight() - 8) / 2, active ? 0xE4EFF4 : 0xABF4E5);
            }
        });
    }

    private EditBox numberField(int x, int y, int width) {
        var box = new EditBox(font, leftPos + x, topPos + y, width, 18, Component.translatable("mixture.monitor.value"));
        box.setHint(Component.translatable("mixture.monitor.value"));
        box.setMaxLength(24);
        return addRenderableWidget(box);
    }

    private void submitTarget() {
        try {
            double value = Double.parseDouble(targetValue.getValue());
            if (!Double.isFinite(value)) throw new NumberFormatException();
            if (menu.kind == MixtureMachineKind.REACTOR && targetOrdinal == CELSIUS) value += 273.15;
            var target = menu.kind == MixtureMachineKind.SINTERER || targetOrdinal == CELSIUS ? ReactorPayloads.Target.TEMPERATURE
                    : ReactorPayloads.Target.values()[targetOrdinal];
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new ReactorPayloads.TargetInput(menu.containerId, target, value));
        } catch (NumberFormatException error) {
            if (minecraft.player != null)
                minecraft.player.displayClientMessage(Component.translatable("mixture.error.target_range"), true);
        }
    }

    private void phaseButton(int x, int y, int width, String key, int id) {
        phaseButtons.add(button(x, y, width, key, id));
    }

    private void initMonitoring() {
        String[] names = { "phases", "composition", "reactions", "targets" };
        for (int i = 0; i < names.length; i++) {
            int tab = i;
            tabs.add(action(Component.translatable("mixture.monitor." + names[i]),
                    ignored -> { monitor = tab; offset = 0; confirmClear = false; refreshMonitor(); },
                    130 + i * 45, 4, 43, 17));
        }
        units = action(Component.empty(), click -> { byMass = !byMass; offset = 0; refreshMonitor(); }, 17, 67, 64, 16);
        style = action(Component.empty(), click -> { area = !area; offset = 0; refreshMonitor(); }, 85, 67, 62, 16);
        String[] keys = {"kelvin", "pressure", "volume", "moles", "grams", "speed", "step", "celsius"};
        for (int i = 0; i < keys.length; i++) {
            int index = i;
            targets.add(action(Component.translatable("mixture.panel." + keys[i]), click -> {
                targetOrdinal = index;
                targetValue.setValue("");
                confirmClear = false;
                refreshMonitor();
            }, 16 + i % 4 * 48, 65 + i / 4 * 17, 46, 16));
        }
        targetValue = numberField(17, 102, 104);
        applyTarget = action(Component.translatable("mixture.monitor.apply"), click -> submitTarget(), 127, 102, 76, 18);
        clearButton = action(Component.empty(), ignored -> {
            if (confirmClear && minecraft.gameMode != null)
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, MixtureMachineMenu.CLEAR);
            confirmClear = !confirmClear;
            refreshMonitor();
        }, 17, 139, 90, 16);
        refreshMonitor();
    }

    private void refreshMonitor() {
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).active = i != monitor;
        for (var button : phaseButtons) visible(button, monitor == 0);
        menu.showPhaseSlots(monitor == 0);
        visible(units, monitor == 1);
        visible(style, monitor == 1);
        for (int i = 0; i < targets.size(); i++) {
            visible(targets.get(i), monitor == 3);
            targets.get(i).active &= i != targetOrdinal;
        }
        visible(targetValue, monitor == 3);
        if (monitor != 3) {
            targetValue.setFocused(false);
            if (getFocused() == targetValue) setFocused(null);
        }
        visible(applyTarget, monitor == 3);
        visible(clearButton, monitor == 3);
        units.setMessage(Component.translatable(byMass ? "mixture.monitor.mass" : "mixture.monitor.moles"));
        style.setMessage(Component.translatable(area ? "mixture.monitor.area" : "mixture.monitor.list"));
        clearButton.setMessage(Component.translatable(confirmClear ? "mixture.monitor.confirm_clear" : "mixture.monitor.clear"));
    }

    private static void visible(net.minecraft.client.gui.components.AbstractWidget widget, boolean enabled) {
        widget.visible = enabled;
        widget.active = enabled;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (targetValue != null && targetValue.isFocused() && key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                submitTarget();
                return true;
            }
            return targetValue.keyPressed(key, scan, modifiers) || targetValue.canConsumeInput();
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if ((monitor == 1 || monitor == 2) && x >= leftPos + 12 && x <= leftPos + 213
                && y >= topPos + 65 && y <= topPos + 145) {
            int count = menu.status() == null ? 0 : monitor == 1 ? menu.status().inventory().size() : menu.status().reactions().size();
            offset = Math.max(0, Math.min(Math.max(0, count - (monitor == 1 && !area ? 4 : 3)), offset + (dy < 0 ? 1 : -1)));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    private void drawMonitor(GuiGraphics g) {
        var data = menu.status();
        if (monitor == 3) {
            label(g, targetOrdinal == CELSIUS ? "mixture.panel.celsius_range" : "mixture.target."
                    + ReactorPayloads.Target.values()[targetOrdinal].name().toLowerCase(Locale.ROOT), 18, 125);
            if (data != null) g.drawString(font, "×" + amount(data.speed()) + " · " + amount(data.stepLimit() * 100) + "%",
                    112, 143, 0xAEC4CE, false);
            return;
        }
        if (data == null) { label(g, "mixture.monitor.loading", 40, 90); return; }
        if (monitor == 1 && !ChemistryClient.wearingGoggles(minecraft.player)) {
            label(g, "mixture.monitor.goggles", 40, 97);
            return;
        }
        if (monitor == 1) {
            var ordered = orderedInventory(data);
            if (ordered.isEmpty()) { label(g, "mixture.monitor.empty", 18, 97); return; }
            if (area) {
                double total = ordered.stream().mapToDouble(this::rowWeight).sum();
                double position = 17;
                if (total > 0) for (var row : ordered) {
                    double next = position + 185 * rowWeight(row) / total;
                    g.fill((int) position, 88, (int) next, 98, 0xFF000000 | row.rgb());
                    position = next;
                }
            }
            int y = area ? 103 : 87;
            int index = 0;
            for (var row : ordered.stream().skip(offset).limit(area ? 3 : 4).toList()) {
                rowBackground(g, y, 13, index++);
                g.fill(19, y + 3, 25, y + 9, 0xFF000000 | row.rgb());
                var name = Component.translatable("mixture.form." + row.phase().name().toLowerCase(Locale.ROOT))
                        .getString() + " · " + TechChemistry.mixtureName(row.id()).getString();
                String value = amount(rowWeight(row)) + (byMass ? " g" : " mol");
                int x = 201 - font.width(value);
                g.drawString(font, ellipsis(name + " · " + row.formula(), x - 33), 30, y + 2, 0xE1EDF3, false);
                g.drawString(font, value, x, y + 2, 0xABDCD5, false);
                y += 13;
            }
        } else {
            if (data.reactions().isEmpty()) { label(g, "mixture.monitor.no_candidates", 18, 87); return; }
            int y = 68, index = 0;
            for (var reaction : data.reactions().stream().skip(offset).limit(3).toList()) {
                rowBackground(g, y, 24, index++);
                boolean ready = reaction.state() == ReactorPayloads.ReactionState.READY;
                g.fill(18, y + 4, 20, y + 20, ready ? 0xFF6DCEAE : 0xFF68777E);
                g.drawString(font, ellipsis(reaction.equation(), 174), 24, y + 3, ready ? 0xEDF7F9 : 0xBACAD1, false);
                g.drawString(font, stateText(reaction), 24, y + 13, ready ? 0x81D9BC : 0xD7BE90, false);
                y += 25;
            }
        }
    }

    private void rowBackground(GuiGraphics g, int y, int height, int index) {
        g.fill(17, y, 206, y + height - 1, index % 2 == 0 ? 0xFF1B2A34 : 0xFF1F303B);
    }

    private java.util.List<ReactorPayloads.InventoryRow> orderedInventory(ReactorPayloads.Status data) {
        if (cachedStatus != data || cachedMass != byMass) {
            cachedStatus = data;
            cachedMass = byMass;
            cachedRows = data.inventory().stream().sorted(java.util.Comparator.comparingDouble(this::rowWeight).reversed()).toList();
        }
        return cachedRows;
    }

    private String ellipsis(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - 7)) + "…";
    }

    private Component stateText(ReactorPayloads.ReactionRow row) {
        return Component.translatable("mixture.reaction.state." + row.state().name().toLowerCase(Locale.ROOT),
                row.state() == ReactorPayloads.ReactionState.TOO_COLD ? temperature(row.minimumT()) : amount(row.minimumP()));
    }

    private double rowWeight(ReactorPayloads.InventoryRow row) { return byMass ? row.grams() : row.moles(); }
    private static String temperature(double kelvin) {
        return String.format(Locale.ROOT, "%.1f°C/%sK", kelvin - 273.15, amount(kelvin));
    }

    private static String amount(double value) {
        return Double.isFinite(value) ? ChemistryClient.format(java.math.BigDecimal.valueOf(value), 4) : "—";
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {

        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        var data = menu.status();
        int x = mouseX - leftPos, y = mouseY - topPos;
        if (data == null || x < 17 || x > 206) return;
        if (monitor == 2 && y >= 68 && y < 143) {
            int index = offset + (y - 68) / 25;
            if (index >= data.reactions().size()) return;
            var row = data.reactions().get(index);
            graphics.renderComponentTooltip(font, java.util.List.of(Component.literal(row.equation()), stateText(row),
                    Component.literal("ΔG " + amount(row.deltaG()) + " · ΔH " + amount(row.deltaH()) + " kJ/mol")), mouseX, mouseY);
        }
        int first = area ? 103 : 87;
        if (monitor == 1 && y >= first && y < first + (area ? 3 : 4) * 13 && ChemistryClient.wearingGoggles(minecraft.player)) {
            var rows = orderedInventory(data);
            int index = offset + (y - first) / 13;
            if (index >= rows.size()) return;
            var row = rows.get(index);
            graphics.renderComponentTooltip(font, java.util.List.of(TechChemistry.mixtureName(row.id()), Component.literal(row.formula()
                    + " · " + amount(row.moles()) + " mol · " + amount(row.grams()) + " g")), mouseX, mouseY);
        }
    }

    @Override protected void renderBg(GuiGraphics g, float tick, int mouseX, int mouseY) {
        int l = leftPos, t = topPos;
        g.fill(l, t, l + imageWidth, t + imageHeight, 0xFF111A23);
        g.renderOutline(l, t, imageWidth, imageHeight, 0xFF4A6471);
        g.fill(l + 1, t + 1, l + imageWidth - 1, t + 25, 0xFF1B2A36);
        g.fill(l + 12, t + 62, l + 212, t + (menu.kind == MixtureMachineKind.REACTOR ? 159 : 177), 0xFF16232E);
        g.fill(l + 12, t + 62, l + 212, t + 63, 0xFF496672);
        if (menu.kind.reactionVessel()) {
            g.fill(l + 219, t + 26, l + 317, t + 237, 0xFF16232E);
            g.fill(l + 219, t + 26, l + 220, t + 237, 0xFF3C5663);
            if (monitor == 0) for (int i = 0; i < (menu.kind == MixtureMachineKind.REACTOR ? 4 : 3); i++) {
                int row = t + 67 + 22 * i;
                int color = switch (i) { case 0 -> 0xFFE5AC63; case 1 -> 0xFF69CFC4; case 3 -> 0xFFE5C87A; default -> 0xFFADB5EF; };
                g.fill(l + 13, row, l + 210, row + 21, 0xFF1D2C37);
                g.fill(l + 13, row, l + 14, row + 21, color);
            }
        }
        for (var slot : menu.slots) {
            if (!slot.isActive()) continue;
            int x = l + slot.x, y = t + slot.y;
            g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF45606F);
            g.fill(x, y, x + 16, y + 16, 0xFF101A24);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 12, 8, 0xF1E8FF, false);
        label(g, "mixture.slot.input", 12, 29);
        label(g, "mixture.slot.output", 186, 29);
        if (menu.getSlot(MixtureMachineMenu.AUX).isActive())
            label(g, "mixture.slot.tank", 48, 29);

        if (menu.kind.reactionVessel()) {
            if (menu.kind == MixtureMachineKind.REACTOR && monitor != 0) drawMonitor(g);
            else {
                for (int i = 0; i < (menu.kind == MixtureMachineKind.REACTOR ? MixtureVessel.CHANNELS.size() : 3); i++) {
                    var form = MixtureVessel.CHANNELS.get(i);
                    var batch = MixtureItems.batch(menu.getSlot(MixtureMachineMenu.POWDER + i).getItem());
                    var volume = i == 0 && menu.status() != null ? new BigDecimal(menu.status().powderVolume())
                            : batch == null ? BigDecimal.ZERO : batch.exactVolume();
                    label(g, "mixture.form." + form.name().toLowerCase(Locale.ROOT), 37, 70 + 22 * i);
                    g.drawString(font, ellipsis(ChemistryClient.format(volume, 5) + " mB", i == 0 ? 75 : 115),
                            37, 80 + 22 * i, 0xBCD2DE, false);
                }
            }
            if (menu.kind == MixtureMachineKind.SINTERER) drawSinterer(g);
            else drawReactor(g);
        } else {
            Component text = Component.translatable("mixture.help." + menu.kind.name().toLowerCase(java.util.Locale.ROOT));
            g.drawWordWrap(font, text, 16, 75, 190, 0xDDD1ED);
        }
        if (menu.kind != MixtureMachineKind.REACTOR) g.drawString(font, playerInventoryTitle, 31, 178, 0xBDD2DA, false);
    }

    private void drawSinterer(GuiGraphics g) {
        drawValue(g, Component.translatable(menu.view(MixtureMachineMenu.RUNNING) == 1 ? "mixture.sinter.running" : "mixture.sinter.stopped"), 222, 29);
        drawValue(g, Component.literal(temperature(menu.view(MixtureMachineMenu.TEMPERATURE))), 224, 70);
        g.drawWordWrap(font, Component.translatable("mixture.sinter.tip"), 224, 168, 88, 0xBED3DE);
        if (menu.view(MixtureMachineMenu.CYCLES) < 0) label(g, "mixture.reactor.blocked", 222, 177);
    }

    @Override protected void containerTick() {
        super.containerTick();
        if (menu.kind == MixtureMachineKind.REACTOR) updatePanel();
    }

    private void updatePanel() {
        boolean pressure = menu.view(MixtureMachineMenu.CONSTRAINT) == 1;
        boolean active = menu.view(MixtureMachineMenu.RUNNING) == 1;
        run.setMessage(Component.translatable(menu.view(MixtureMachineMenu.CYCLES) < 0 ? "mixture.panel.blocked"
                : active ? "mixture.panel.stop" : "mixture.panel.start"));
        mode.setMessage(Component.translatable(pressure ? "mixture.reactor.constant_p" : "mixture.reactor.constant_v"));
        pvDown.setMessage(Component.translatable(pressure ? "mixture.panel.p_minus" : "mixture.panel.v_minus"));
        pvUp.setMessage(Component.translatable(pressure ? "mixture.panel.p_plus" : "mixture.panel.v_plus"));
        var heat = ReactorControl.Heat.values();
        var algorithms = ReactorControl.Approximation.values();
        heating.setMessage(Component.translatable("mixture.reactor.heat." +
                heat[Math.floorMod(menu.view(MixtureMachineMenu.HEAT_MODE), heat.length)].name().toLowerCase(Locale.ROOT)));
        method.setMessage(Component.translatable("mixture.panel.algorithm", Component.translatable("mixture.reactor.method." +
                algorithms[Math.floorMod(menu.view(MixtureMachineMenu.APPROX), algorithms.length)].name().toLowerCase(Locale.ROOT))));
        catalyst.setMessage(Component.translatable(menu.view(MixtureMachineMenu.CATALYST_STATE) == 1
                ? "mixture.reactor.catalyst_set" : "mixture.action.catalyst"));
    }

    private void drawReactor(GuiGraphics g) {
        var data = menu.status();
        double kelvin = data == null ? menu.view(MixtureMachineMenu.TEMPERATURE) : data.kelvin();
        boolean active = menu.view(MixtureMachineMenu.RUNNING) == 1;
        g.fill(219, 29, 221, 46, active ? 0xFF63E9AC : 0xFFE9AD63);
        g.drawCenteredString(font, String.format(Locale.ROOT, "%.2f °C", kelvin - 273.15), 268, 49, 0xFFFFCD81);
        g.drawCenteredString(font, amount(kelvin) + " K", 268, 60, 0xFFCCDDEB);
        boolean pressure = menu.view(MixtureMachineMenu.CONSTRAINT) == 1;
        drawValue(g, Component.literal((data == null ? scaled(MixtureMachineMenu.PRESSURE, 10) : amount(data.pressure())) + " kPa"), 223, pressure ? 90 : 120);
        drawValue(g, Component.literal((data == null ? scaled(MixtureMachineMenu.VOLUME, 10) : amount(data.headspace())) + " L"), 223, pressure ? 120 : 90);
        if (monitor != 0) {
            drawValue(g, Component.literal("Q " + menu.view(MixtureMachineMenu.Q) + " · U " + menu.view(MixtureMachineMenu.U)), 223, 212);
            drawValue(g, Component.literal(scaled(MixtureMachineMenu.MASS, 10) + " g · C " + scaled(MixtureMachineMenu.CAPACITY, 10)), 223, 224);
        }
        if (monitor == 2 || (monitor == 1 && ChemistryClient.wearingGoggles(minecraft.player))) {
            int n = data == null ? 0 : monitor == 1 ? data.inventory().size() : data.reactions().size();
            int rows = monitor == 1 && !area ? 4 : 3;
            offset = Math.min(offset, Math.max(0, n - rows));
            if (n > rows) g.drawString(font, Component.translatable("mixture.panel.scroll", offset + 1,
                    Math.min(n, offset + rows), n), 18, 147, 0x91BDCE, false);
        }
        g.drawCenteredString(font, "A", 15, 168, 0x9CDFD0);
        g.drawCenteredString(font, scaled(MixtureMachineMenu.CONTACT, 100), 15, 180, 0x9CDFD0);
    }

    private String scaled(int metric, int unit) {
        return java.math.BigDecimal.valueOf(menu.view(metric)).divide(java.math.BigDecimal.valueOf(unit)).stripTrailingZeros().toPlainString();
    }

    private void drawValue(GuiGraphics g, Component value, int x, int y) {
        g.drawString(font, font.plainSubstrByWidth(value.getString(), 93), x, y, 0xD3E1E8, false);
    }

    private void label(GuiGraphics g, String key, int x, int y) {
        g.drawString(font, Component.translatable(key), x, y, 0xAFC7D1, false);
    }
}
