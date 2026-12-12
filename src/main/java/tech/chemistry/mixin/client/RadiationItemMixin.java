package tech.chemistry.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tech.chemistry.RadiationItemRenderer;

@Mixin(ItemRenderer.class)
abstract class RadiationItemMixin {
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;hasFoil()Z"))
    private boolean chemistry$legacyGlint(ItemStack stack,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
        return !RadiationItemRenderer.legacyGlint(stack) && original.call(stack);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"))
    private void chemistry$drawRadiation(ItemStack stack, ItemDisplayContext context, boolean leftHand,
            PoseStack pose, MultiBufferSource buffers, int light, int overlay, BakedModel model, CallbackInfo ci) {
        RadiationItemRenderer.draw(stack, model, pose, buffers, light, overlay, context == ItemDisplayContext.GUI);
    }
}
