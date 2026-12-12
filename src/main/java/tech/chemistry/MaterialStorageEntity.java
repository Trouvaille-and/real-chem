package tech.chemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class MaterialStorageEntity extends BlockEntity {
    private record Contents(MixtureBatch batch, int tint) {}

    private static final Contents EMPTY = new Contents(null, 0xAAAAAA);
    private volatile Contents contents = EMPTY;

    MaterialStorageEntity(BlockPos pos, BlockState state) { super(TechChemistry.STORAGE_ENTITY.get(), pos, state); }
    MixtureBatch batch() { return contents.batch(); }
    int tint() { return contents.tint(); }

    void set(MixtureBatch value) {
        contents = new Contents(value, TechChemistry.DATA.tint(value));
        setChanged();
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var saved = contents;
        if (saved.batch() != null) {
            tag.put("material", MixtureComponent.CODEC.encodeStart(NbtOps.INSTANCE, saved.batch()).getOrThrow());
            tag.putInt("tint", saved.tint());
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        var batch = tag.contains("material") ? MixtureComponent.CODEC.parse(NbtOps.INSTANCE, tag.get("material"))
                .result().filter(material -> material.form() == MixtureBatch.Form.BLOCK).orElse(null) : null;
        var loaded = batch == null ? EMPTY : new Contents(batch,
                tag.contains("tint") ? tag.getInt("tint") : TechChemistry.DATA.tint(batch));
        var previous = contents;
        contents = loaded;
        if (level != null && level.isClientSide() && !previous.equals(loaded)) {
            var state = getBlockState();
            // The block update may have rebuilt the mesh before the material packet arrived.
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
