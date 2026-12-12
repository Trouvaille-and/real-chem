package tech.chemistry;

import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TechChemistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RadiationAppearanceGameTests {
    @GameTest(template = "test_empty")
    public static void checksEveryElementAndCompoundDilution(GameTestHelper helper) {
        for (var e : TechChemistry.ELEMENT_TABLE.elements()) {
            int z = e.atomicNumber();
            var grade = RadiationAppearance.of(MixtureBatch.pure(MixtureBatch.Form.POWDER, 144, e.id()));
            close(helper, grade.halo(), Math.clamp((z - 91) / 12.0, 0, 1));
            close(helper, grade.noise(), Math.clamp((z - 103) / 15.0, 0, 1));
        }
        var platinum = MixtureBatch.pure(MixtureBatch.Form.POWDER, 144, "platinum");
        helper.assertTrue(MixtureItems.ingot(platinum, 1).getItem()
                == TechChemistry.ELEMENT_ITEMS.item("platinum", MixtureBatch.Form.INGOT), "Sintered platinum lost its element model");
        helper.assertTrue(MixtureItems.powder(platinum, 1).getItem()
                == TechChemistry.ELEMENT_ITEMS.item("platinum", MixtureBatch.Form.POWDER), "Ground platinum lost its element model");
        helper.assertTrue(MixtureItems.powder(MixtureBatch.pure(MixtureBatch.Form.POWDER, 144, "uranium_dioxide"), 1)
                .is(TechChemistry.POWDER.get()), "Compound should retain neutral powder texture");
        var mixed = new MixtureBatch(MixtureBatch.Form.POWDER, 144,
                Map.of("uranium_dioxide", .3, "oganesson", .1, "copper", .6));
        var grade = RadiationAppearance.of(MixtureItems.powder(mixed, 1));
        close(helper, grade.halo(), .1 + .3 / 36);
        close(helper, grade.noise(), .1);
        helper.succeed();
    }

    private static void close(GameTestHelper helper, double actual, double expected) {
        helper.assertTrue(Math.abs(actual - expected) < 1e-12, "Expected " + expected + ", got " + actual);
    }
}
