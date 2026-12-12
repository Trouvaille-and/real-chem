package tech.chemistry.compat.create.mixin;

import com.simibubi.create.foundation.fluid.SmartFluidTank;

import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tech.chemistry.compat.create.CreateMixtureTank;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.fluids.tank.FluidTankBlockEntity", remap = false)
abstract class CreateFluidTankMixin {
    @Shadow
    protected abstract void onFluidStackChanged(FluidStack stack);

    @Shadow
    public static int getCapacityMultiplier() {
        throw new AssertionError();
    }

    @Inject(method = "createInventory", at = @At("HEAD"), cancellable = true)
    private void chemistry$createMixtureTank(CallbackInfoReturnable<SmartFluidTank> result) {
        result.setReturnValue(new CreateMixtureTank(getCapacityMultiplier(), this::onFluidStackChanged));
    }
}
