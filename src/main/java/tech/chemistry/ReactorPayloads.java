package tech.chemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class ReactorPayloads {
    enum Target { TEMPERATURE, PRESSURE, VOLUME, MOLES, GRAMS, SPEED, STEP_LIMIT }

    record TargetInput(int menuId, Target target, double value) implements CustomPacketPayload {
        private static final Type<TargetInput> TYPE = new Type<>(id("reactor_target"));
        private static final StreamCodec<RegistryFriendlyByteBuf, TargetInput> CODEC = StreamCodec.of(
                (b, p) -> { b.writeVarInt(p.menuId()); b.writeEnum(p.target()); b.writeDouble(p.value()); },
                b -> new TargetInput(b.readVarInt(), b.readEnum(Target.class), b.readDouble()));
        @Override public Type<TargetInput> type() { return TYPE; }
    }

    record InventoryRow(String id, String formula, MixtureBatch.Form phase, double moles, double grams, int rgb) {}
    enum ReactionState { READY, MISSING_INPUT, NO_WATER, TOO_COLD, LOW_PRESSURE, EQUILIBRIUM }
    record ReactionRow(String equation, double deltaG, double deltaH, ReactionState state, double minimumT, double minimumP) {}

    record Status(int menuId, List<InventoryRow> inventory, List<ReactionRow> reactions, double speed, double stepLimit,
                  String powderVolume, double pressure, double headspace, double kelvin)
            implements CustomPacketPayload {
        private static final Type<Status> TYPE = new Type<>(id("reactor_status"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Status> CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeVarInt(p.menuId());
                    b.writeDouble(p.speed());
                    b.writeDouble(p.stepLimit());
                    b.writeUtf(p.powderVolume());
                    b.writeDouble(p.pressure());
                    b.writeDouble(p.headspace());
                    b.writeDouble(p.kelvin());
                    b.writeVarInt(p.inventory().size());
                    for (var row : p.inventory()) {
                        b.writeUtf(row.id()); b.writeUtf(row.formula()); b.writeEnum(row.phase());
                        b.writeDouble(row.moles()); b.writeDouble(row.grams()); b.writeInt(row.rgb());
                    }
                    b.writeVarInt(p.reactions().size());
                    for (var row : p.reactions()) {
                        b.writeUtf(row.equation()); b.writeDouble(row.deltaG());
                        b.writeDouble(row.deltaH()); b.writeEnum(row.state());
                        b.writeDouble(row.minimumT()); b.writeDouble(row.minimumP());
                    }
                }, b -> {
                    int menu = b.readVarInt();
                    double speed = b.readDouble(), limit = b.readDouble();
                    String powder = b.readUtf();
                    double pressure = b.readDouble(), headspace = b.readDouble(), kelvin = b.readDouble();
                    int count = bounded(b, 1024);
                    List<InventoryRow> inventory = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) inventory.add(new InventoryRow(b.readUtf(), b.readUtf(),
                            b.readEnum(MixtureBatch.Form.class), b.readDouble(), b.readDouble(), b.readInt()));
                    count = bounded(b, 256);
                    List<ReactionRow> recipes = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) recipes.add(new ReactionRow(b.readUtf(),
                            b.readDouble(), b.readDouble(), b.readEnum(ReactionState.class), b.readDouble(), b.readDouble()));
                    return new Status(menu, inventory, recipes, speed, limit, powder, pressure, headspace, kelvin);
                });
        @Override public Type<Status> type() { return TYPE; }
    }

    private static int bounded(RegistryFriendlyByteBuf b, int max) {
        int count = b.readVarInt();
        if (count < 0 || count > max) throw new IllegalArgumentException("Invalid reactor panel data");
        return count;
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, key);
    }

    static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        var channel = event.registrar("3");
        channel.playToServer(TargetInput.TYPE, TargetInput.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof MixtureMachineMenu machine && machine.containerId == payload.menuId())
                machine.useTarget(context.player(), payload.target(), payload.value());
        }));
        channel.playToClient(Status.TYPE, Status.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof MixtureMachineMenu machine && machine.containerId == payload.menuId())
                machine.acceptStatus(payload);
        }));
    }
}
