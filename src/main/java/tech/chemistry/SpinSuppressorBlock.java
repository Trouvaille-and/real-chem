package tech.chemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class SpinSuppressorBlock extends Block implements EntityBlock {
    SpinSuppressorBlock(Properties properties) { super(properties); }
    @Override protected void onPlace(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                                     BlockState previous, boolean moving) {
        super.onPlace(state, level, pos, previous, moving);
        if (level instanceof net.minecraft.server.level.ServerLevel server) SpinSuppressorSites.get(server).add(pos);
    }

    @Override protected void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                                      BlockState replacement, boolean moving) {
        if (!replacement.is(this) && level instanceof net.minecraft.server.level.ServerLevel server)
            SpinSuppressorSites.get(server).remove(pos);
        super.onRemove(state, level, pos, replacement, moving);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SpinSuppressorEntity(pos, state);
    }
}
