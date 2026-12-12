package tech.chemistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

final class ElementSmoke {
    static void run(Path fixtures, String substances, String reactions) throws Exception {
        var elements = ElementCatalog.parse(Files.readString(fixtures.getParent().resolve("elements.tsv")));
        check(elements.elements().size() == 118);
        check(elements.elements().stream().filter(ElementCatalog.Element::solid).count() == 103);
        check(elements.elements().stream().filter(e -> e.phase().equals("liquid")).count() == 3);
        check(elements.elements().stream().filter(e -> e.phase().equals("gas")).count() == 12);
        check(elements.get("copper").solid() && !elements.get("mercury").solid());
        check(elements.get("radium").analogue().equals("barium"));
        check(elements.get("copernicium").phase().equals("liquid"));
        check(elements.get("oganesson").phase().equals("gas"));
        check(elements.get("lawrencium").analogue().equals("lutetium"));
        check(elements.reactionTemplateSource("uranium").equals("neodymium"));
        check(elements.get("francium").effectiveMass().equals(elements.get("cesium").effectiveMass()));
        check(elements.get("uranium").atomicNumber() == 92 && elements.get("uranium").symbol().equals("U"));
        var catalog = ChemistryCatalog.parse(elements.withFixtureSubstances(substances), reactions);
        check(catalog.substanceCount() >= 292);
        check(catalog.substance("copernicium").phase().equals("liquid"));
        check(catalog.substance("copper").color() == 0xBE7856);
        check(catalog.substance("water").color() == 0x4098E8);
        check(catalog.substance("potassium").color() == 0xA879D9);
        check(catalog.substance("cobalt").color() == 0x4169CB);
        check(elements.elements().stream().limit(86).map(ElementCatalog.Element::color).distinct().count() == 86);
        check(catalog.substance("tennessine").atoms().containsKey("Ts"));
        for (var id : catalog.substanceIds()) {
            var substance = catalog.substance(id);
            check(substance.color() != 0xFFFFFF);
            if (substance.formula().contains("[") || id.endsWith("_solution") || id.endsWith("_solute"))
                throw new AssertionError("Unexpected complex or artificial solute in base fixtures: " + id);
        }
        for (var element : elements.elements().subList(0, 18)) {
            boolean hasCompound = catalog.substanceIds().stream().map(catalog::substance)
                    .anyMatch(substance -> substance.atoms().size() > 1 && substance.atoms().containsKey(element.symbol()));
            check(hasCompound != Set.of("He", "Ne", "Ar").contains(element.symbol()));
        }
        var rules = ReactionRules.parse(catalog, elements, Files.readString(fixtures.resolve("kinetics.tsv")),
                Files.readString(fixtures.resolve("thermo.tsv")));
        var allRules = rules.candidates(catalog.substanceIds());
        var participation = new java.util.HashMap<String, Integer>();
        var inherited = new java.util.HashSet<String>();
        for (var rule : allRules) {
            var recipe = rule.recipe();
            var materials = new java.util.HashSet<>(recipe.inputs().keySet());
            materials.addAll(recipe.outputs().keySet());
            for (var material : materials) for (var symbol : catalog.substance(material).atoms().keySet())
                participation.merge(symbol, 1, Integer::sum);
            int separator = recipe.id().lastIndexOf("__");
            if (separator >= 0) inherited.add(recipe.id().substring(separator + 2));
        }
        // These elements had only coordination-complex pathways in the original fixtures.
        var formerComplexPathways = Set.of("ruthenium", "rhodium", "palladium", "osmium", "iridium", "platinum", "gold",
                "hassium", "meitnerium", "darmstadtium", "roentgenium");
        for (var element : elements.elements().subList(18, 118)) {
            if (Set.of("radon", "oganesson").contains(element.id())) {
                check(element.phase().equals("gas") && catalog.substance(element.id() + "_solution") == null);
                continue;
            }
            if (formerComplexPathways.contains(element.id())) continue;
            if (!participation.containsKey(element.symbol()))
                throw new AssertionError("Missing inorganic pathways for " + element.id());
            if (!element.analogue().equals(element.id()) && !inherited.contains(element.id()))
                throw new AssertionError("Missing inherited pathway for " + element.id());
        }
        System.out.printf("%d substances, %d base reactions, %d derived reactions, %d period-seven analogues%n",
                catalog.substanceCount(), catalog.reactionCount(), allRules.size() - catalog.reactionCount(), inherited.size());
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError("Unexpected elemental registration data");
    }
}
