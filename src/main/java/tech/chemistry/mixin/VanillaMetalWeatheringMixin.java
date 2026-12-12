package tech.chemistry.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tech.chemistry.MetalWeathering;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class VanillaMetalWeatheringMixin {
    @Inject(method = "isRandomlyTicking", at = @At("HEAD"), cancellable = true)
    private void chemistry$weatheringTicks(CallbackInfoReturnable<Boolean> callback) {
        var state = (BlockState) (Object) this;
        if (MetalWeathering.vanillaTicks(state)) callback.setReturnValue(true);
    }

    @Inject(method = "randomTick", at = @At("TAIL"))
    private void chemistry$weatherVanilla(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo callback) {
        var state = (BlockState) (Object) this;
        if (MetalWeathering.vanillaTicks(state)) MetalWeathering.vanillaTick(state, level, pos, random);
    }
}
