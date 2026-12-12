package tech.chemistry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** NeoForge liquid transport representation. A stack carries its ratios independently of its amount. */
public final class MixtureFluids {
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, TechChemistry.MOD_ID);
    private static final DeferredRegister<FluidType> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, TechChemistry.MOD_ID);

    private static final Codec<BigDecimal> EXACT = Codec.STRING.comapFlatMap(value -> {
        try {
            var amount = new BigDecimal(value);
            return amount.signum() > 0 && amount.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0
                    ? DataResult.success(amount.stripTrailingZeros()) : DataResult.error(() -> "Invalid liquid equivalent volume");
        } catch (NumberFormatException e) {
            return DataResult.error(() -> "Invalid liquid equivalent volume");
        }
    }, BigDecimal::toString);

    private record Basis(BigDecimal volume, int amount) {
        static Basis of(BigDecimal volume, int amount) {
            int denominator = amount;
            while (denominator % 2 == 0) denominator /= 2;
            while (denominator % 5 == 0) denominator /= 5;
            // Store terminating factors in the decimal numerator so equivalent ratios compare equally after a split.
            var decimal = volume.divide(BigDecimal.valueOf(amount / denominator));
            var coefficient = decimal.unscaledValue();
            var divisor = coefficient.gcd(BigInteger.valueOf(denominator));
            var numerator = new BigDecimal(coefficient.divide(divisor), decimal.scale()).stripTrailingZeros();
            return new Basis(numerator, denominator / divisor.intValueExact());
        }

        BigDecimal equivalent(int take) {
            var numerator = volume.multiply(BigDecimal.valueOf(take));
            try {
                return numerator.divide(BigDecimal.valueOf(amount));
            } catch (ArithmeticException nonTerminating) {
                return numerator.divide(BigDecimal.valueOf(amount), MathContext.DECIMAL128);
            }
        }
    }

    private static final Codec<Basis> BASIS_CODEC = RecordCodecBuilder.create(builder -> builder.group(
            EXACT.fieldOf("equivalent_volume").forGetter(Basis::volume),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("transport_amount").forGetter(Basis::amount)
    ).apply(builder, Basis::of));
    private static final Supplier<DataComponentType<Basis>> BASIS =
            MixtureComponent.TYPES.registerComponentType("liquid_volume_basis",
                    builder -> builder.persistent(BASIS_CODEC).networkSynchronized(ByteBufCodecs.fromCodec(BASIS_CODEC)));

    private static final Supplier<FluidType> TYPE = TYPES.register("mixture", () ->
            new FluidType(FluidType.Properties.create().canConvertToSource(false).canHydrate(false)) {
                @Override public ItemStack getBucket(FluidStack stack) { return MixtureContainers.filledBucket(stack); }

                @Override public int getTemperature(FluidStack stack) {
                    var batch = stack.get(MixtureComponent.BATCH.get());
                    if (batch != null && batch.components().keySet().stream().allMatch(LavaMixture.SOLID_BY_MELT::containsKey))
                        return (int) LavaMixture.SOLIDIFICATION_KELVIN;
                    return super.getTemperature(stack);
                }

                @Override public Component getDescription(FluidStack stack) {
                    var batch = decode(stack);
                    if (batch == null || batch.components().size() != 1) return super.getDescription(stack);
                    var id = batch.components().keySet().iterator().next();
                    var substance = TechChemistry.DATA.substance(id);
                    return Component.translatableWithFallback("material.tech_chemistry." + id,
                            substance == null ? id : substance.name());
                }
            });

    private static final Supplier<Fluid> SOURCE = FLUIDS.register("mixture",
            () -> new BaseFlowingFluid.Source(properties()));
    private static final Supplier<Fluid> FLOWING = FLUIDS.register("flowing_mixture",
            () -> new BaseFlowingFluid.Flowing(properties()));

    private MixtureFluids() {}

    private static BaseFlowingFluid.Properties properties() {
        // Liquid mixtures are container data. A vanilla world source block would lose the components.
        return new BaseFlowingFluid.Properties(TYPE, SOURCE, FLOWING).bucket(MixtureContainers::bucket);
    }

    static void register(IEventBus bus) {
        TYPES.register(bus);
        FLUIDS.register(bus);
    }

    public static Fluid carrier() { return SOURCE.get(); }
    static FluidType type() { return TYPE.get(); }

    public static boolean isCarrier(FluidStack stack) {
        return !stack.isEmpty() && (stack.is(SOURCE.get()) || stack.is(FLOWING.get()));
    }

    public static MixtureBatch decode(FluidStack stack) {
        if (stack.isEmpty()) return null;
        var form = MixtureBatch.Form.LIQUID;
        if (Fluids.WATER.isSame(stack.getFluid())) return MixtureBatch.pure(form, stack.getAmount(), "water");
        if (Fluids.LAVA.isSame(stack.getFluid())) return LavaMixture.molten(stack.getAmount());
        if (!isCarrier(stack)) return null;
        var recorded = stack.get(MixtureComponent.BATCH.get());
        var composition = recorded == null ? null : LavaMixture.expandLegacy(recorded);
        if (composition == null || !composition.form().isLiquid() || composition.exactVolume().compareTo(BigDecimal.ONE) != 0)
            return null;
        var reference = stack.get(BASIS.get());
        try {
            return reference == null ? composition.withVolume(stack.getAmount())
                    : composition.withVolume(reference.equivalent(stack.getAmount()));
        } catch (IllegalArgumentException | ArithmeticException invalidAmount) {
            return null;
        }
    }

    public static FluidStack encode(MixtureBatch batch) {
        return encode(batch, batch.exactVolume().intValueExact());
    }

    public static FluidStack encode(MixtureBatch batch, int transferAmount) {
        if (!batch.form().isLiquid() || transferAmount <= 0)
            throw new IllegalArgumentException("Fluid transport requires a positive volume of liquid.");
        var fluid = new FluidStack(carrier(), transferAmount);
        fluid.set(MixtureComponent.BATCH.get(), batch.withVolume(1));
        fluid.set(DataComponents.DYED_COLOR, new DyedItemColor(TechChemistry.DATA.baseTint(batch), false));
        if (batch.exactVolume().compareTo(BigDecimal.valueOf(transferAmount)) != 0)
            fluid.set(BASIS.get(), Basis.of(batch.exactVolume(), transferAmount));
        return fluid;
    }

    public static MixtureBatch settleInTank(MixtureBatch liquid) {
        return ChemistryApi.tankResult(liquid);
    }

    public static MixtureBatch mix(MixtureBatch first, MixtureBatch second) {
        if (!first.form().isLiquid() || !second.form().isLiquid())
            throw new IllegalArgumentException("Fluid transport only mixes liquids.");
        return ChemistryApi.tankResult(first.mix(second.withForm(first.form())));
    }

    public static int tint(FluidStack stack) {
        var color = stack.get(DataComponents.DYED_COLOR);
        return 0xFF000000 | (color == null ? 0xB0B8C2 : color.rgb());
    }
}
