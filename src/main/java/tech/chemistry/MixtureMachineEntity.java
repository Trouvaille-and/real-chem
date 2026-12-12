package tech.chemistry;

import java.math.BigDecimal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class MixtureMachineEntity extends BlockEntity {
    final MixtureVessel vessel = new MixtureVessel();
    final ReactorControl control = new ReactorControl();
    private long nextTick;
    private long lastTick = -1;

    MixtureMachineEntity(BlockPos pos, BlockState state) {
        super(TechChemistry.MACHINE_ENTITY.get(), pos, state);
        if (state.getBlock() instanceof CreativeMixtureMachine block && block.kind() == MixtureMachineKind.SINTERER)
            control.temperature = 1100;
    }

    void wake() {
        nextTick = 0;
        lastTick = getLevel() == null ? -1 : getLevel().getGameTime();
        setChanged();
    }

    void store(MixtureBatch batch, boolean execute) {
        var staging = vessel.copy();
        staging.insert(batch, MixtureItems::insoluble);
        if (isReactor()) ReactionEngine.solidifyLava(staging, control.temperature);
        var rules = TechChemistry.DATA.rules();
        var ambient = rules == null ? null : ReactionEngine.ambient(staging, rules);
        if (!execute) return;
        vessel.replaceWith(staging);
        if (ambient != null) {
            control.mass = ambient.mass();
            control.heatCapacity = ambient.heatCapacity();
            if (ambient.steps() > 0) {
                control.lastHeat = ambient.heat();
                control.lastInternalEnergy = ambient.heat();
                control.steps = ambient.steps();
                if (ambient.heatCapacity() > 0) control.adjustTemperature(ambient.heat() / ambient.heatCapacity());
            }
        }
    }

    private boolean isReactor() {
        return getBlockState().getBlock() instanceof CreativeMixtureMachine machine
                && machine.kind() == MixtureMachineKind.REACTOR;
    }

    void setTemperature(double kelvin) {
        if (isReactor()) ReactionEngine.solidifyLava(vessel, kelvin);
        control.temperature = kelvin;
    }

    void readContents() {
        var rules = TechChemistry.DATA.rules();
        if (rules == null) return;
        var result = ReactionEngine.measure(vessel, rules);
        control.mass = result.mass();
        control.heatCapacity = result.heatCapacity();
    }

    void tick(long now) {
        if ((!control.active && control.heat == ReactorControl.Heat.OFF) || now < nextTick) return;
        var rules = TechChemistry.DATA.rules();
        if (rules == null) return;
        // A menu change applies from this game tick onward; it cannot grant extra simulated time.
        double seconds = lastTick < 0 ? .05 : Math.min(8, (now - lastTick) / 20.0);
        if (seconds <= 0) return;
        lastTick = now;
        double previousVolume = control.gasVolume(vessel);
        double previousTemperature = control.temperature;
        control.adjustHeat(seconds);
        try {
            boolean sintering = getBlockState().getBlock() instanceof CreativeMixtureMachine block
                    && block.kind() == MixtureMachineKind.SINTERER;
            var result = sintering ? ReactionEngine.sinter(vessel, rules, control, control.active ? seconds : 0)
                    : ReactionEngine.advance(vessel, rules, control, control.active ? seconds : 0);
            control.steps = result.steps();
            control.mass = result.mass();
            control.heatCapacity = result.heatCapacity();
            double externalHeat = result.heatCapacity() * (control.temperature - previousTemperature);
            if (!sintering && result.heatCapacity() > 0) {
                control.adjustTemperature(result.heat() / result.heatCapacity());
                if (ReactionEngine.solidifyLava(vessel, control.temperature)) {
                    readContents();
                    control.steps++;
                }
            }
            control.lastHeat = externalHeat + result.heat();
            control.lastInternalEnergy = control.lastHeat - (control.constantPressure
                    ? control.targetPressure * (control.gasVolume(vessel) - previousVolume) : 0);
            nextTick = now + (control.steps > 0 || control.heat != ReactorControl.Heat.OFF ? 10 : 60);
            if (control.steps > 0 || control.temperature != previousTemperature) setChanged();
        } catch (IllegalArgumentException | ArithmeticException failure) {
            control.active = false;
            control.heat = ReactorControl.Heat.OFF;
            control.steps = -1;
            setChanged();
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("reactor", saveControl());
        for (var form : MixtureVessel.CHANNELS) {
            var phase = vessel.snapshot(form);
            if (phase == null) continue;
            var saved = new CompoundTag();
            saved.putString("exact_volume", phase.volume().toPlainString());
            saved.put("composition", MixtureComponent.CODEC.encodeStart(NbtOps.INSTANCE, phase.composition()).getOrThrow());
            tag.put(form.name(), saved);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("reactor")) loadControl(tag.getCompound("reactor"));
        vessel.clear();
        for (var form : MixtureVessel.CHANNELS) {
            if (!tag.contains(form.name())) continue;
            var saved = tag.getCompound(form.name());
            if (saved.contains("exact_volume")) {
                MixtureComponent.CODEC.parse(NbtOps.INSTANCE, saved.get("composition")).result()
                        .filter(batch -> batch.form() == form)
                        .ifPresent(batch -> vessel.restore(form, new MixtureVessel.Portion(
                                new BigDecimal(saved.getString("exact_volume")), batch.withVolume(1))));
            } else {
                MixtureComponent.CODEC.parse(NbtOps.INSTANCE, saved).result()
                        .filter(batch -> batch.form() == form).ifPresent(vessel::insert);
            }
        }
        ReactionEngine.solidifyLava(vessel, control.temperature);
    }

    private CompoundTag saveControl() {
        var tag = new CompoundTag();
        tag.putDouble("temperature", control.temperature);
        tag.putDouble("volume", control.fixedVolume);
        tag.putDouble("pressure", control.targetPressure);
        tag.putDouble("contact", control.contact);
        tag.putDouble("speed", control.rateScale);
        tag.putDouble("step_limit", control.maxFraction);
        tag.putBoolean("constant_pressure", control.constantPressure);
        tag.putBoolean("active", control.active);
        tag.putInt("heat", control.heat.ordinal());
        tag.putInt("approximation", control.approximation.ordinal());
        tag.putString("catalyst", control.catalyst);
        return tag;
    }

    private void loadControl(CompoundTag tag) {
        control.temperature = finiteClamp(tag, "temperature", ReactorControl.ROOM, 1, 5000);
        control.fixedVolume = finiteClamp(tag, "volume", 25, 1, 100000);
        control.targetPressure = finiteClamp(tag, "pressure", 101.325, .001, ReactorControl.MAX_PRESSURE);
        control.contact = finiteClamp(tag, "contact", 1, .25, 16);
        control.rateScale = finiteClamp(tag, "speed", 1, .01, 100);
        control.maxFraction = finiteClamp(tag, "step_limit", .2, .00001, 1);
        control.constantPressure = tag.getBoolean("constant_pressure");
        control.active = tag.getBoolean("active");
        control.heat = ReactorControl.Heat.values()[Math.floorMod(tag.getInt("heat"), ReactorControl.Heat.values().length)];
        control.approximation = ReactorControl.Approximation.values()[Math.floorMod(tag.getInt("approximation"), ReactorControl.Approximation.values().length)];
        control.catalyst = tag.getString("catalyst");
    }

    private static double finiteClamp(CompoundTag tag, String key, double fallback, double lower, double upper) {
        double value = tag.getDouble(key);
        return tag.contains(key) && Double.isFinite(value) ? ReactorControl.clamp(value, lower, upper) : fallback;
    }
}
