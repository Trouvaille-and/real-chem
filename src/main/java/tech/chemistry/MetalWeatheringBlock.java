package tech.chemistry;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.neoforged.neoforge.common.ItemAbilities;

class MetalWeatheringBlock extends Block {
    static final IntegerProperty STAGE = IntegerProperty.create("oxidation", 0, 3);
    static final BooleanProperty BURNING = BooleanProperty.create("oxidation_fire");
    private final String element;

    MetalWeatheringBlock(Properties properties, String element) {
        super(properties);
        this.element = element;
        registerDefaultState(stateDefinition.any().setValue(STAGE, 0).setValue(BURNING, false));
    }

    String element() { return element; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STAGE, BURNING);
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (level.isClientSide()) return;
        scheduleWaterCheck(level, pos, state);
        if (MetalWeathering.usesScheduledOxidation(element))
            level.scheduleTick(pos, this, 1 + level.random.nextInt(20));
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState adjacent, LevelAccessor level,
                                                BlockPos pos, BlockPos adjacentPos) {
        if (level instanceof ServerLevel server) {
            if (adjacent.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) server.scheduleTick(pos, this, 1);
            else scheduleWaterCheck(server, pos, state);
        }
        return super.updateShape(state, direction, adjacent, level, pos, adjacentPos);
    }

    private void scheduleWaterCheck(Level level, BlockPos pos, BlockState state) {
        if (AlkaliReactivity.touchesWater(level, pos)) level.scheduleTick(pos, this, 1);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        float power = AlkaliReactivity.power(MetalWeathering.batch(level, pos, state));
        if (power > 0 && AlkaliReactivity.touchesWater(level, pos)) {
            AlkaliReactivity.explodeBlock(level, pos, power);
            return;
        }
        String metal = MetalWeathering.pureElement(MetalWeathering.batch(level, pos, state));
        if (!state.getValue(BURNING)) {
            if (MetalWeathering.usesScheduledOxidation(metal)) {
                MetalWeathering.tick(level, pos, state, random);
                level.scheduleTick(pos, this, 20);
            }
            return;
        }
        if (metal != null && level.getBlockState(pos.above()).is(net.minecraft.world.level.block.Blocks.FIRE)
                && random.nextDouble() < .35) {
            AlkaliReactivity.explodeBlock(level, pos, power);
        } else if (metal != null) MetalWeathering.advance(level, pos, state, metal, state.getValue(STAGE));
        else level.setBlockAndUpdate(pos, state.setValue(BURNING, false));
        if (MetalWeathering.usesScheduledOxidation(metal) && level.getBlockState(pos).is(this))
            level.scheduleTick(pos, this, 20);
    }

    @Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (AlkaliReactivity.touchesWater(level, pos)) level.scheduleTick(pos, this, 1);
        else if (!state.getValue(BURNING)) {
            if (MetalWeathering.usesScheduledOxidation(MetalWeathering.pureElement(MetalWeathering.batch(level, pos, state))))
                level.scheduleTick(pos, this, 20);
            else MetalWeathering.tick(level, pos, state, random);
        }
    }

    @Override public BlockState getToolModifiedState(BlockState state, UseOnContext context,
                                                     net.neoforged.neoforge.common.ItemAbility action, boolean simulate) {
        if (action == ItemAbilities.AXE_SCRAPE && state.getValue(STAGE) > 0) {
            if (this == TechChemistry.WEATHERED_IRON.get() && state.getValue(STAGE) == 1)
                return net.minecraft.world.level.block.Blocks.IRON_BLOCK.defaultBlockState();
            return state.setValue(STAGE, state.getValue(STAGE) - 1);
        }
        return super.getToolModifiedState(state, context, action, simulate);
    }

    @Override public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return MetalWeathering.stageItem(super.getCloneItemStack(level, pos, state), state);
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder context) {
        if (this == TechChemistry.WEATHERED_IRON.get() && state.getValue(STAGE) == 0)
            return List.of(new ItemStack(Items.IRON_BLOCK));
        return super.getDrops(state, context).stream().map(stack ->
                stack.is(asItem()) ? MetalWeathering.stageItem(stack, state) : stack).toList();
    }
}
