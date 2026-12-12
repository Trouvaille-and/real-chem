package tech.chemistry;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SaltGameTests {
    @GameTest(template = "test_empty")
    public static void bookGrantsElectroneutralSaltPowder(GameTestHelper helper) {
        var entries = TechChemistry.DATA.bookEntries();
        helper.assertTrue(entries.stream().noneMatch(entry -> entry.charge() != 0 || entry.id().equals("silver_chloride")),
                "Normal book catalog offers ions or precipitates as independent items");
        var book = new MaterialBookMenu(1, entries, TechChemistry.DATA.bookIons());
        int nitrate = index(book.anions(), "nitrate_ion");
        int aluminum = index(book.cations(), "aluminum_ion");
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TechChemistry.MATERIAL_BOOK.get()));
        helper.assertTrue(book.clickMenuButton(player, MaterialBookMenu.saltButton(nitrate, aluminum)),
                "Book rejected an available anion and cation pair");
        var salt = player.getInventory().items.stream().filter(stack -> stack.is(TechChemistry.POWDER.get()))
                .map(MixtureItems::batch).findFirst().orElseThrow();
        helper.assertTrue(salt.equals(new MixtureBatch(MixtureBatch.Form.POWDER, 144,
                Map.of("aluminum_ion", .25, "nitrate_ion", .75))), "Aluminum nitrate powder did not contain the balanced 1:3 ionic ratio");
        helper.assertTrue(!book.clickMenuButton(player, MaterialBookMenu.saltButton(4095, 4095)),
                "Book accepted an invalid ion index");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void bookBuildsWholeMineralAndReactorDissolvesIt(GameTestHelper helper) {
        var book = new MaterialBookMenu(1, TechChemistry.DATA.bookEntries(), TechChemistry.DATA.bookIons());
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TechChemistry.MATERIAL_BOOK.get()));
        int carbonate = index(book.anions(), "carbonate_ion");
        int calcium = index(book.cations(), "calcium_ion");
        helper.assertTrue(book.clickMenuButton(player, MaterialBookMenu.saltButton(carbonate, calcium)),
                "Could not build calcium carbonate through the salt selector");
        var mineral = player.getInventory().items.stream().filter(stack -> stack.is(TechChemistry.POWDER.get()))
                .findFirst().orElseThrow();
        helper.assertTrue(MixtureItems.batch(mineral).components().equals(Map.of("calcium_carbonate", 1.0)),
                "Constructed insoluble salt did not retain its whole solid identity");

        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, TechChemistry.machine(MixtureMachineKind.REACTOR));
        var machine = (MixtureMachineEntity) helper.getBlockEntity(pos);
        var absolute = helper.absolutePos(pos);
        player.setPos(absolute.getX(), absolute.getY(), absolute.getZ());
        var reactor = new MixtureMachineMenu(2, player.getInventory(), MixtureMachineKind.REACTOR, machine);
        reactor.getSlot(MixtureMachineMenu.INPUT).set(mineral.copy());
        helper.assertTrue(reactor.clickMenuButton(player, MixtureMachineMenu.STORE), "Reactor rejected the constructed mineral");
        var dry = machine.vessel.get(MixtureBatch.Form.POWDER);
        helper.assertTrue(dry != null && dry.components().equals(Map.of("calcium_carbonate", 1.0)),
                "Dry reactor split whole calcium carbonate into ions");

        reactor.getSlot(MixtureMachineMenu.INPUT).set(MixtureItems.cell(
                MixtureBatch.pure(MixtureBatch.Form.LIQUID, 40_000, "water")));
        helper.assertTrue(reactor.clickMenuButton(player, MixtureMachineMenu.STORE), "Reactor rejected the water");
        helper.assertTrue(reactor.clickMenuButton(player, MixtureMachineMenu.START), "Reactor would not start");
        helper.succeedWhen(() -> {
            var wet = machine.vessel.get(MixtureBatch.Form.LIQUID);
            helper.assertTrue(wet != null && wet.components().containsKey("calcium_ion")
                            && wet.components().containsKey("carbonate_ion"),
                    "Whole calcium carbonate did not dissolve into aqueous ions");
        });
    }

    @GameTest(template = "test_empty")
    public static void equivalentIonMixturesHaveIdenticalComposition(GameTestHelper helper) {
        var sodiumChloride = SaltMixtures.pair("chloride_ion", -1, "sodium_ion", 1, 144);
        var potassiumFluoride = SaltMixtures.pair("fluoride_ion", -1, "potassium_ion", 1, 144);
        var sodiumFluoride = SaltMixtures.pair("fluoride_ion", -1, "sodium_ion", 1, 144);
        var potassiumChloride = SaltMixtures.pair("chloride_ion", -1, "potassium_ion", 1, 144);
        var first = sodiumChloride.mix(potassiumFluoride);
        var second = sodiumFluoride.mix(potassiumChloride);
        var direct = SaltMixtures.powder(Map.of("sodium_ion", 1, "potassium_ion", 1, "chloride_ion", 1, "fluoride_ion", 1),
                id -> TechChemistry.DATA.substance(id).charge(), 288);
        helper.assertTrue(first.equals(second) && first.equals(direct),
                "Ionic composition depends on the pairing of source salts");
        helper.assertTrue(ItemStack.isSameItemSameComponents(MixtureItems.powder(first, 2), MixtureItems.powder(second, 2)),
                "Equivalent mixtures cannot stack");
        try {
            SaltMixtures.fractions(Map.of("calcium_ion", 1, "phosphate_ion", 1),
                    id -> TechChemistry.DATA.substance(id).charge());
            helper.fail("Charged ionic ratio was accepted");
        } catch (IllegalArgumentException expected) {
            helper.succeed();
        }
    }

    private static int index(List<MaterialBookMenu.Entry> ions, String id) {
        for (int i = 0; i < ions.size(); i++) if (ions.get(i).id().equals(id)) return i;
        throw new IllegalArgumentException("Missing salt ion: " + id);
    }
}
