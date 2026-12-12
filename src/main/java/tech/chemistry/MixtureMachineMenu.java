package tech.chemistry;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.fluids.FluidType;

final class MixtureMachineMenu extends AbstractContainerMenu {
    static final int INPUT = 0, AUX = 1, OUTPUT = 2, POWDER = 3, LIQUID = 4, GAS = 5, OIL = 6, PLAYER = 7;
    static final int STORE = 0, TAKE_POWDER = 1, TAKE_STACK = 2, TAKE_LIQUID = 3, TAKE_GAS = 4;

    static final int TAKE_INGOT = 5, START = 10, MODE = 11, HEAT = 12, TEMP_DOWN = 13, TEMP_UP = 14,
            PV_DOWN = 15, PV_UP = 16, CONTACT_DOWN = 17, CONTACT_UP = 18, CATALYST = 19, METHOD = 20, TAKE_COMPONENT = 21, CLEAR = 22, TAKE_OIL = 6;
    static final int TEMPERATURE = 0, PRESSURE = 1, VOLUME = 2, CONTACT = 3, CONSTRAINT = 4, HEAT_MODE = 5,
            RUNNING = 6, APPROX = 7, Q = 8, U = 9, MASS = 10, CAPACITY = 11, CYCLES = 12, CATALYST_STATE = 13;
    private final int[] controlValues = new int[14];
    final MixtureMachineKind kind;
    private final MixtureMachineEntity machine;
    private final Player viewer;
    private long lastStatusTick = Long.MIN_VALUE;
    private ReactorPayloads.Status status;
    private boolean showPhaseSlots = true;
    private final SimpleContainer queue = new SimpleContainer(3);
    private final SimpleContainer preview = new SimpleContainer(MixtureVessel.CHANNELS.size());

    static MixtureMachineMenu client(int id, Inventory inventory, RegistryFriendlyByteBuf data) {
        return new MixtureMachineMenu(id, inventory, data.readEnum(MixtureMachineKind.class), null);
    }

    MixtureMachineMenu(int id, Inventory inventory, MixtureMachineKind kind, MixtureMachineEntity machine) {
        super(TechChemistry.MACHINE_MENU.get(), id);
        this.kind = kind;
        this.machine = machine;
        this.viewer = inventory.player;
        addSlot(new Slot(queue, INPUT, 16, 41) {
            @Override public boolean mayPlace(ItemStack stack) { return MixtureItems.batch(stack) != null
                    || (kind == MixtureMachineKind.REACTOR && MixtureContainers.isFilledBucket(stack)); }
        });
        addSlot(new Slot(queue, AUX, 52, 41) {
            @Override public boolean isActive() {
                return kind.reactionVessel() || kind == MixtureMachineKind.MELTER;
            }

            @Override public boolean mayPlace(ItemStack stack) {
                return isActive() && (kind.reactionVessel() ? fluidReceiver(stack) : emptyTank(stack));
            }

            @Override public int getMaxStackSize() { return 1; }
        });
        addSlot(new Slot(queue, OUTPUT, 192, 41) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
        for (int i = 0; i < MixtureVessel.CHANNELS.size(); i++) {
            int index = i;
            addSlot(new Slot(preview, i, 16, 72 + i * 22) {
                @Override public boolean isActive() { return kind.reactionVessel() && showPhaseSlots && (index != 3 || kind == MixtureMachineKind.REACTOR); }
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
            });
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9 + 9, 32 + col * 18, (kind == MixtureMachineKind.REACTOR ? 164 : 188) + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 32 + col * 18, kind == MixtureMachineKind.REACTOR ? 222 : 246));
        if (kind.reactionVessel() && machine != null) machine.readContents();
        syncControls();
        refresh();
    }

    private void syncControls() {
        if (!kind.reactionVessel()) return;
        for (int i = 0; i < controlValues.length; i++) {
            int index = i;
            addDataSlot(controlHalf(index, 0));
            addDataSlot(controlHalf(index, 16));
        }
    }

