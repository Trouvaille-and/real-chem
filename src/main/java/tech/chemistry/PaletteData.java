package tech.chemistry;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

final class PaletteData extends SavedData {
    static final int MAX_ID = 128;
    static final int MAX_COLORS = 4096;
    private static final Factory<PaletteData> FACTORY = new Factory<>(PaletteData::new, PaletteData::load);
    private final Map<String, Integer> colors = new HashMap<>();

    static PaletteData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "tech_chemistry_palette");
    }

    static PaletteData load(CompoundTag tag, HolderLookup.Provider registries) {
        var palette = new PaletteData();
        var entries = tag.getCompound("colors");
        for (String id : entries.getAllKeys()) {
            if (!validId(id) || !entries.contains(id, Tag.TAG_INT)) continue;
            int rgb = entries.getInt(id);
            if (PaletteColors.validColor(rgb)) palette.colors.put(id, PaletteColors.normalize(rgb));
            if (palette.colors.size() == MAX_COLORS) break;
        }
        return palette;
    }

    static boolean validId(String id) {
        return id.length() <= MAX_ID && id.matches("[a-z0-9_.:/-]+");
    }

    boolean store(String id, int rgb) {
        if (!validId(id) || !PaletteColors.validColor(rgb)
                || (colors.size() >= MAX_COLORS && !colors.containsKey(id))) return false;
        int normalized = PaletteColors.normalize(rgb);
        var previous = colors.put(id, normalized);
        if (previous == null || previous != normalized) setDirty();
        return true;
    }

    Map<String, Integer> colors() { return Map.copyOf(colors); }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var saved = new CompoundTag();
        colors.forEach(saved::putInt);
        tag.put("colors", saved);
        return tag;
    }
}
