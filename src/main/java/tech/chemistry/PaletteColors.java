package tech.chemistry;

import java.util.Map;
import java.util.function.ToIntFunction;

/** Rendering palette. Serialized mixture identity continues to use catalog colors. */
public final class PaletteColors {
    static final int UNKNOWN = 0xB0B8C2;
    private static final ClientPalette EMPTY = new ClientPalette(Map.of(), Map.of());
    private static volatile ClientPalette client = EMPTY;
    private static volatile Map<String, Integer> server = Map.of();

    private PaletteColors() {}

    private record ClientPalette(Map<String, Integer> defaults, Map<String, Integer> overrides) {
        int color(String id, int fallback) {
            return overrides.getOrDefault(id, defaults.getOrDefault(id, fallback));
        }
    }

    /** Resolves one substance for client rendering. Defaults may come from the synced catalog. */
    public static int color(String id, int fallback) {
        return client.color(id, fallback);
    }

    /** Resolves the same display blend for items, formed blocks, and liquid transport. */
    public static int clientTint(MixtureBatch batch, int fallback) {
        var palette = client;
        if (batch == null || palette == EMPTY) return fallback;
        if (batch.components().size() == 1) return palette.color(batch.components().keySet().iterator().next(), fallback);
        return MixtureColor.tint(batch, id -> palette.color(id, UNKNOWN));
    }

    static int preview(MixtureBatch batch, String target, int rgb, ToIntFunction<String> color) {
        return MixtureColor.tint(batch, id -> id.equals(target) ? rgb : color.applyAsInt(id));
    }

    static int serverColor(String id, int fallback) {
        return server.getOrDefault(id, fallback);
    }

    static void setServer(Map<String, Integer> overrides) {
        server = Map.copyOf(overrides);
    }

    static void setClient(Map<String, Integer> defaults, Map<String, Integer> overrides) {
        var next = new ClientPalette(Map.copyOf(defaults), Map.copyOf(overrides));
        if (!next.equals(client)) client = next;
    }

    static void clearClient() { client = EMPTY; }

    static Object clientSnapshot() { return client; }

    static boolean validColor(int rgb) { return rgb >= 0 && rgb <= 0xFFFFFF; }

    static int normalize(int rgb) {
        if (!validColor(rgb)) throw new IllegalArgumentException("Invalid palette color");
        return rgb == 0xFFFFFF ? 0xFEFEFE : rgb;
    }

}
