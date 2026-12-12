package tech.chemistry;

import java.math.BigDecimal;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.List;
import static tech.chemistry.MixtureBatch.Form.LIQUID;
import static tech.chemistry.MixtureBatch.Form.OIL;

/** Exposes both liquid layers independently through the reactor capability. */
final class ReactorLiquidHandler implements IFluidHandler {
    static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, TechChemistry.MACHINE_ENTITY.get(),
                (machine, side) -> machine.getBlockState().getBlock() instanceof CreativeMixtureMachine block
                        && block.kind() == MixtureMachineKind.REACTOR ? new ReactorLiquidHandler(machine) : null);
    }

    private static final List<MixtureBatch.Form> LAYERS = List.of(LIQUID, OIL);
    private final MixtureMachineEntity machine;

    private ReactorLiquidHandler(MixtureMachineEntity machine) { this.machine = machine; }

    @Override public int getTanks() { return LAYERS.size(); }

    @Override public int getTankCapacity(int tank) {
        return tank >= 0 && tank < LAYERS.size() ? Integer.MAX_VALUE : 0;
    }

    @Override public boolean isFluidValid(int tank, FluidStack stack) {
        var mixture = MixtureFluids.decode(stack);
        return mixture != null && tank >= 0 && tank < LAYERS.size() && LAYERS.get(tank) == mixture.form();
    }

    @Override public FluidStack getFluidInTank(int tank) {
        if (tank < 0 || tank >= LAYERS.size()) return FluidStack.EMPTY;
        var liquid = machine.vessel.get(LAYERS.get(tank));
        if (liquid == null || liquid.volume() == 0) return FluidStack.EMPTY;
        return MixtureFluids.encode(liquid.withVolume(Math.min(liquid.volume(), Integer.MAX_VALUE)));
    }

    @Override public int fill(FluidStack incoming, FluidAction action) {
        try {
            var mixture = MixtureFluids.decode(incoming);
            if (mixture == null) return 0;
            int capacity = BigDecimal.valueOf(Integer.MAX_VALUE).subtract(machine.vessel.volume(mixture.form()))
                    .max(BigDecimal.ZERO).intValue();
            int accepted = Math.min(incoming.getAmount(), capacity);
            if (accepted <= 0) return 0;
            machine.store(mixture.withVolume(accepted), action.execute());
            if (action.execute()) machine.wake();
            return accepted;
        } catch (IllegalArgumentException | ArithmeticException rejected) {
            return 0;
        }
    }

    @Override public FluidStack drain(FluidStack requested, FluidAction action) {
        if (requested.isEmpty()) return FluidStack.EMPTY;
        for (int tank = 0; tank < LAYERS.size(); tank++) {
            if (FluidStack.isSameFluidSameComponents(requested, getFluidInTank(tank)))
                return drainLayer(tank, requested.getAmount(), action);
        }
        return FluidStack.EMPTY;
    }

    @Override public FluidStack drain(int requested, FluidAction action) {
        for (int tank = 0; tank < LAYERS.size(); tank++) {
            var result = drainLayer(tank, requested, action);
            if (!result.isEmpty()) return result;
        }
        return FluidStack.EMPTY;
    }

    private FluidStack drainLayer(int tank, int requested, FluidAction action) {
        var stored = getFluidInTank(tank);
        int amount = Math.min(requested, stored.getAmount());
        if (amount <= 0) return FluidStack.EMPTY;
        if (action.execute()) {
            machine.vessel.take(LAYERS.get(tank), amount);
            machine.readContents();
            machine.wake();
        }
        return stored.copyWithAmount(amount);
    }
}
