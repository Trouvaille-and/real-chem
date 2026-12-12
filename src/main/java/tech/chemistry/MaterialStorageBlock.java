package tech.chemistry;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

final class MaterialStorageBlock extends MetalWeatheringBlock implements EntityBlock {
    MaterialStorageBlock(Properties properties) { super(properties, null); }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MaterialStorageEntity(pos, state);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof MaterialStorageEntity storage) {
            var batch = MixtureItems.batch(stack);
            if (batch != null && batch.form() == MixtureBatch.Form.BLOCK) {
                storage.set(batch);
                if (MetalWeathering.usesScheduledOxidation(MetalWeathering.pureElement(batch)))
                    level.scheduleTick(pos, this, 1 + level.random.nextInt(20));
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            }
        }
    }

    @Override public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        var stack = super.getCloneItemStack(level, pos, state);
        if (level.getBlockEntity(pos) instanceof MaterialStorageEntity storage && storage.batch() != null) {
            var registered = oxideItem(storage.batch());
            if (!registered.isEmpty()) return registered;
            MixtureItems.withBatch(stack, storage.batch());
            stack.set(DataComponents.DYED_COLOR, new DyedItemColor(storage.tint(), false));
        }
        return stack;
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        var drops = super.getDrops(state, builder);
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof MaterialStorageEntity storage
                && storage.batch() != null) {
            return drops.stream().map(stack -> {
                if (!stack.is(TechChemistry.MATERIAL_BLOCK_ITEM.get())) return stack;
                var registered = oxideItem(storage.batch());
                return registered.isEmpty() ? MixtureItems.withBatch(stack, storage.batch()) : registered.copyWithCount(stack.getCount());
            }).toList();
        }
        return drops;
    }

    private static ItemStack oxideItem(MixtureBatch batch) {
        if (batch.components().size() != 1 || batch.volume() != 1296) return ItemStack.EMPTY;
        return TechChemistry.OXIDATION_ITEMS.oxide(batch.components().keySet().iterator().next(), 1);
    }
}
