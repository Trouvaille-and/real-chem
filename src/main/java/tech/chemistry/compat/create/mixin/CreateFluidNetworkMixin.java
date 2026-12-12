package tech.chemistry.compat.create.mixin;

import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import tech.chemistry.MixtureFluids;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.fluids.FluidNetwork", remap = false)
abstract class CreateFluidNetworkMixin {
    @Shadow
    FluidStack fluid;

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"))
    private FluidStack chemistry$checkExpectedFluid(IFluidHandler source, int amount, FluidAction action) {
        if (action.simulate()) return source.drain(amount, action);
        // Create can compare the fallback result after draining. A change in composition
        // must invalidate the old flow before it debits the source.
        var preview = source.drain(amount, FluidAction.SIMULATE);
        if ((MixtureFluids.isCarrier(fluid) || MixtureFluids.isCarrier(preview))
                && !FluidStack.isSameFluidSameComponents(preview, fluid))
            return FluidStack.EMPTY;
        return source.drain(amount, action);
    }
}
