package tech.chemistry;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

final class AlkaliReactivity {
    private static final Map<String, Integer> SERIES = Map.of(
            "lithium", 1, "sodium", 2, "potassium", 3, "rubidium", 4, "cesium", 5, "francium", 6);
    private static final Map<ServerLevel, ArrayDeque<Blast>> PENDING = new WeakHashMap<>();
    static final ExplosionDamageCalculator WATER_PIERCING = new ExplosionDamageCalculator() {
        @Override public java.util.Optional<Float> getBlockExplosionResistance(Explosion explosion, BlockGetter level,
                BlockPos pos, BlockState block, FluidState fluid) {
            if (!fluid.is(FluidTags.WATER)) return super.getBlockExplosionResistance(explosion, level, pos, block, fluid);
            if (block.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return java.util.Optional.empty();
            return super.getBlockExplosionResistance(explosion, level, pos, block, Fluids.EMPTY.defaultFluidState());
        }
    };

    private static void explode(ServerLevel level, double x, double y, double z, float power) {
        level.explode(null, null, WATER_PIERCING, x, y, z, power, false, Level.ExplosionInteraction.BLOCK);
    }

    private record Blast(BlockPos pos, float power) {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(AlkaliReactivity::itemTick);
        NeoForge.EVENT_BUS.addListener(AlkaliReactivity::chain);
        NeoForge.EVENT_BUS.addListener(AlkaliReactivity::tick);
    }

    static boolean canIgnite(String id) { return SERIES.getOrDefault(id, 0) > 1; }

    static float power(MixtureBatch batch) {
        if (batch == null || batch.form().isFluid()) return 0;
        double fraction = 0, strength = 0;
        for (var component : batch.components().entrySet()) {
            int rank = SERIES.getOrDefault(component.getKey(), 0);
            if (rank == 0) continue;
            fraction += component.getValue();
            strength += rank * component.getValue();
        }
        if (fraction <= .5) return 0;
        double multiplier = switch (batch.form()) {
            case NUGGET -> 1.30;
            case INGOT -> 1.20;
            case POWDER -> 1.10;
            default -> 1;
        };
        return (float) (strength * multiplier);
    }

    static boolean touchesWater(Level level, BlockPos pos) {
        for (Direction direction : Direction.values())
            if (level.getFluidState(pos.relative(direction)).is(FluidTags.WATER)) return true;
        return level.getFluidState(pos).is(FluidTags.WATER);
    }

    private static void itemTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !item.isAlive() || !item.isInWater()
                || !(item.level() instanceof ServerLevel level)) return;
        float power = power(MixtureItems.batch(item.getItem()));
        if (power <= 0) return;
        item.discard();
        explode(level, item.getX(), item.getY(), item.getZ(), power);
    }

    static void explodeBlock(ServerLevel level, BlockPos pos, float power) {
        level.removeBlock(pos, false);
        enqueue(level, pos, power);
    }

    private static void enqueue(ServerLevel level, BlockPos pos, float power) {
        PENDING.computeIfAbsent(level, ignored -> new ArrayDeque<>()).addLast(new Blast(pos.immutable(), power));
    }

    private static void chain(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var affected = event.getAffectedBlocks().iterator();
        while (affected.hasNext()) {
            var pos = affected.next();
            BlockState state = level.getBlockState(pos);
            float power = power(MetalWeathering.batch(level, pos, state));
            if (power <= 0) continue;
            affected.remove();
            explodeBlock(level, pos, power);
        }
    }

    private static void tick(ServerTickEvent.Post event) {
        for (var level : event.getServer().getAllLevels()) {
            var queue = PENDING.get(level);
            if (queue == null) continue;
            int count = Math.min(queue.size(), 64);
            for (int i = 0; i < count; i++) {
                var blast = queue.removeFirst();
                var pos = blast.pos();
                explode(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, blast.power());
            }
            if (queue.isEmpty()) PENDING.remove(level);
        }
    }
}
