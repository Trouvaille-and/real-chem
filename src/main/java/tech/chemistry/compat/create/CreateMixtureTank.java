package tech.chemistry.compat.create;

import java.util.function.Consumer;

import com.simibubi.create.foundation.fluid.SmartFluidTank;

import net.neoforged.neoforge.fluids.FluidStack;
import tech.chemistry.MixtureFluids;

/** The ordinary Create controller tank retains its normal capacity and update callback. */
public final class CreateMixtureTank extends SmartFluidTank {
    public CreateMixtureTank(int capacity, Consumer<FluidStack> onChanged) {
        super(capacity, onChanged);
    }

    @Override
    public int fill(FluidStack resource, FluidAction action) {
        var current = getFluid();
        if (resource.isEmpty())
            return super.fill(resource, action);

        int accepted = Math.min(getSpace(), resource.getAmount());
        if (accepted <= 0 || !isFluidValid(resource)) return 0;
        var existing = MixtureFluids.decode(current);
        var added = MixtureFluids.decode(resource.copyWithAmount(accepted));
        if (added == null || (!current.isEmpty() && existing == null)) return super.fill(resource, action);

        FluidStack destination;
        try {
            var product = existing == null ? MixtureFluids.settleInTank(added) : MixtureFluids.mix(existing, added);
            if (existing == null && product.equals(added)) return super.fill(resource, action);
            if (existing != null && FluidStack.isSameFluidSameComponents(current, resource)
                    && product.equals(existing.mix(added))) return super.fill(resource, action);
            destination = MixtureFluids.encode(product, current.getAmount() + accepted);
        } catch (IllegalArgumentException rejected) {
            // A normal liquid tank cannot retain solids or gases produced by a reaction.
            return 0;
        }
        if (action.execute()) setFluid(destination);
        return accepted;
    }
}
