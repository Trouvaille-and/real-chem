package tech.chemistry;

import java.util.TreeMap;
import java.util.function.ToIntFunction;

final class MixtureColor {
    static int tint(MixtureBatch batch, ToIntFunction<String> color) {
        var components = new TreeMap<>(batch.components());
        double weight = 0, red = 0, green = 0, blue = 0;
        for (var entry : components.entrySet()) {
            double fraction = entry.getValue();
            int rgb = color.applyAsInt(entry.getKey());
            red += ((rgb >> 16) & 255) * fraction;
            green += ((rgb >> 8) & 255) * fraction;
            blue += (rgb & 255) * fraction;
            weight += fraction;
        }
        if (weight == 0) return 0xB0B8C2;
        return ((int) Math.round(red / weight) << 16) | ((int) Math.round(green / weight) << 8)
                | (int) Math.round(blue / weight);
    }
}
