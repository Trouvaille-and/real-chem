package tech.chemistry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.fluids.FluidStack;

@EventBusSubscriber(modid = TechChemistry.MOD_ID, value = Dist.CLIENT)
final class ChemistryClient {
    @SubscribeEvent
    static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(TechChemistry.MACHINE_MENU.get(), MixtureMachineScreen::new);
        event.register(TechChemistry.MATERIAL_BOOK_MENU.get(), MaterialBookScreen::new);
    }

    @SubscribeEvent
    static void registerItemColors(RegisterColorHandlersEvent.Item event) {
        net.minecraft.client.color.item.ItemColor tint = (stack, layer) -> {
            if (stack.is(TechChemistry.FLUID_CELL.get()) && layer != 1) return -1;
            var saved = stack.get(DataComponents.DYED_COLOR);
            var batch = MixtureItems.batch(stack);
            if (stack.is(TechChemistry.FLUID_CELL.get()) && batch == null) return 0;
            boolean weatheredIron = stack.getItem() instanceof net.minecraft.world.item.BlockItem blockItem
                    && blockItem.getBlock() == TechChemistry.WEATHERED_IRON.get();
            int rgb = weatheredIron ? 0xFFFFFF : PaletteColors.clientTint(batch, saved == null ? 0xB0B8C2 : saved.rgb());
            var state = stack.get(DataComponents.BLOCK_STATE);
            Integer stage = state == null ? null : state.get(MetalWeatheringBlock.STAGE);
            return 0xFF000000 | (stage == null ? rgb : MetalWeathering.color(rgb, stage));
        };
        event.register(tint, TechChemistry.POWDER.get(), TechChemistry.INGOT.get(),
                TechChemistry.NUGGET.get(), TechChemistry.MATERIAL_BLOCK_ITEM.get(), TechChemistry.FLUID_CELL.get(), TechChemistry.WEATHERED_IRON_ITEM.get());
        event.register(tint, TechChemistry.ELEMENT_ITEMS.tintableItems());
        event.register(tint, TechChemistry.OXIDATION_ITEMS.tintable());
        event.register((stack, layer) -> layer == 1
                ? 0xFF000000 | PaletteColors.clientTint(MixtureItems.batch(stack), MixtureContainers.bucketTint(stack, layer) & 0xFFFFFF)
                : -1, MixtureContainers.bucket());
    }

    @SubscribeEvent
    static void registerFluidAppearance(RegisterClientExtensionsEvent event) {
        event.registerFluidType(new IClientFluidTypeExtensions() {
            @Override public ResourceLocation getStillTexture() {
                return ResourceLocation.withDefaultNamespace("block/water_still");
            }

            @Override public ResourceLocation getFlowingTexture() {
                return ResourceLocation.withDefaultNamespace("block/water_flow");
            }

            @Override public int getTintColor(FluidStack stack) {
                int stored = MixtureFluids.tint(stack);
                return 0xFF000000 | PaletteColors.clientTint(stack.get(MixtureComponent.BATCH.get()), stored & 0xFFFFFF);
            }
        }, MixtureFluids.type());
    }

    @SubscribeEvent
    static void registerBlockColors(RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, layer) -> level != null && pos != null
                && level.getBlockEntity(pos) instanceof MaterialStorageEntity material
                ? MetalWeathering.color(PaletteColors.clientTint(material.batch(), material.tint()), state.getValue(MetalWeatheringBlock.STAGE)) : 0xB0B8C2,
                TechChemistry.MATERIAL_BLOCK.get());
        for (var storage : TechChemistry.ELEMENT_ITEMS.storageBlocks())
            event.register((state, level, pos, layer) -> MetalWeathering.color(
                    PaletteColors.color(storage.id(), storage.color()), state.getValue(MetalWeatheringBlock.STAGE)), storage.block().get());
        event.register((state, level, pos, layer) -> MetalWeathering.color(0xFFFFFF,
                state.getValue(MetalWeatheringBlock.STAGE)), TechChemistry.WEATHERED_IRON.get());
    }

    static boolean wearingGoggles(Player player) {
        return player != null && player.getItemBySlot(EquipmentSlot.HEAD).is(TechChemistry.GOGGLES.get());
    }

    static Component volume(MixtureBatch.Form form, BigDecimal amount) {
        return Component.translatable("mixture.volume", Component.translatable("mixture.form." + form.name().toLowerCase(Locale.ROOT)), format(amount, 7));
    }

    static List<Component> composition(MixtureBatch batch) {
        return batch.components().entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Double>, Double>comparing(Map.Entry::getValue).reversed().thenComparing(Map.Entry::getKey))
                .<Component>map(entry -> Component.translatable("mixture.component", TechChemistry.mixtureName(entry.getKey()),
                        format(BigDecimal.valueOf(entry.getValue()).movePointRight(2), 7)))
                .toList();
    }

    private static List<Component> describe(MixtureBatch batch, int stackSize) {
        var total = batch.exactVolume().multiply(BigDecimal.valueOf(stackSize));
        List<Component> lines = new ArrayList<>();
        lines.add(volume(batch.form(), total).copy().withStyle(ChatFormatting.AQUA));
        var detail = composition(batch);
        int limit = 10;
        lines.addAll(detail.subList(0, Math.min(limit, detail.size())));
        if (detail.size() > limit)
            lines.add(Component.translatable("mixture.component.more", detail.size() - limit).withStyle(ChatFormatting.GRAY));
        return lines;
    }

    static String format(BigDecimal amount, int digits) {
        var rounded = amount.round(new MathContext(digits)).stripTrailingZeros();
        if (rounded.signum() == 0) return "0";
        int exponent = rounded.precision() - rounded.scale() - 1;
        return exponent < -3 || exponent >= 9
                ? rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString() + "E" + exponent
                : rounded.toPlainString();
    }

    @SubscribeEvent
    static void itemTooltip(ItemTooltipEvent event) {
        var batch = MixtureItems.batch(event.getItemStack());
        if (batch == null) return;
        if (wearingGoggles(event.getEntity())) event.getToolTip().addAll(describe(batch, event.getItemStack().getCount()));
    }

    @SubscribeEvent
    static void heldMaterial(RenderGuiEvent.Post event) {
        var game = Minecraft.getInstance();
        var player = game.player;
        if (!wearingGoggles(player) || game.screen != null || game.options.hideGui) return;
        var stack = player.getMainHandItem();
        if (MixtureItems.batch(stack) == null) stack = player.getOffhandItem();
        var batch = MixtureItems.batch(stack);
        if (batch == null) return;
        var graphics = event.getGuiGraphics();
        var lines = describe(batch, stack.getCount());
        int limit = Math.min(10, lines.size());
        int width = 0;
        for (int i = 0; i < limit; i++) width = Math.max(width, game.font.width(lines.get(i)));
        graphics.fill(6, 8, 16 + width, 16 + limit * 11, 0xB0141423);
        graphics.fill(6, 8, 8, 16 + limit * 11, 0xFFAA82EF);
        for (int i = 0; i < limit; i++) graphics.drawString(game.font, lines.get(i), 12, 12 + 11 * i, 0xFFFFFF);
    }
}
