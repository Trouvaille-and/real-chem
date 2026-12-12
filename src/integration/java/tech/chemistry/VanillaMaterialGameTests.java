package tech.chemistry;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VanillaMaterialGameTests {
    private record Solid(String id, MaterialBookMenu.Shape shape, Item item, int volume) {}

    private static final List<Solid> VANILLA_SOLIDS = List.of(
            new Solid("iron", MaterialBookMenu.Shape.INGOT, Items.IRON_INGOT, 144),
            new Solid("iron", MaterialBookMenu.Shape.NUGGET, Items.IRON_NUGGET, 16),
            new Solid("iron", MaterialBookMenu.Shape.BLOCK, Items.IRON_BLOCK, 1296),
            new Solid("gold", MaterialBookMenu.Shape.INGOT, Items.GOLD_INGOT, 144),
            new Solid("gold", MaterialBookMenu.Shape.NUGGET, Items.GOLD_NUGGET, 16),
            new Solid("gold", MaterialBookMenu.Shape.BLOCK, Items.GOLD_BLOCK, 1296),
            new Solid("copper", MaterialBookMenu.Shape.INGOT, Items.COPPER_INGOT, 144),
            new Solid("copper", MaterialBookMenu.Shape.BLOCK, Items.COPPER_BLOCK, 1296));

    @GameTest(template = "test_empty")
    public static void materialSamplesUseVanillaStacks(GameTestHelper helper) {
        for (var solid : VANILLA_SOLIDS) {
            var sample = MixtureItems.sample(TechChemistry.DATA.substance(solid.id()), solid.shape());
            helper.assertTrue(ItemStack.isSameItemSameComponents(sample, new ItemStack(solid.item())),
                    "Expected a plain vanilla stack for " + solid.id() + " " + solid.shape());
        }
        var copperNugget = MixtureItems.sample(TechChemistry.DATA.substance("copper"), MaterialBookMenu.Shape.NUGGET);
        helper.assertTrue(copperNugget.is(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, "copper_nugget"))),
                "Copper must retain its chemistry nugget in Minecraft 1.21.1");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void ordinaryVanillaStacksSupplyMaterial(GameTestHelper helper) {
        for (var solid : VANILLA_SOLIDS) {
            var stack = new ItemStack(solid.item(), 2);
            var form = MixtureBatch.Form.valueOf(solid.shape().name());
            var expected = MixtureBatch.pure(form, solid.volume() * 2, solid.id());
            helper.assertTrue(!stack.has(MixtureComponent.BATCH.get()), "Vanilla stack gained a chemistry component");
            helper.assertTrue(expected.equals(MixtureItems.total(stack)), "Wrong material quantity for " + solid.item());
        }
        helper.assertTrue(MixtureItems.batch(new ItemStack(Items.RAW_COPPER)) == null, "Copper ore was treated as pure copper");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void ingotProductionOnlyUsesVanillaForPureMetals(GameTestHelper helper) {
        for (var solid : VANILLA_SOLIDS) {
            if (solid.shape() != MaterialBookMenu.Shape.INGOT) continue;
            var result = MixtureItems.ingot(MixtureBatch.pure(MixtureBatch.Form.POWDER, 288, solid.id()), 2);
            helper.assertTrue(ItemStack.matches(result, new ItemStack(solid.item(), 2)),
                    "Pure powder did not yield ordinary " + solid.item());
        }
        var alloy = new MixtureBatch(MixtureBatch.Form.POWDER, 144, Map.of("iron", .999, "gold", .001));
        var output = MixtureItems.ingot(alloy, 1);
        helper.assertTrue(output.is(TechChemistry.INGOT.get())
                        && alloy.asForm(MixtureBatch.Form.INGOT, 144).equals(MixtureItems.batch(output)),
                "An impure ingot lost its composition");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void vanillaIronCanBeGroundAndSintered(GameTestHelper helper) {
        var grinderPos = new BlockPos(1, 2, 1);
        var sintererPos = new BlockPos(2, 2, 1);
        helper.setBlock(grinderPos, TechChemistry.machine(MixtureMachineKind.GRINDER));
        helper.setBlock(sintererPos, TechChemistry.machine(MixtureMachineKind.SINTERER));
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        var absolute = helper.absolutePos(grinderPos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var grinder = new MixtureMachineMenu(1, player.getInventory(), MixtureMachineKind.GRINDER,
                (MixtureMachineEntity) helper.getBlockEntity(grinderPos));
        var ironBlock = new ItemStack(Items.IRON_BLOCK);
        helper.assertTrue(grinder.getSlot(MixtureMachineMenu.INPUT).mayPlace(ironBlock), "Grinder rejects vanilla iron");
        grinder.getSlot(MixtureMachineMenu.INPUT).set(ironBlock);
        helper.assertTrue(grinder.clickMenuButton(player, MixtureMachineMenu.STORE), "Vanilla iron block did not grind");
        var powder = grinder.getSlot(MixtureMachineMenu.OUTPUT).remove(9);
        helper.assertTrue(powder.getCount() == 9, "An iron block should yield nine powder units");

        var sinterer = new MixtureMachineMenu(2, player.getInventory(), MixtureMachineKind.SINTERER,
                (MixtureMachineEntity) helper.getBlockEntity(sintererPos));
        sinterer.getSlot(MixtureMachineMenu.INPUT).set(powder);
        helper.assertTrue(sinterer.clickMenuButton(player, MixtureMachineMenu.STORE), "Sinterer rejected iron powder");
        helper.assertTrue(sinterer.clickMenuButton(player, MixtureMachineMenu.TAKE_INGOT), "Sinterer did not yield iron ingots");
        var ingots = sinterer.getSlot(MixtureMachineMenu.OUTPUT).getItem();
        helper.assertTrue(ItemStack.matches(ingots, new ItemStack(Items.IRON_INGOT, 9)),
                "Sinterer product should stack with regular ingots");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void savedLegacyMetalIdsResolveToVanilla(GameTestHelper helper) {
        for (var solid : VANILLA_SOLIDS) {
            var vanillaId = BuiltInRegistries.ITEM.getKey(solid.item());
            var legacyStack = new CompoundTag();
            legacyStack.putString("id", TechChemistry.MOD_ID + ":" + vanillaId.getPath());
            legacyStack.putInt("count", 3);
            var stack = ItemStack.parseOptional(helper.getLevel().registryAccess(), legacyStack);
            helper.assertTrue(ItemStack.matches(stack, new ItemStack(solid.item(), 3)),
                    "Old stack did not load as " + vanillaId);
            if (solid.shape() == MaterialBookMenu.Shape.BLOCK) {
                var legacyBlockId = ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, vanillaId.getPath());
                helper.assertTrue(BuiltInRegistries.BLOCK.get(legacyBlockId) == Block.byItem(solid.item()),
                        "Old placed block did not resolve to " + vanillaId);
            }
        }
        helper.succeed();
    }
}
