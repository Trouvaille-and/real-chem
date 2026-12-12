package tech.chemistry.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import tech.chemistry.RadiationItemRenderer;

@Mixin(ItemEntityRenderer.class)
abstract class RadiationDropMixin {
    @WrapMethod(method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void chemistry$dropLocation(ItemEntity item, float rotation, float partialTick, PoseStack matrices,
                                         MultiBufferSource buffers, int light, Operation<Void> original) {
        RadiationItemRenderer.renderDrop(item, () -> original.call(item, rotation, partialTick, matrices, buffers, light));
    }
}
