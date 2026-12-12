package tech.chemistry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.registries.DeferredRegister;

final class MixtureComponent {
    static final DeferredRegister.DataComponents TYPES = DeferredRegister.createDataComponents(
            net.minecraft.core.registries.Registries.DATA_COMPONENT_TYPE, TechChemistry.MOD_ID);

    private static final Codec<MixtureBatch.Form> FORM = Codec.STRING.comapFlatMap(text -> {
        try {
            return DataResult.success(MixtureBatch.Form.valueOf(text.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException | ArithmeticException e) {
            return DataResult.error(() -> "Unknown material form: " + text);
        }
    }, form -> form.name().toLowerCase(Locale.ROOT));

    private record Encoded(MixtureBatch.Form form, long volume, Map<String, Double> components,
                           Map<String, Double> legacyRemainder, String exactVolume) {}

    private static final Codec<Map<String, Double>> FRACTIONS = Codec.unboundedMap(Codec.STRING, Codec.DOUBLE);
    static final Codec<MixtureBatch> CODEC = RecordCodecBuilder.<Encoded>create(instance -> instance.group(
            FORM.fieldOf("form").forGetter(Encoded::form),
            Codec.LONG.fieldOf("volume").forGetter(Encoded::volume),
            FRACTIONS.fieldOf("components").forGetter(Encoded::components),
            FRACTIONS.optionalFieldOf("impurities", Map.of()).forGetter(Encoded::legacyRemainder),
            Codec.STRING.optionalFieldOf("exact_volume", "").forGetter(Encoded::exactVolume)
    ).apply(instance, Encoded::new)).comapFlatMap(encoded -> {
        try {
            var volume = encoded.exactVolume().isEmpty() ? BigDecimal.valueOf(encoded.volume())
                    : new BigDecimal(encoded.exactVolume());
            Map<String, Double> combined = new TreeMap<>();
            readComponents(combined, encoded.components());
            readComponents(combined, encoded.legacyRemainder());
            return DataResult.success(LavaMixture.expandLegacy(new MixtureBatch(encoded.form(), volume, combined)));
        } catch (IllegalArgumentException | ArithmeticException e) {
            return DataResult.error(e::getMessage);
        }
    }, batch -> new Encoded(batch.form(), batch.volume(), batch.components(), Map.of(),
            batch.exactVolume().scale() > 0 ? batch.exactVolume().toString() : ""));

    private static void readComponents(Map<String, Double> combined, Map<String, Double> recorded) {
        recorded.forEach((id, fraction) -> {
            if (!Double.isFinite(fraction) || fraction <= 0 || fraction > 1)
                throw new IllegalArgumentException("Invalid component: " + id);
            // Historical mineral names denote the corresponding catalog species. Unknown IDs stay as recorded.
            String catalogId = switch (id) {
                case "calcite" -> "calcium_carbonate";
                case "quartz" -> "silicon_dioxide";
                case "uraninite" -> "uranium_dioxide";
                case "chalcopyrite" -> "copper_iron_sulfide";
                default -> id;
            };
            LegacySubstances.add(combined, catalogId, fraction);
        });
    }

    static final java.util.function.Supplier<DataComponentType<MixtureBatch>> BATCH =
            TYPES.registerComponentType("batch", builder -> builder.persistent(CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(CODEC)));
}
