package tech.chemistry;

import java.util.Comparator;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class MetalWeathering {
    private static final Map<String, String> PREFERRED = Map.of("iron", "iron_iii_oxide", "cerium", "cerium_dioxide");
    private static final Map<String, Integer> FAST_HALF_LIFE_SECONDS = Map.of(
            "lithium", 120, "sodium", 65, "potassium", 40, "rubidium", 22, "cesium", 10,
            "barium", 600, "calcium", 900, "strontium", 900);
    private static final Map<String, Integer> SLOW_HALF_LIFE_SECONDS = Map.of(
            "europium", 3600, "lanthanum", 7200, "cerium", 10800, "praseodymium", 14400,
            "neodymium", 18000, "iron", 500 * 1200);

    static boolean usesScheduledOxidation(String id) {
        return id != null && FAST_HALF_LIFE_SECONDS.containsKey(id);
    }

    static double scheduledChance(String id) {
        return perSecondChance(FAST_HALF_LIFE_SECONDS.get(id));
    }

    private static double perSecondChance(int halfLifeSeconds) {
        return -Math.expm1(-Math.log(2) / halfLifeSeconds);
    }

    private static double randomTickChance(ServerLevel level, String element) {
        int speed = level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING);
        // Each random sample picks one cell from a section of 4096 blocks.
        return speed == 0 ? 0 : -4096 * Math.expm1(-Math.log(2) / (SLOW_HALF_LIFE_SECONDS.get(element) * 20.0 * speed));
    }
    private static volatile Map<String, String> oxides = Map.of();

    private MetalWeathering() {}

    static void load(ChemistryCatalog catalog) {
        oxides = selectOxides(TechChemistry.ELEMENT_TABLE, catalog);
    }

    static Map<String, String> selectOxides(ElementCatalog elements, ChemistryCatalog catalog) {
        Map<String, String> result = new java.util.HashMap<>();
        for (var element : elements.elements()) {
            if (!usesScheduledOxidation(element.id()) && !SLOW_HALF_LIFE_SECONDS.containsKey(element.id())) continue;
            String preferred = PREFERRED.getOrDefault(element.id(), element.id() + "_oxide");
            var exact = catalog.substance(preferred);
            if (exact != null && oxideOf(exact, element.symbol())) {
                result.put(element.id(), preferred);
                continue;
            }
            catalog.substanceIds().stream().map(catalog::substance).filter(s -> oxideOf(s, element.symbol()))
                    .min(Comparator.comparingInt((ChemistryCatalog.Substance s) -> s.atoms().get("O"))
                            .thenComparing(ChemistryCatalog.Substance::id))
                    .ifPresent(s -> result.put(element.id(), s.id()));
        }
        return Map.copyOf(result);
    }

    private static boolean oxideOf(ChemistryCatalog.Substance substance, String symbol) {
        return substance.phase().equals("solid") && substance.charge() == 0 && substance.atoms().size() == 2
                && substance.atoms().containsKey("O") && substance.atoms().containsKey(symbol)
                && !substance.id().contains("peroxide") && !substance.id().contains("superoxide");
    }

    static MixtureBatch batch(BlockGetter level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof MetalWeatheringBlock metal && metal.element() != null)
            return MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, metal.element());
        if (level.getBlockEntity(pos) instanceof MaterialStorageEntity storage) return storage.batch();
        return null;
    }

    static String pureElement(MixtureBatch batch) {
        if (batch == null || batch.components().size() != 1) return null;
        String id = batch.components().keySet().iterator().next();
        return oxides.containsKey(id) ? id : null;
    }

    static void tick(ServerLevel level, BlockPos pos, BlockState state, net.minecraft.util.RandomSource random) {
        String element = pureElement(batch(level, pos, state));
        if (element == null || !level.isEmptyBlock(pos.above())) return;
        double chance = usesScheduledOxidation(element) ? scheduledChance(element) : randomTickChance(level, element);
        if (random.nextDouble() >= chance) return;
        int stage = state.getValue(MetalWeatheringBlock.STAGE);
        if (AlkaliReactivity.canIgnite(element) && random.nextDouble() < .22) {
            level.setBlockAndUpdate(pos.above(), Blocks.FIRE.defaultBlockState());
            level.setBlockAndUpdate(pos, state.setValue(MetalWeatheringBlock.BURNING, true));
            level.scheduleTick(pos, state.getBlock(), 15);
            return;
        }
        advance(level, pos, state, element, stage);
    }

    static void advance(ServerLevel level, BlockPos pos, BlockState state, String element, int stage) {
        if (stage < 3) {
            level.setBlockAndUpdate(pos, state.setValue(MetalWeatheringBlock.STAGE, stage + 1)
                    .setValue(MetalWeatheringBlock.BURNING, false));
        } else finish(level, pos, element);
    }

    private static void finish(ServerLevel level, BlockPos pos, String element) {
        String oxide = oxides.get(element);
        if (oxide == null) return;
        level.setBlockAndUpdate(pos, TechChemistry.MATERIAL_BLOCK.get().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof MaterialStorageEntity storage) {
            storage.set(MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, oxide));
            var state = level.getBlockState(pos);
            level.sendBlockUpdated(pos, state, state, 3);
        }
    }

    public static boolean vanillaTicks(BlockState state) {
        return state.is(Blocks.IRON_BLOCK);
    }

    public static void vanillaTick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!level.isEmptyBlock(pos.above())) return;
        if (state.is(Blocks.IRON_BLOCK) && random.nextDouble() < randomTickChance(level, "iron"))
            level.setBlockAndUpdate(pos, TechChemistry.WEATHERED_IRON.get().defaultBlockState().setValue(MetalWeatheringBlock.STAGE, 1));
    }

    static ItemStack stageItem(ItemStack stack, BlockState state) {
        int stage = state.getValue(MetalWeatheringBlock.STAGE);
        if (stage == 0) return stack;
        if (state.getBlock() instanceof MetalWeatheringBlock metal && metal.element() != null) {
            var registered = TechChemistry.OXIDATION_ITEMS.weathered(metal.element(), stage, stack.getCount());
            if (!registered.isEmpty()) return registered;
        }
        stack.set(DataComponents.BLOCK_STATE, stageProperties(stage));
        return stack;
    }

    static BlockItemStateProperties stageProperties(int stage) {
        return new BlockItemStateProperties(Map.of("oxidation", Integer.toString(stage)));
    }

    static int color(int rgb, int stage) {
        if (stage == 0) return rgb;
        int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
        int weight = stage * 20;
        return ((red * (100 - weight) + 125 * weight) / 100) << 16
                | ((green * (100 - weight) + 80 * weight) / 100) << 8
                | (blue * (100 - weight) + 55 * weight) / 100;
    }
}
