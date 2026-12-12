package tech.chemistry;

import com.mojang.blaze3d.vertex.*;
import java.io.IOException;
import net.minecraft.Util;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

@EventBusSubscriber(modid = TechChemistry.MOD_ID, value = Dist.CLIENT)
public final class RadiationItemRenderer extends RenderType {
    private static ShaderInstance shader;
    private static net.minecraft.world.entity.item.ItemEntity currentDrop;

    public static void renderDrop(net.minecraft.world.entity.item.ItemEntity item, Runnable render) {
        var previous = currentDrop;
        currentDrop = item;
        try {
            render.run();
        } finally {
            currentDrop = previous;
        }
    }

    private static boolean suppressed() {
        net.minecraft.world.entity.Entity viewer = currentDrop;
        if (viewer == null) viewer = net.minecraft.client.Minecraft.getInstance().player;
        return viewer != null && SpinSuppressorEntity.suppressed(viewer.level().dimension().location().toString(),
                viewer.getX(), viewer.getY(), viewer.getZ());
    }
    private static final RenderType EFFECT = effect("chemistry_radiation", LEQUAL_DEPTH_TEST);
    private static final RenderType GUI_SNOW = effect("chemistry_snow_gui", NO_DEPTH_TEST);

    private static RenderType effect(String name, DepthTestStateShard depth) {
        return create(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, false,
                CompositeState.builder().setShaderState(new ShaderStateShard(() -> shader))
                        .setTextureState(BLOCK_SHEET).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
                        .setDepthTestState(depth).setLayeringState(POLYGON_OFFSET_LAYERING)
                        .createCompositeState(false));
    }

    private RadiationItemRenderer() {
        super("unused", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, false, () -> {}, () -> {});
    }

    @SubscribeEvent
    static void register(RegisterShadersEvent event) throws IOException {
        var id = ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, "radiation");
        event.registerShader(new ShaderInstance(event.getResourceProvider(), id, DefaultVertexFormat.NEW_ENTITY), loaded -> shader = loaded);
    }

    public static boolean legacyGlint(ItemStack stack) {
        return stack.has(MixtureComponent.BATCH.get()) && !stack.isEnchanted()
                && Boolean.TRUE.equals(stack.get(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
    }

    public static void draw(ItemStack stack, BakedModel model, PoseStack matrices, MultiBufferSource buffers, int light, int overlay, boolean gui) {
        if (shader == null || suppressed()) return;
        var appearance = RadiationAppearance.of(stack);
        if (appearance.halo() <= 0 && appearance.noise() <= 0) return;
        // The GUI queues item sheets in fixed buffers. Submit the source geometry before the
        // translucent effect so a later sheet flush cannot paint over a fully noisy item.
        if (buffers instanceof MultiBufferSource.BufferSource source) {
            for (var pass : model.getRenderPasses(stack, true))
                for (var type : pass.getRenderTypes(stack, true)) source.endBatch(type);
        }
        var pose = matrices.last();
        var out = buffers.getBuffer(EFFECT);
        if (appearance.halo() > 0) {
            float h = (float) appearance.halo();
            double time = (Util.getMillis() % 60000L) / 1000.0;
            float offsetX = (float) (Math.sin(time * 27) + Math.sin(time * 43) * .35) * .025f * h;
            float offsetY = (float) (Math.cos(time * 33) + Math.sin(time * 39) * .4) * .025f * h;
            float radius = .58f + .26f * h + (float) Math.sin(time * 17) * .025f * h;
            for (int i = 0; i < 4; i++) {
                float u = i == 1 || i == 2 ? 1 : 0;
                float v = i < 2 ? 0 : 1;
                out.addVertex(pose, .5f + offsetX + (2*u-1)*radius, .5f + offsetY + (2*v-1)*radius, .49f)
                        .setColor(Math.max(1, Math.round(255*h)), 0, 0, 255).setUv(u, v)
                        .setOverlay(overlay).setLight(light).setNormal(pose, 0, 0, 1);
            }
        }
        if (appearance.noise() <= 0) return;
        if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(EFFECT);
        RenderType snowType = gui ? GUI_SNOW : EFFECT;
        var snow = buffers.getBuffer(snowType);
        int frame = (int) ((Util.getMillis() / 80L) & 255);
        int intensity = Math.max(1, (int) Math.round(appearance.noise() * 255));
        var random = RandomSource.create(42);
        boolean contentsOnly = stack.is(TechChemistry.FLUID_CELL.get()) || stack.is(MixtureContainers.bucket());
        for (var pass : model.getRenderPasses(stack, true)) {
            for (int side = 0; side <= 6; side++) {
                random.setSeed(42);
                for (var quad : pass.getQuads(null, side == 6 ? null : Direction.values()[side], random)) {
                    if (contentsOnly && quad.getTintIndex() != 1) continue;
                    var vertices = quad.getVertices();
                    int stride = vertices.length / 4;
                    var normal = quad.getDirection();
                    // Send the mask UV and effect parameters directly. Item lighting must not alter them.
                    for (int index = 0; index < vertices.length; index += stride) {
                        snow.addVertex(pose, Float.intBitsToFloat(vertices[index]), Float.intBitsToFloat(vertices[index + 1]),
                                        Float.intBitsToFloat(vertices[index + 2]))
                                .setColor(0, intensity, frame, 255)
                                .setUv(Float.intBitsToFloat(vertices[index + 4]), Float.intBitsToFloat(vertices[index + 5]))
                                .setOverlay(overlay).setLight(light)
                                .setNormal(pose, normal.getStepX(), normal.getStepY(), normal.getStepZ());
                    }
                }
            }
        }
        if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(snowType);
    }
}