    private DataSlot controlHalf(int index, int shift) {
        return new DataSlot() {
            @Override public int get() {
                int metric = machine == null ? controlValues[index] : reading(index);
                return (short) (metric >>> shift);
            }

            @Override public void set(int value) {
                controlValues[index] = (controlValues[index] & ~(0xFFFF << shift)) | ((value & 0xFFFF) << shift);
            }
        };
    }

    int view(int index) { return controlValues[index]; }

    private int reading(int index) {
        var control = machine.control;
        return switch (index) {
            case TEMPERATURE -> integer(control.temperature);
            case PRESSURE -> integer(control.pressure(machine.vessel) * 10);
            case VOLUME -> integer(control.gasVolume(machine.vessel) * 10);
            case CONTACT -> integer(control.contact * 100);
            case CONSTRAINT -> control.constantPressure ? 1 : 0;
            case HEAT_MODE -> control.heat.ordinal();
            case RUNNING -> control.active ? 1 : 0;
            case APPROX -> control.approximation.ordinal();
            case Q -> integer(control.lastHeat);
            case U -> integer(control.lastInternalEnergy);
            case MASS -> integer(control.mass * 10);
            case CAPACITY -> integer(control.heatCapacity * 10);
            case CYCLES -> control.steps;
            case CATALYST_STATE -> control.catalyst.isEmpty() ? 0 : 1;
            default -> 0;
        };
    }

    private static int integer(double value) {
        return (int) Math.round(ReactorControl.clamp(value, Integer.MIN_VALUE, Integer.MAX_VALUE));
    }

    private void configure(int button) {
        require(kind != MixtureMachineKind.SINTERER || button == START || button == TEMP_DOWN || button == TEMP_UP, "mixture.error.action");
        var control = machine.control;
        switch (button) {
            case START -> control.active = !control.active;
            case MODE -> control.constantPressure = !control.constantPressure;
            case CLEAR -> {
                machine.vessel.clear();
                control.active = false;
                control.heat = ReactorControl.Heat.OFF;
                control.lastHeat = control.lastInternalEnergy = 0;
                control.steps = 0;
            }
            case HEAT -> control.heat = ReactorControl.Heat.values()[(control.heat.ordinal() + 1) % ReactorControl.Heat.values().length];
            case TEMP_DOWN, TEMP_UP -> machine.setTemperature(
                    ReactorControl.clamp(control.temperature + (button == TEMP_UP ? 50 : -50), 1, 5000));
            case PV_DOWN, PV_UP -> control.adjustPressureOrVolume(button == PV_UP ? 1 : -1);
            case CONTACT_DOWN, CONTACT_UP -> control.adjustContact(button == CONTACT_UP ? 1 : -1);
            case CATALYST -> {
                var source = MixtureItems.batch(queue.getItem(INPUT));
                control.catalyst = source == null ? "" : source.components().entrySet().stream()
                        .max(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).orElse("");
            }
            case METHOD -> control.approximation = ReactorControl.Approximation.values()[
                    (control.approximation.ordinal() + 1) % ReactorControl.Approximation.values().length];
            default -> throw new IllegalArgumentException("mixture.error.action");
        }
    }

