package tech.chemistry;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldChemistryGameTests {
    @GameTest(template = "test_empty")
    public static void waterResistanceAndOxidationHalfLives(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var water = Blocks.WATER.defaultBlockState();
        var resistance = AlkaliReactivity.WATER_PIERCING;
        helper.assertTrue(resistance.getBlockExplosionResistance(null, level, pos, water, water.getFluidState()).isEmpty(),
                "Water should not absorb a chemical blast");
        var stone = Blocks.STONE.defaultBlockState();
        var waterFluid = water.getFluidState();
        helper.assertTrue(resistance.getBlockExplosionResistance(null, level, pos, stone, waterFluid)
                        .equals(resistance.getBlockExplosionResistance(null, level, pos, stone,
                                net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState())),
                "Water must add no resistance to the underlying solid");
        for (var entry : Map.of("cesium", 10, "lithium", 120, "barium", 600, "calcium", 900, "strontium", 900).entrySet()) {
            double survival = Math.pow(1 - MetalWeathering.scheduledChance(entry.getKey()), entry.getValue());
            helper.assertTrue(Math.abs(survival - .5) < 1e-12, "Wrong half-life for " + entry.getKey());
        }
        for (String id : java.util.List.of("copper", "zinc", "platinum", "francium")) {
            helper.assertTrue(MetalWeathering.pureElement(MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, id)) == null,
                    "Out-of-list metal can still weather: " + id);
            helper.assertTrue(TechChemistry.OXIDATION_ITEMS.weathered(id, 1, 1).isEmpty(),
                    "Out-of-list oxidation item still registered: " + id);
        }
        helper.assertTrue(Blocks.COPPER_BLOCK.defaultBlockState().isRandomlyTicking()
                        && !Blocks.OXIDIZED_COPPER.defaultBlockState().isRandomlyTicking()
                        && !Blocks.WAXED_COPPER_BLOCK.defaultBlockState().isRandomlyTicking(),
                "Unwaxed copper, its final stage, or waxed copper no longer uses its vanilla tick settings");
        for (int stage = 1; stage <= 3; stage++) {
            var stack = TechChemistry.OXIDATION_ITEMS.weathered("cesium", stage, 1);
            var state = stack.get(net.minecraft.core.component.DataComponents.BLOCK_STATE);
            helper.assertTrue(!stack.isEmpty() && state != null && state.get(MetalWeatheringBlock.STAGE) == stage,
                    "Missing registered stack for oxidation stage " + stage);
            helper.assertTrue(MixtureItems.batch(stack).components().equals(Map.of("cesium", 1.0)),
                    "Surface oxidation changed the stored metal");
        }
        var oxide = TechChemistry.OXIDATION_ITEMS.oxide("cesium_oxide", 1);
        helper.assertTrue(!oxide.isEmpty() && MixtureItems.batch(oxide).components().equals(Map.of("cesium_oxide", 1.0)),
                "Pure oxide has no registered item");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void alkaliBlastThresholdAndFormOrder(GameTestHelper helper) {
        var halfway = new MixtureBatch(MixtureBatch.Form.POWDER, 144, Map.of("sodium", .5, "iron", .5));
        var over = new MixtureBatch(MixtureBatch.Form.POWDER, 144, Map.of("sodium", .3, "potassium", .21, "iron", .49));
        helper.assertTrue(AlkaliReactivity.power(halfway) == 0 && AlkaliReactivity.power(over) > 0,
                "Threshold must be strict and count all metallic alkali components");
        float previous = 0;
        for (var form : new MixtureBatch.Form[]{MixtureBatch.Form.BLOCK, MixtureBatch.Form.POWDER,
                MixtureBatch.Form.INGOT, MixtureBatch.Form.NUGGET}) {
            float power = AlkaliReactivity.power(MixtureBatch.pure(form, 144, "francium"));
            helper.assertTrue(power > previous, "Blast strength order changed");
            if (form == MixtureBatch.Form.BLOCK) helper.assertTrue(power == 6f, "Francium block must match crystal strength");
            previous = power;
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void wetMetalBlockIsConsumed(GameTestHelper helper) {
        BlockPos relative = new BlockPos(2, 2, 2);
        BlockPos pos = helper.absolutePos(relative);
        Block metal = Block.byItem(TechChemistry.ELEMENT_ITEMS.item("lithium", MixtureBatch.Form.BLOCK));
        helper.setBlock(relative, metal);
        var wet = pos.relative(Direction.NORTH);
        helper.getLevel().setBlockAndUpdate(wet, Blocks.WATER.defaultBlockState());
        helper.succeedWhen(() -> helper.assertTrue(!helper.getLevel().getBlockState(pos).is(metal),
                "Wet alkali block stayed in the world"));
    }

    @GameTest(template = "test_empty")
    public static void droppedAlkaliReactsInWater(GameTestHelper helper) {
        var relative = new BlockPos(2, 2, 2);
        var pos = helper.absolutePos(relative);
        helper.setBlock(relative, Blocks.WATER);
        var batch = MixtureBatch.pure(MixtureBatch.Form.POWDER, 144, "lithium");
        var item = new net.minecraft.world.entity.item.ItemEntity(helper.getLevel(), pos.getX() + .5, pos.getY() + .25,
                pos.getZ() + .5, MixtureItems.powder(batch, 1));
        helper.getLevel().addFreshEntity(item);
        helper.succeedWhen(() -> helper.assertTrue(item.isRemoved(), "Wet dropped alkali metal did not react"));
    }

    @GameTest(template = "test_empty")
    public static void affectedMetalTriggersAnAdditionalExplosion(GameTestHelper helper) {
        var origin = helper.absolutePos(new BlockPos(2, 2, 2));
        var level = helper.getLevel();
        Block metal = Block.byItem(TechChemistry.ELEMENT_ITEMS.item("lithium", MixtureBatch.Form.BLOCK));
        level.setBlockAndUpdate(origin, metal.defaultBlockState());
        var explosion = new net.minecraft.world.level.Explosion(level, null, origin.getX() + .5, origin.getY() + .5,
                origin.getZ() + .5, .5f, false, net.minecraft.world.level.Explosion.BlockInteraction.DESTROY,
                java.util.List.of(origin));
        var event = new net.neoforged.neoforge.event.level.ExplosionEvent.Detonate(level, explosion,
                new java.util.ArrayList<>());
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        helper.assertTrue(!level.getBlockState(origin).is(metal) && !event.getAffectedBlocks().contains(origin),
                "Affected metal was not consumed for its own blast");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void oxideStagesAndSuppressorPlacement(GameTestHelper helper) {
        var relative = new BlockPos(2, 2, 2);
        var pos = helper.absolutePos(relative);
        var level = helper.getLevel();
        Block metal = Block.byItem(TechChemistry.ELEMENT_ITEMS.item("lanthanum", MixtureBatch.Form.BLOCK));
        helper.setBlock(relative, metal);
        for (int stage = 0; stage < 3; stage++) {
            var state = level.getBlockState(pos);
            MetalWeathering.advance(level, pos, state, "lanthanum", stage);
            var weathered = level.getBlockState(pos);
            helper.assertTrue(weathered.is(metal) && weathered.getValue(MetalWeatheringBlock.STAGE) == stage + 1,
                    "One oxidation transition changed the block material");
            var scraped = ((MetalWeatheringBlock) metal).getToolModifiedState(weathered, null, ItemAbilities.AXE_SCRAPE, true);
            helper.assertTrue(scraped != null && scraped.getValue(MetalWeatheringBlock.STAGE) == stage,
                    "Axe did not scrape back one stage");
        }
        MetalWeathering.advance(level, pos, level.getBlockState(pos), "lanthanum", 3);
        var oxide = MetalWeathering.batch(level, pos, level.getBlockState(pos));
        helper.assertTrue(oxide != null && oxide.components().equals(Map.of("lanthanum_oxide", 1.0)),
                "Fourth transition did not produce pure oxide");
        level.setBlockAndUpdate(pos, TechChemistry.SUPPRESSOR.get().defaultBlockState());
        helper.assertTrue(SpinSuppressorSites.get(level).positions().contains(pos), "Suppressor site was not registered");
        level.removeBlock(pos, false);
        helper.assertTrue(!SpinSuppressorSites.get(level).positions().contains(pos), "Removed suppressor still registered");
        helper.succeed();
    }
}
