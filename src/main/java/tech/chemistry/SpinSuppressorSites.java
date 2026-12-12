package tech.chemistry;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class SpinSuppressorSites extends SavedData {
    private static final Factory<SpinSuppressorSites> FACTORY = new Factory<>(SpinSuppressorSites::new,
            SpinSuppressorSites::load);
    private final Set<BlockPos> positions = new HashSet<>();

    static SpinSuppressorSites get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "tech_chemistry_spin_suppressors");
    }

    private static SpinSuppressorSites load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new SpinSuppressorSites();
        for (long pos : tag.getLongArray("positions")) result.positions.add(BlockPos.of(pos));
        return result;
    }

    void add(BlockPos pos) { if (positions.add(pos.immutable())) setDirty(); }
    void remove(BlockPos pos) { if (positions.remove(pos)) setDirty(); }
    Set<BlockPos> positions() { return positions; }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("positions", positions.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }
}