    @Override public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
        syncStatus();
    }

    ReactorPayloads.Status status() { return status; }
    void showPhaseSlots(boolean visible) { showPhaseSlots = visible; }
    void acceptStatus(ReactorPayloads.Status report) { status = report; }

    private void syncStatus() {
        if (!kind.reactionVessel() || machine == null || !(viewer instanceof net.minecraft.server.level.ServerPlayer server)
                || server.containerMenu != this || machine.getLevel() == null) return;
        long tick = machine.getLevel().getGameTime();
        if (lastStatusTick != Long.MIN_VALUE && tick - lastStatusTick < 12) return;
        var rules = TechChemistry.DATA.rules();
        if (rules == null) return;
        var report = ReactorTelemetry.status(containerId, machine.vessel, rules, machine.control, kind == MixtureMachineKind.SINTERER);
        if (!report.equals(status)) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(server, report);
        status = report;
        lastStatusTick = tick;
    }

    void useTarget(Player player, ReactorPayloads.Target target, double value) {
        if (machine == null || !stillValid(player)) return;
        if (kind != MixtureMachineKind.REACTOR
                && (kind != MixtureMachineKind.SINTERER || target != ReactorPayloads.Target.TEMPERATURE)) return;
        try {
            var control = machine.control;
            var rules = TechChemistry.DATA.rules();
            require(rules != null, "mixture.error.no_catalog");
            switch (target) {
                case TEMPERATURE -> { ReactorControl.target(value, 1, 5000); machine.setTemperature(value); }
                case PRESSURE -> control.setPressure(machine.vessel, value);
                case VOLUME -> control.setVolume(machine.vessel, value);
                case SPEED -> { ReactorControl.target(value, .01, 100); control.rateScale = value; }
                case STEP_LIMIT -> { ReactorControl.target(value, .00001, 1); control.maxFraction = value; }
                case MOLES, GRAMS -> doseSample(target, value, rules);
            }
            machine.readContents();
            machine.wake();
            lastStatusTick = Long.MIN_VALUE;
            broadcastChanges();
        } catch (IllegalArgumentException | ArithmeticException e) {
            player.displayClientMessage(Component.translatable(e instanceof ArithmeticException
                    ? "mixture.error.overflow" : e.getMessage()), true);
        }
    }

    private void doseSample(ReactorPayloads.Target target, double value, ReactionRules rules) {
        ReactorControl.target(value, 1e-10, 1e14);
        var sample = ingredient(queue.getItem(INPUT));
        require(sample != null && sample.components().size() == 1, "mixture.error.component_sample");
        var id = sample.components().keySet().iterator().next();
        var definition = rules.catalog.substance(id);
        require(definition != null && definition.charge() == 0, "mixture.error.component_charge");
        var form = sample.form().isFluid() ? sample.form() : MixtureBatch.Form.POWDER;
        double mb = value * ReactorControl.MB_PER_MOL / (target == ReactorPayloads.Target.GRAMS ? rules.mass(id) : 1);
        var staging = machine.vessel.copy();
        staging.insert(new MixtureVessel.Portion(java.math.BigDecimal.valueOf(mb), MixtureBatch.pure(form, 1, id)), MixtureItems::insoluble);
        ReactionEngine.solidifyLava(staging, machine.control.temperature);
        var result = ReactionEngine.ambient(staging, rules);
        machine.vessel.replaceWith(staging);
        if (result.steps() > 0) {
            machine.control.lastHeat = result.heat();
            machine.control.lastInternalEnergy = result.heat();
            machine.control.steps = result.steps();
        }
    }

    private void refresh() {
        if (!kind.reactionVessel() || machine == null) return;
        for (int i = 0; i < MixtureVessel.CHANNELS.size(); i++) {
            var batch = machine.vessel.get(MixtureVessel.CHANNELS.get(i));
            ItemStack next = MixtureItems.preview(batch);
            if (!ItemStack.matches(preview.getItem(i), next)) preview.setItem(i, next);
        }
    }

    @Override public boolean stillValid(Player player) {
        if (!player.isCreative() || kind == MixtureMachineKind.LEGACY_PACKER) return false;
        if (machine == null) return true;
        var pos = machine.getBlockPos();
        return player.level() == machine.getLevel() && !machine.isRemoved() && player.level().getBlockEntity(pos) == machine
                && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64;
    }

    @Override public boolean clickMenuButton(Player player, int button) {
        if (machine == null || !stillValid(player)) return false;
        try {
            if (kind == MixtureMachineKind.REACTOR && button == TAKE_COMPONENT) {
                require(queue.getItem(OUTPUT).isEmpty(), "mixture.error.output_busy");
                extractComponent();
            } else if (kind.reactionVessel() && button >= START) {
                configure(button);
            } else if (kind.reactionVessel() && button == STORE) {
                deposit();
            } else {
                require(queue.getItem(OUTPUT).isEmpty(), "mixture.error.output_busy");
                if (kind.reactionVessel()) {
                    require(kind != MixtureMachineKind.SINTERER || button != TAKE_OIL, "mixture.error.action");
                    extract(button);
                }
                else {
                    require(button == STORE, "mixture.error.action");
                    process();
                }
            }
            if (kind.reactionVessel()) {
                machine.readContents();
            }
            machine.wake();
            broadcastChanges();
            return true;
        } catch (IllegalArgumentException | ArithmeticException e) {
            player.displayClientMessage(Component.translatable(e instanceof ArithmeticException
                    ? "mixture.error.overflow" : e.getMessage()), true);
            return false;
        }
    }

    private void deposit() {
        var feed = queue.getItem(INPUT);
        boolean bucket = MixtureContainers.isFilledBucket(feed);
        var batch = bucket ? MixtureContainers.contents(feed) : MixtureItems.total(feed);
        require(batch != null, "mixture.error.no_material");
        require(!batch.form().isFluid() || feed.is(TechChemistry.FLUID_CELL.get()) || bucket, "mixture.error.tank");
        if (kind == MixtureMachineKind.SINTERER)
            require(batch.form() == MixtureBatch.Form.POWDER || batch.form() == MixtureBatch.Form.GAS, "mixture.error.sinter_feed");
        machine.store(batch, true);
        var emptied = !batch.form().isFluid() ? ItemStack.EMPTY : bucket
                ? new ItemStack(Items.BUCKET) : new ItemStack(TechChemistry.FLUID_CELL.get());
        queue.setItem(INPUT, emptied);
    }

    private static MixtureBatch ingredient(ItemStack stack) {
        return MixtureContainers.isFilledBucket(stack) ? MixtureContainers.contents(stack) : MixtureItems.batch(stack);
    }

    private void extractComponent() {
        var selector = ingredient(queue.getItem(INPUT));
        require(selector != null && selector.components().size() == 1, "mixture.error.component_sample");
        String id = selector.components().keySet().iterator().next();
        var species = TechChemistry.DATA.substance(id);
        require(species != null && species.charge() == 0, "mixture.error.component_charge");
        var form = selector.form().isFluid() ? selector.form() : MixtureBatch.Form.POWDER;
        var receiver = queue.getItem(AUX);
        boolean bucket = receiver.is(Items.BUCKET);
        if (form.isFluid()) require(fluidReceiver(receiver), "mixture.error.tank");
        else require(selector.form() == MixtureBatch.Form.POWDER, "mixture.error.powder");
        if (form.isFluid() && bucket) require(form.isLiquid(), "mixture.error.tank_phase");
        var staging = machine.vessel.copy();
        staging.settleLiquid(MixtureItems::insoluble);
        long limit = bucket ? FluidType.BUCKET_VOLUME : Long.MAX_VALUE;
        var taken = ReactionEngine.takeComponent(staging, form, id, form.isFluid() ? limit : MixtureBatch.POWDER_VOLUME);
        require(taken != null, "mixture.error.empty_component");
        var output = form.isFluid() ? fillReceiver(queue.getItem(AUX), taken) : MixtureItems.powder(taken, 1);
        machine.vessel.replaceWith(staging);
        if (form.isFluid()) queue.setItem(AUX, ItemStack.EMPTY);
        queue.setItem(OUTPUT, output);
    }

    private void extract(int button) {
        if (button == TAKE_POWDER || button == TAKE_STACK || (button == TAKE_INGOT && kind == MixtureMachineKind.SINTERER)) {
            int max = button == TAKE_POWDER ? 1 : TechChemistry.POWDER.get().getDefaultMaxStackSize();
            var taken = machine.vessel.takePowder(max);
            require(taken != null, "mixture.error.not_full_powder");
            int count = (int) (taken.volume() / MixtureBatch.POWDER_VOLUME);
            queue.setItem(OUTPUT, button == TAKE_INGOT ? MixtureItems.ingot(taken, count) : MixtureItems.powder(taken, count));
            return;
        }
        var form = switch (button) {
            case TAKE_LIQUID -> MixtureBatch.Form.LIQUID;
            case TAKE_GAS -> MixtureBatch.Form.GAS;
            case TAKE_OIL -> MixtureBatch.Form.OIL;
            default -> throw new IllegalArgumentException("mixture.error.action");
        };
        var receiver = queue.getItem(AUX);
        require(fluidReceiver(receiver), "mixture.error.tank");
        boolean bucket = receiver.is(Items.BUCKET);
        if (bucket) require(form.isLiquid(), "mixture.error.tank_phase");
        var staging = machine.vessel.copy();
        if (form == MixtureBatch.Form.LIQUID) staging.settleLiquid(MixtureItems::insoluble);
        var stored = staging.get(form);
        require(stored != null, "mixture.error.empty_phase");
        if (bucket) {
            require(stored.volume() >= FluidType.BUCKET_VOLUME, "mixture.error.bucket_volume");
            stored = staging.take(form, FluidType.BUCKET_VOLUME);
        } else {
            staging.drainFluid(form);
        }
        var output = fillReceiver(receiver, stored);
        machine.vessel.replaceWith(staging);
        queue.setItem(AUX, ItemStack.EMPTY);
        queue.setItem(OUTPUT, output);
    }

    private void process() {
        var source = queue.getItem(INPUT);
        var batch = MixtureItems.total(source);
        var secondary = queue.getItem(AUX);
        boolean consumeAux = false;
        ItemStack result;
        switch (kind) {
            case GRINDER -> {
                require(!batch.form().isFluid() && batch.form() != MixtureBatch.Form.POWDER, "mixture.error.solid");
                long units = batch.volume() / MixtureBatch.POWDER_VOLUME;
                require(units > 0 && units <= 64 && batch.volume() % MixtureBatch.POWDER_VOLUME == 0, "mixture.error.whole_powder");
                result = MixtureItems.powder(batch.asForm(MixtureBatch.Form.POWDER, batch.volume()), (int) units);
            }
            case MELTER -> {
                require(!batch.form().isFluid(), "mixture.error.solid");
                require(emptyTank(secondary), "mixture.error.tank");
                result = MixtureItems.cell(batch.asForm(MixtureBatch.Form.LIQUID, batch.volume()));
                consumeAux = true;
            }
            default -> throw new IllegalArgumentException("mixture.error.action");
        }
        queue.setItem(INPUT, ItemStack.EMPTY);
        if (consumeAux) queue.setItem(AUX, ItemStack.EMPTY);
        queue.setItem(OUTPUT, result);
    }

    private static ItemStack fillReceiver(ItemStack receiver, MixtureBatch extracted) {
        if (receiver.is(Items.BUCKET)) {
            require(extracted.form().isLiquid(), "mixture.error.tank_phase");
            require(extracted.volume() == FluidType.BUCKET_VOLUME, "mixture.error.bucket_volume");
            var filled = MixtureContainers.filledBucket(MixtureFluids.encode(extracted));
            require(!filled.isEmpty(), "mixture.error.separates");
            return filled;
        }
        var present = MixtureItems.batch(receiver);
        if (present != null) require(present.form() == extracted.form(), "mixture.error.tank_phase");
        return MixtureItems.cell(present == null ? extracted : ChemistryApi.tankResult(present.mix(extracted)));
    }

    private boolean fluidReceiver(ItemStack stack) {
        return stack.is(TechChemistry.FLUID_CELL.get()) || (kind == MixtureMachineKind.REACTOR && stack.is(Items.BUCKET));
    }

    private static boolean emptyTank(ItemStack stack) {
        return stack.is(TechChemistry.FLUID_CELL.get()) && MixtureItems.batch(stack) == null;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size() || (index >= POWDER && index < PLAYER)) return ItemStack.EMPTY;
        var slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        var item = slot.getItem();
        var original = item.copy();
        if (index < PLAYER) {
            if (!moveItemStackTo(item, PLAYER, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            if (!moveItemStackTo(item, INPUT, AUX + 1, false)) return ItemStack.EMPTY;
        }
        if (item.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, item);
        return original;
    }

    @Override public void removed(Player player) {
        super.removed(player);
        if (machine != null) clearContainer(player, queue);
    }

    private static void require(boolean condition, String key) {
        if (!condition) throw new IllegalArgumentException(key);
    }
}
