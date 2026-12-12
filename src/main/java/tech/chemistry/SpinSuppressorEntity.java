package tech.chemistry;

import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class SpinSuppressorEntity extends BlockEntity {
    private static final double RADIUS_SQUARED = 128 * 128;
    private static final Map<ServerPlayer, State> SENT = new WeakHashMap<>();
    private static volatile State client = new State("", Set.of());

    SpinSuppressorEntity(BlockPos pos, BlockState state) {
        super(TechChemistry.SUPPRESSOR_ENTITY.get(), pos, state);
    }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) SpinSuppressorSites.get(server).add(worldPosition);
    }

    static boolean suppressed(String dimension, double x, double y, double z) {
        var nearby = client;
        return dimension.equals(nearby.dimension()) && nearby.positions().stream()
                .anyMatch(pos -> pos.distToCenterSqr(x, y, z) <= RADIUS_SQUARED);
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(State.TYPE, State.CODEC,
                (payload, context) -> context.enqueueWork(() -> client = payload));
    }

    static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(SpinSuppressorEntity::playerTick);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) SENT.remove(player);
        });
    }

    private static void playerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % 10 != 0 && SENT.containsKey(player)) return;
        var world = player.serverLevel();
        var positions = SpinSuppressorSites.get(world).positions().stream()
                .filter(pos -> pos.distToCenterSqr(player.getX(), player.getY(), player.getZ()) <= 256 * 256)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var nearby = new State(world.dimension().location().toString(), positions);
        if (!nearby.equals(SENT.put(player, nearby))) PacketDistributor.sendToPlayer(player, nearby);
    }

    private record State(String dimension, Set<BlockPos> positions) implements CustomPacketPayload {
        static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, "spin_suppression"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
                (buffer, state) -> {
                    buffer.writeUtf(state.dimension);
                    buffer.writeVarInt(state.positions.size());
                    state.positions.forEach(buffer::writeBlockPos);
                }, buffer -> {
                    String world = buffer.readUtf();
                    int count = buffer.readVarInt();
                    if (count < 0 || count > buffer.readableBytes() / Long.BYTES)
                        throw new IllegalArgumentException("Invalid spin suppressor positions");
                    Set<BlockPos> positions = new java.util.HashSet<>();
                    for (int i = 0; i < count; i++) positions.add(buffer.readBlockPos());
                    return new State(world, Set.copyOf(positions));
                });
        @Override public Type<State> type() { return TYPE; }
    }
}
