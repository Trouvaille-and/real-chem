package tech.chemistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

final class ReactionExpansionSmoke {
    static void run(Path fixtures) throws Exception {
        var elements = ElementCatalog.parse(Files.readString(fixtures.getParent().resolve("elements.tsv")));
        var base = ChemistryCatalog.parse(elements.withFixtureSubstances(read(fixtures, "substances.tsv")),
                read(fixtures, "reactions.tsv"));
        var full = TransitionChemistry.load(elements, name -> read(fixtures, name));
        check(full.catalog.substanceCount() - base.substanceCount() >= 50, "Expansion contains fewer than 50 new species");
        check(full.catalog.reactionCount() - base.reactionCount() >= 1000, "Expansion contains fewer than 1000 new reactions");
        check(full.catalog.substance("chromium_trioxide") != null, "Chromium trioxide is missing");
        for (var halogen : Set.of("chlorine", "bromine", "iodine")) {
            check(full.catalog.reactionsFor(halogen).stream().map(full.catalog::reaction)
                    .anyMatch(r -> r.inputs().containsKey("hydroxide_ion") && r.inputs().containsKey(halogen)
                            && r.outputs().keySet().stream().anyMatch(id -> id.endsWith("ate_ion") || id.endsWith("ite_ion"))),
                    "Missing alkaline disproportionation: " + halogen);
        }
        var alkaline = new MixtureVessel();
        alkaline.insert(new MixtureBatch(MixtureBatch.Form.LIQUID, 10000,
                Map.of("water", .90, "sodium_ion", .05, "hydroxide_ion", .05)));
        alkaline.insert(MixtureBatch.pure(MixtureBatch.Form.GAS, 24, "chlorine"));
        var reactor = new ReactorControl();
        reactor.constantPressure = true;
        for (int i = 0; i < 12; i++) ReactionEngine.advance(alkaline, full, reactor, 1);
        var chlorineProducts = alkaline.get(MixtureBatch.Form.LIQUID).components();
        check(chlorineProducts.containsKey("chloride_ion") && chlorineProducts.containsKey("hypochlorite_ion"),
                "Dissolved chlorine did not disproportionate into chloride and hypochlorite");

        var furnace = new MixtureVessel();
        furnace.insert(new MixtureBatch(MixtureBatch.Form.POWDER, 720,
                Map.of("iron_iii_oxide", .4, "aluminum", .6)));
        var conditions = new ReactorControl();
        conditions.temperature = 2000;
        for (int i = 0; i < 12; i++) ReactionEngine.sinter(furnace, full, conditions, 1);
        var products = furnace.get(MixtureBatch.Form.POWDER).components();
        check(products.containsKey("iron") && products.containsKey("aluminum_oxide"), "Aluminothermic oxide reduction did not run");
        System.out.printf("Transition chemistry expansion checked: %d new species, %d new reactions%n",
                full.catalog.substanceCount() - base.substanceCount(), full.catalog.reactionCount() - base.reactionCount());
    }

    private static String read(Path fixtures, String file) throws java.io.IOException {
        return Files.readString(fixtures.resolve(file));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
