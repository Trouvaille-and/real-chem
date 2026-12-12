package tech.chemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

record MaterialBookPayload(int menuId, List<MaterialBookMenu.Entry> entries, List<MaterialBookMenu.Entry> ions) implements CustomPacketPayload {
    static final Type<MaterialBookPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, "material_book"));
    static final StreamCodec<RegistryFriendlyByteBuf, MaterialBookPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeVarInt(payload.menuId());
                writeEntries(buffer, payload.entries());
                writeEntries(buffer, payload.ions());
            }, buffer -> new MaterialBookPayload(buffer.readVarInt(), readEntries(buffer), readEntries(buffer)));

    private static void writeEntries(RegistryFriendlyByteBuf buffer, List<MaterialBookMenu.Entry> entries) {
        buffer.writeVarInt(entries.size());
        for (var entry : entries) {
            buffer.writeUtf(entry.id());
            buffer.writeUtf(entry.name());
            buffer.writeUtf(entry.formula());
            buffer.writeUtf(entry.phase());
            buffer.writeVarInt(entry.categories());
            buffer.writeVarInt(entry.charge());
        }
    }

    private static List<MaterialBookMenu.Entry> readEntries(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > 65536) throw new IllegalArgumentException("Invalid book catalog size");
        List<MaterialBookMenu.Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++)
            entries.add(new MaterialBookMenu.Entry(buffer.readUtf(), buffer.readUtf(), buffer.readUtf(), buffer.readUtf(),
                    buffer.readVarInt(), buffer.readVarInt()));
        return entries;
    }

    @Override public Type<MaterialBookPayload> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(TYPE, CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof MaterialBookMenu book && book.containerId == payload.menuId())
                book.receive(payload.entries(), payload.ions());
        }));
    }
}
