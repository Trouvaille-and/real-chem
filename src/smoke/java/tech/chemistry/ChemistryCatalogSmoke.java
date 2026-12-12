package tech.chemistry;

import java.nio.file.Files;
import java.nio.file.Path;

public final class ChemistryCatalogSmoke {
    public static void main(String[] args) throws Exception {
        MixtureSmoke.run();
        VesselSmoke.run();
        Path fixtures = Path.of(args[0]);
        String substances = Files.readString(fixtures.resolve("substances.tsv"));
        String reactions = Files.readString(fixtures.resolve("reactions.tsv"));
        ElementSmoke.run(fixtures, substances, reactions);
        ReactionSmoke.run(fixtures, substances, reactions);
        ReactionExpansionSmoke.run(fixtures);
        substances = ElementCatalog.parse(Files.readString(fixtures.getParent().resolve("elements.tsv"))).withFixtureSubstances(substances);
        var base = ChemistryCatalog.parse(substances, reactions);
        check(base.substanceCount() >= 24 && base.reactionCount() >= 5);
        check(base.substance("zinc").atoms().get("Zn") == 1);
        check(base.reactionsFor("hydrogen_ion").contains("neutralization"));
        check(base.reactionsFor("water").contains("neutralization"));
        check(base.substance("sodium_chloride") == null && base.substance("potassium_chloride") == null);
        check(base.substance("silver_chloride").tags().contains("salt_precipitate"));
        check(base.substance("sodium_ion").charge() == 1 && base.substance("chloride_ion").charge() == -1);
        var next = ChemistryCatalog.parse(substances.replace("BCC5CC", "112233"), reactions);
        check(next.substance("zinc").color() == 0x112233);
        check(base.substance("zinc").color() == 0xBCC5CC);
        rejects(substances + "\n" + substances.lines().filter(x -> x.startsWith("zinc\t")).findFirst().orElseThrow(),
                reactions, "duplicate");
        rejects(substances, reactions.replace("water:1", "unknown:1"), "unknown");
        rejects(substances, reactions.replace("water:1", "water:2"), "elements");
        rejects(substances, reactions.replace("hydrogen_ion:1;chloride_ion:1", "hydrogen_ion:1;hydrogen_chloride:1"), "charge");
        System.out.println("Chemistry catalog fixture checks passed");
    }

    private static void rejects(String substances, String reactions, String expected) {
        try {
            ChemistryCatalog.parse(substances, reactions);
            throw new AssertionError("Accepted invalid fixture: " + expected);
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains(expected));
        }
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
