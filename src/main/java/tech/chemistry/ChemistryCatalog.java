package tech.chemistry;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class ChemistryCatalog {
    record Substance(String id, String name, String formula, String phase,
                     int charge, Map<String, Integer> atoms, int color, String tags) {}
    record Reaction(String id, String scope, String phase, Map<String, Integer> inputs,
                    Map<String, Integer> outputs, String conditions, String rate) {}

    private static final String SUBSTANCE_HEADER = "id\tname_zh\tformula\treactor_phase\tcharge\tatom_counts\tcolor_rgb\ttags";
    private static final String REACTION_HEADER = "id\tscope\tinput_phase\treactants\tproducts\tconditions\texpected_rate";
    private static final Set<String> PHASES = Set.of("solid", "liquid", "gas");
    private static final Set<String> SCOPES = Set.of("ambient", "vessel_only", "phase_transfer", "sintering", "aqueous");
    private Map<String, MolecularPhases.Profile> phases = MolecularPhases.bundledProfiles();

    private final Map<String, MolecularPhases.Diagram> diagrams = new ConcurrentHashMap<>();

    void configurePhases(String text) {
        phases = MolecularPhases.parseProfiles(text, this);
        diagrams.clear();
    }

    MolecularPhases.Diagram diagram(String id, MolecularPhases.Profile profile) {
        return diagrams.computeIfAbsent(id, key -> MolecularPhases.diagram(key, profile));
    }

    MolecularPhases.Profile phaseProfile(String id) { return phases.get(id); }

    private final Map<String, String> substances;
    private final Map<String, String> reactions;
    private final Map<String, Set<String>> reactionIndex;
    private final Map<String, Substance> loadedSubstances = new ConcurrentHashMap<>();
    private final Map<String, Reaction> loadedReactions = new ConcurrentHashMap<>();

    private ChemistryCatalog(Map<String, String> substances, Map<String, String> reactions,
                             Map<String, Set<String>> index) {
        this.substances = Map.copyOf(substances);
        this.reactions = Map.copyOf(reactions);
        this.reactionIndex = Map.copyOf(index);
    }

    static ChemistryCatalog parse(String substanceText, String reactionText) {
        var substances = rows("substances.tsv", substanceText, SUBSTANCE_HEADER);
        var reactions = rows("reactions.tsv", reactionText, REACTION_HEADER);
        Map<String, Substance> validation = new HashMap<>();
        substances.forEach((id, line) -> validation.put(id, decodeSubstance(line)));
        Map<String, Set<String>> index = new HashMap<>();
        reactions.forEach((id, line) -> {
            var recipe = decodeReaction(line);
            require(!recipe.inputs().equals(recipe.outputs()), "reactions.tsv " + id + ": no net change");
            var left = balance(id, recipe.inputs(), validation);
            var right = balance(id, recipe.outputs(), validation);
            require(left.charge() == right.charge(), "reactions.tsv " + id + ": charge is not balanced");
            require(left.atoms().equals(right.atoms()), "reactions.tsv " + id + ": elements are not balanced");
            require(recipe.inputs().keySet().stream().anyMatch(s -> validation.get(s).phase().equals(recipe.phase())),
                    "reactions.tsv " + id + ": declared input phase is absent");
            if (recipe.scope().equals("aqueous"))
                require(recipe.phase().equals("liquid") && java.util.stream.Stream.concat(recipe.inputs().keySet().stream(),
                        recipe.outputs().keySet().stream()).allMatch(s -> validation.get(s).phase().equals("liquid")),
                        "Aqueous equilibria require liquid species");
            if (recipe.scope().equals("ambient"))
                require(recipe.phase().equals("liquid") && recipe.inputs().keySet().stream()
                        .allMatch(s -> validation.get(s).phase().equals("liquid")), "Ambient reactions require liquid inputs");
            recipe.inputs().keySet().forEach(s -> index.computeIfAbsent(s, key -> new LinkedHashSet<>()).add(id));
            recipe.outputs().keySet().forEach(s -> index.computeIfAbsent(s, key -> new LinkedHashSet<>()).add(id));
        });
        index.replaceAll((id, entries) -> Set.copyOf(entries));
        return new ChemistryCatalog(substances, reactions, index);
    }

    record Listing(String id, String name, String formula, String phase) {}

    Listing listing(String id) {
        var cells = substances.get(id).split("\t", 5);
        return new Listing(cells[0], cells[1], cells[2], cells[3]);
    }

    Substance signature(String id) { return decodeSubstance(substances.get(id)); }

    Set<String> substanceIds() { return substances.keySet(); }
    Set<String> reactionIds() { return reactions.keySet(); }

    int substanceCount() { return substances.size(); }
    int reactionCount() { return reactions.size(); }

    Substance substance(String id) {
        return substances.containsKey(id) ? loadedSubstances.computeIfAbsent(id, key -> decodeSubstance(substances.get(key))) : null;
    }

    Reaction reaction(String id) {
        return reactions.containsKey(id) ? loadedReactions.computeIfAbsent(id, key -> decodeReaction(reactions.get(key))) : null;
    }

    Set<String> reactionsFor(String id) { return reactionIndex.getOrDefault(id, Set.of()); }

    private static Map<String, String> rows(String file, String text, String header) {
        var lines = text.lines().toList();
        require(!lines.isEmpty() && stripBom(lines.getFirst()).equals(header), file + ": invalid header");
        Map<String, String> rows = new LinkedHashMap<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || line.startsWith("#")) continue;
            String id = line.split("\t", 2)[0];
            require(id.matches("[a-z0-9_]+"), file + " line " + (i + 1) + ": invalid ID " + id);
            require(rows.putIfAbsent(id, line) == null, file + " line " + (i + 1) + ": duplicate ID " + id);
        }
        require(!rows.isEmpty(), file + ": no entries");
        return rows;
    }

    private static String stripBom(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static Substance decodeSubstance(String line) {
        var c = line.split("\t", -1);
        var label = "substances.tsv " + c[0];
        require(c.length == 8, label + ": expected 8 columns");
        require(!c[1].isBlank() && !c[2].isBlank(), label + ": missing display name or formula");
        require(PHASES.contains(c[3]), label + ": invalid phase " + c[3]);
        require(c[6].matches("[0-9a-fA-F]{6}"), label + ": invalid RGB color");
        return new Substance(c[0], c[1], c[2], c[3], integer(c[4], label), terms(c[5], label),
                Integer.parseInt(c[6], 16), c[7]);
    }

    private static Reaction decodeReaction(String line) {
        var c = line.split("\t", -1);
        var label = "reactions.tsv " + c[0];
        require(c.length == 7, label + ": expected 7 columns");
        require(SCOPES.contains(c[1]), label + ": invalid scope " + c[1]);
        require(PHASES.contains(c[2]), label + ": invalid phase " + c[2]);
        require(!c[5].isBlank() && !c[6].isBlank(), label + ": missing conditions or rate");
        return new Reaction(c[0], c[1], c[2], terms(c[3], label), terms(c[4], label), c[5], c[6]);
    }

    private static Map<String, Integer> terms(String text, String label) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String term : text.split(";", -1)) {
            String[] pair = term.split(":", -1);
            require(pair.length == 2 && !pair[0].isBlank(), label + ": invalid term " + term);
            int quantity = integer(pair[1], label);
            require(quantity > 0 && result.putIfAbsent(pair[0], quantity) == null, label + ": invalid or duplicate term " + term);
        }
        return Map.copyOf(result);
    }

    private record Balance(Map<String, Long> atoms, long charge) {}

    private static Balance balance(String recipe, Map<String, Integer> terms, Map<String, Substance> substances) {
        Map<String, Long> atoms = new HashMap<>();
        long charge = 0;
        for (var entry : terms.entrySet()) {
            var substance = substances.get(entry.getKey());
            require(substance != null, "reactions.tsv " + recipe + ": unknown substance " + entry.getKey());
            long quantity = entry.getValue();
            charge = Math.addExact(charge, quantity * substance.charge());
            substance.atoms().forEach((atom, count) -> atoms.merge(atom, quantity * count, Math::addExact));
        }
        return new Balance(atoms, charge);
    }

    private static int integer(String text, String label) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + ": invalid integer " + text, e);
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
