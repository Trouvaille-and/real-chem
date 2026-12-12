package tech.chemistry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ElementCatalog {
    static final String RESOURCE = "/data/tech_chemistry/elements.tsv";
    private static final String HEADER = "atomic_number\tid\tsymbol\tname_en\tname_zh\tphase\trgb\teffective_mass\tmelt_kelvin\tboil_kelvin\tdensity_g_cm3\tanalogue\tatoms";

    record Element(int atomicNumber, String id, String symbol, String english, String chinese,
                   String phase, int color, String effectiveMass, String meltingKelvin, String boilingKelvin,
                   String density, String analogue, int atoms) {
        boolean solid() { return phase.equals("solid"); }

        String formula() { return atoms == 1 ? symbol : symbol + atoms; }

        String substanceRow() {
            return String.join("\t", id, chinese, formula(), phase, "0", symbol + ":" + atoms,
                    "%06X".formatted(color), switch (id) {
                        case "hydrogen", "nitrogen", "oxygen", "argon", "helium" -> "element;hard_to_liquefy";
                        default -> "element";
                    });
        }
    }

    private final List<Element> elements;
    private final Map<String, Element> byId;

    private ElementCatalog(List<Element> rows, Map<String, Element> index) {
        elements = List.copyOf(rows);
        byId = Map.copyOf(index);
    }

    static ElementCatalog bundled() {
        try (InputStream resource = ElementCatalog.class.getResourceAsStream(RESOURCE)) {
            if (resource == null) throw new IllegalStateException("Missing " + RESOURCE);
            return parse(new String(resource.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + RESOURCE, e);
        }
    }

    static ElementCatalog parse(String text) {
        var lines = text.lines().toList();
        if (lines.size() != 119 || !lines.getFirst().equals(HEADER)) throw new IllegalArgumentException("Expected 118 ordered elements");
        List<Element> rows = new ArrayList<>();
        Map<String, Element> byId = new LinkedHashMap<>();
        var seenSymbols = new java.util.HashSet<String>();
        for (int i = 1; i <= 118; i++) {
            String[] c = lines.get(i).split("\t", -1);
            if (c.length != 13 || Integer.parseInt(c[0]) != i || !c[1].matches("[a-z]+")
                    || !c[2].matches("[A-Z][a-z]?") || !seenSymbols.add(c[2])
                    || !List.of("solid", "liquid", "gas").contains(c[5]) || !c[6].matches("[0-9A-F]{6}")
                    || !(c[12].equals("1") || c[12].equals("2")))
                throw new IllegalArgumentException("Invalid element row " + i);
            Element element = new Element(i, c[1], c[2], c[3], c[4], c[5], Integer.parseInt(c[6], 16),
                    c[7], c[8], c[9], c[10], c[11], Integer.parseInt(c[12]));
            Element donor = i >= 87 ? rows.get(i - 33) : element;
            if (!element.analogue().equals(donor.id()) || !sameProperties(element, donor))
                throw new IllegalArgumentException("Invalid property analogue for " + element.id());
            if (byId.putIfAbsent(element.id(), element) != null)
                throw new IllegalArgumentException("Duplicate element " + element.id());
            rows.add(element);
        }
        return new ElementCatalog(rows, byId);
    }

    private static boolean sameProperties(Element a, Element b) {
        return a.phase().equals(b.phase()) && a.color() == b.color() && a.atoms() == b.atoms()
                && a.effectiveMass().equals(b.effectiveMass()) && a.meltingKelvin().equals(b.meltingKelvin())
                && a.boilingKelvin().equals(b.boilingKelvin()) && a.density().equals(b.density());
    }

    List<Element> elements() { return elements; }

    Element get(String id) { return byId.get(id); }

    String reactionTemplateSource(String id) {
        var element = get(id);
        return element == null ? id : element.analogue();
    }

    String resolvedTags(String id, java.util.function.Function<String, String> fixtureTags) {
        String source = reactionTemplateSource(id);
        String tags = fixtureTags.apply(source);
        return tags == null ? "" : tags;
    }

    String withFixtureSubstances(String fixtures) {
        StringBuilder result = new StringBuilder(String.join("\n", fixtures.lines().toList())).append('\n');
        var defined = new java.util.HashSet<String>();
        fixtures.lines().skip(1).filter(line -> !line.isBlank() && !line.startsWith("#"))
                .forEach(line -> defined.add(line.split("\t", 2)[0]));
        for (var el : elements) if (!defined.contains(el.id())) result.append(el.substanceRow()).append('\n');
        return result.toString();
    }
}
