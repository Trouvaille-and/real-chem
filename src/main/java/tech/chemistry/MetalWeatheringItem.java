package tech.chemistry;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

final class MetalWeatheringItem extends BlockItem {
    private final MixtureBatch registeredBatch;

    MetalWeatheringItem(Block block, Properties properties) { this(block, properties, null); }

    MetalWeatheringItem(Block block, Properties properties, MixtureBatch batch) {
        super(block, batch == null ? properties : properties.component(MixtureComponent.BATCH.get(), batch));
        registeredBatch = batch;
    }

    @Override public void registerBlocks(java.util.Map<Block, net.minecraft.world.item.Item> map,
                                         net.minecraft.world.item.Item item) {
        if (registeredBatch == null) super.registerBlocks(map, item);
    }

    @Override public Component getName(ItemStack stack) {
        var properties = stack.get(DataComponents.BLOCK_STATE);
        Integer stage = properties == null ? null : properties.get(MetalWeatheringBlock.STAGE);
        var name = super.getName(stack);
        if (getBlock() == TechChemistry.MATERIAL_BLOCK.get()) {
            var batch = MixtureItems.batch(stack);
            if (batch != null && batch.components().size() == 1)
                name = TechChemistry.mixtureName(batch.components().keySet().iterator().next());
        }
        return stage == null || stage == 0 ? name : Component.translatable("mixture.oxidation." + stage, name);
    }
}
