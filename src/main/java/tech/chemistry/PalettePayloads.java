package tech.chemistry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class PalettePayloads {
    private PalettePayloads() {}

    record Update(int menuId, int choice, int rgb) implements CustomPacketPayload {
        private static final Type<Update> TYPE = new Type<>(id("palette_update"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.of(
                (b, update) -> {
                    b.writeVarInt(update.menuId());
                    b.writeVarInt(update.choice());
                    b.writeInt(update.rgb());
                }, b -> new Update(b.readVarInt(), b.readVarInt(), b.readInt()));

        @Override public Type<Update> type() { return TYPE; }
    }

    record Sync(Map<String, Integer> defaults, Map<String, Integer> overrides) implements CustomPacketPayload {
        private static final Type<Sync> TYPE = new Type<>(id("palette_sync"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (b, sync) -> {
                    writeColors(b, sync.defaults());
                    writeColors(b, sync.overrides());
                }, b -> new Sync(readColors(b), readColors(b)));

        @Override public Type<Sync> type() { return TYPE; }
    }

    record RadiationSync(Map<String, RadiationAppearance> grades) implements CustomPacketPayload {
        private static final Type<RadiationSync> TYPE = new Type<>(id("radiation_grades"));
        private static final StreamCodec<RegistryFriendlyByteBuf, RadiationSync> CODEC = StreamCodec.of(
                (buffer, packet) -> {
                    buffer.writeVarInt(packet.grades.size());
                    packet.grades.forEach((id, grade) -> {
                        buffer.writeUtf(id, PaletteData.MAX_ID);
                        buffer.writeDouble(grade.halo());
                        buffer.writeDouble(grade.noise());
                    });
                }, buffer -> {
                    int size = count(buffer);
                    Map<String, RadiationAppearance> grades = new HashMap<>();
                    for (int i = 0; i < size; i++) {
                        String id = buffer.readUtf(PaletteData.MAX_ID);
                        double halo = buffer.readDouble(), noise = buffer.readDouble();
                        if (!(halo >= 0 && halo <= 1 && noise >= 0 && noise <= 1))
                            throw new IllegalArgumentException("Invalid radiation grade");
                        grades.put(id, new RadiationAppearance(halo, noise));
                    }
                    return new RadiationSync(Map.copyOf(grades));
                });
        @Override public Type<RadiationSync> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var channel = event.registrar("1");
        channel.playToClient(RadiationSync.TYPE, RadiationSync.CODEC, (sync, context) -> context.enqueueWork(() ->
                RadiationAppearance.setCompounds(sync.grades())));
        channel.playToClient(Sync.TYPE, Sync.CODEC, (sync, context) -> context.enqueueWork(() ->
                PaletteColors.setClient(sync.defaults(), sync.overrides())));
        channel.playToServer(Update.TYPE, Update.CODEC, (update, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof PaletteMenu menu) || menu.containerId != update.menuId()) return;
            boolean saved = menu.save(player, update.choice(), update.rgb());
            if (saved) player.closeContainer();
            player.displayClientMessage(Component.translatable(saved ? "mixture.palette.saved" : "mixture.palette.rejected"), true);
        }));
    }

    static void send(ServerPlayer player, Sync palette) { PacketDistributor.sendToPlayer(player, palette); }
    static void save(int menuId, int choice, int rgb) { PacketDistributor.sendToServer(new Update(menuId, choice, rgb)); }

    static void writeChoices(RegistryFriendlyByteBuf buffer, List<PaletteMenu.Choice> choices) {
        buffer.writeVarInt(choices.size());
        choices.forEach(choice -> {
            buffer.writeUtf(choice.id(), PaletteData.MAX_ID);
            buffer.writeInt(choice.rgb());
        });
    }

    static List<PaletteMenu.Choice> readChoices(RegistryFriendlyByteBuf buffer) {
        int count = count(buffer);
        var choices = new ArrayList<PaletteMenu.Choice>(count);
        for (int i = 0; i < count; i++)
            choices.add(new PaletteMenu.Choice(buffer.readUtf(PaletteData.MAX_ID), buffer.readInt()));
        return choices;
    }

    private static void writeColors(RegistryFriendlyByteBuf buffer, Map<String, Integer> colors) {
        buffer.writeVarInt(colors.size());
        colors.forEach((id, rgb) -> {
            buffer.writeUtf(id, PaletteData.MAX_ID);
            buffer.writeInt(rgb);
        });
    }

    private static Map<String, Integer> readColors(RegistryFriendlyByteBuf buffer) {
        int count = count(buffer);
        Map<String, Integer> colors = new HashMap<>();
        for (int i = 0; i < count; i++) {
            var id = buffer.readUtf(PaletteData.MAX_ID);
            int rgb = buffer.readInt();
            if (PaletteData.validId(id) && PaletteColors.validColor(rgb)) colors.put(id, rgb);
        }
        return colors;
    }

    private static int count(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > PaletteData.MAX_COLORS) throw new IllegalArgumentException("Invalid chemical palette length");
        return count;
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, path); }
}
