package tech.chemistry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

final class ReactionRules {
    record Thermo(double h, double g, double entropy, double cp, double molarMass, Double pKa, Double ksp) {}
    record Profile(double minimumT, double minimumP, double exponent, Double equilibrium,
                   boolean reverse, double waterCapacity, Map<String, Double> catalysts, double rateMultiplier) {}
    record Rule(ChemistryCatalog.Reaction recipe, Profile profile, double deltaH, double deltaG, double deltaS,
                boolean thermoKnown, double fixedLogK) {
        Rule(ChemistryCatalog.Reaction recipe, Profile profile, double deltaH, double deltaG, double deltaS,
             boolean thermoKnown) {
            this(recipe, profile, deltaH, deltaG, deltaS, thermoKnown,
                    profile.equilibrium == null ? Double.NaN : Math.log(profile.equilibrium));
        }
        double logK(double temperature) {
            if (profile.equilibrium != null) return fixedLogK;
            if (!thermoKnown) return Double.NaN;
            return -1000 * (deltaG - (temperature - ReactorControl.ROOM) * deltaS / 1000)
                    / (ReactorControl.GAS_CONSTANT * temperature);
        }
    }
    private static final Profile DEFAULT = new Profile(273, 0, 1, null, false, 0, Map.of(), 1);
    private static final String PROFILE_HEADER = "id\tmin_kelvin\tmin_kpa\tea\tequilibrium_k\treversible\twater_capacity\tcatalysts";
    private static final String PROFILE_MULTIPLIER_HEADER = PROFILE_HEADER + "\trate_multiplier";
    private static final String THERMO_HEADER = "id\thf\tgf\ts\tcp\tmolar_mass\tpka\tksp";

    final ChemistryCatalog catalog;
    private final Map<String, Thermo> thermo;
    private final Map<String, Double> masses;
    private final Map<String, List<Rule>> index;
    final List<Rule> ambientRules;
    private final Map<String, Double> weights;

    private ReactionRules(ChemistryCatalog catalog, Map<String, Thermo> thermo, Map<String, List<Rule>> index, ElementCatalog elements) {
        this.catalog = catalog;
        Map<String, Double> atomicMass = new HashMap<>();
        if (elements != null) for (var element : elements.elements()) {
            if (!element.effectiveMass().isBlank())
                atomicMass.put(element.symbol(), Double.parseDouble(element.effectiveMass()));
        }
        Map<String, Double> derived = new HashMap<>();
        if (!atomicMass.isEmpty()) for (var id : catalog.substanceIds()) {
            var atoms = catalog.signature(id).atoms();
            if (atoms.keySet().stream().allMatch(atomicMass::containsKey)) derived.put(id,
                    atoms.entrySet().stream().mapToDouble(entry -> atomicMass.get(entry.getKey()) * entry.getValue()).sum());
        }
        derived.put("iodine_129", 129.0);
        this.masses = Map.copyOf(derived);
        this.thermo = Map.copyOf(thermo);
        this.index = Map.copyOf(index);
        ambientRules = index.values().stream().flatMap(List::stream)
                .filter(rule -> rule.recipe.scope().equals("ambient")).distinct()
                .sorted(Comparator.comparing(rule -> rule.recipe.id())).toList();
        Map<String, Double> ranked = new HashMap<>();
        index.forEach((id, recipes) -> ranked.put(id, recipes.size() + recipes.stream().mapToDouble(
                rule -> rule.recipe.scope().equals("ambient") ? 4
                        : Math.min(1, ReactorControl.ROOM / rule.profile.minimumT())).sum()));
        this.weights = Map.copyOf(ranked);
    }

    static ReactionRules parse(ChemistryCatalog catalog, String profiles, String properties) {
        return parse(catalog, null, profiles, properties);
    }

    static ReactionRules parse(ChemistryCatalog catalog, ElementCatalog elements, String profiles, String properties) {
        Map<String, Profile> configuration = new HashMap<>();
        boolean calibrated = profiles.lines().findFirst().orElse("").replaceFirst("^\\x{FEFF}", "")
                .equals(PROFILE_MULTIPLIER_HEADER);
        rows(profiles, calibrated ? PROFILE_MULTIPLIER_HEADER : PROFILE_HEADER, calibrated ? 9 : 8, c -> {
            require(catalog.reaction(c[0]) != null, "Unknown configured reaction " + c[0]);
            require(c[5].equals("true") || c[5].equals("false"), "Invalid reversible flag " + c[0]);
            Map<String, Double> catalysts = new HashMap<>();
            if (!c[7].isBlank()) for (var part : c[7].split(";")) {
                var fields = part.split(":", 2);
                require(fields.length == 2 && catalog.substance(fields[0]) != null, "Invalid catalyst " + part);
                require(catalysts.putIfAbsent(fields[0], positive(fields[1])) == null, "Duplicate catalyst " + part);
            }
            require(configuration.putIfAbsent(c[0], new Profile(positive(c[1]), nonnegative(c[2]), finite(c[3]),
                    optionalPositive(c[4]), Boolean.parseBoolean(c[5]), nonnegative(c[6]), Map.copyOf(catalysts),
                    calibrated && !c[8].isBlank() ? positive(c[8]) : 1)) == null,
                    "Duplicate profile " + c[0]);
        });
        Map<String, Thermo> thermo = new HashMap<>();
        rows(properties, THERMO_HEADER, 8, c -> {
            require(catalog.substance(c[0]) != null, "Unknown thermodynamic substance " + c[0]);
            require(thermo.putIfAbsent(c[0], new Thermo(finite(c[1]), finite(c[2]), finite(c[3]),
                    positive(c[4]), positive(c[5]), c[6].isBlank() ? null : finite(c[6]), optionalPositive(c[7]))) == null,
                    "Duplicate thermodynamic substance " + c[0]);
        });
        if (elements != null) for (var element : elements.elements()) {
            if (!element.id().equals(element.analogue())) {
                var donor = thermo.get(element.analogue());
                if (donor != null) thermo.put(element.id(), donor);
                else thermo.remove(element.id());
            }
        }
        Map<String, List<Rule>> index = new HashMap<>();
        var signatures = new HashMap<SubstanceSignature, List<String>>();
        if (elements != null) for (var id : catalog.substanceIds()) {
            var entry = catalog.signature(id);
            var signature = new SubstanceSignature(entry.phase(), entry.charge(), entry.atoms());
            signatures.computeIfAbsent(signature, unused -> new ArrayList<>()).add(id);
        }
        var aliases = elements == null ? List.<ElementCatalog.Element>of() : elements.elements().stream()
                .filter(element -> !element.analogue().equals(element.id())).toList();
        for (var id : catalog.reactionIds().stream().sorted().toList()) {
            var recipe = catalog.reaction(id);
            var profile = withSolubility(recipe, configuration.getOrDefault(id, DEFAULT), thermo);
            if (recipe.scope().equals("aqueous")) require(profile.reverse() && profile.equilibrium() != null,
                    "Aqueous equilibrium requires reversible profile and K: " + id);
            var base = build(recipe, profile, thermo);
            index(index, base);
            for (var alias : aliases) {
                var donor = elements.get(alias.analogue());
                var derivative = analogue(catalog, signatures, recipe, donor, alias);
                if (derivative == null) continue;
                var derivedProfile = inheritedProfile(catalog, signatures, profile, donor, alias);
                index(index, new Rule(derivative, derivedProfile, base.deltaH(), base.deltaG(), base.deltaS(), base.thermoKnown()));
            }
        }
        index.replaceAll((id, candidates) -> List.copyOf(candidates));
        return new ReactionRules(catalog, thermo, index, elements);
    }

    private static Profile withSolubility(ChemistryCatalog.Reaction recipe, Profile profile, Map<String, Thermo> properties) {
        if (profile.equilibrium != null || (!recipe.scope().equals("phase_transfer") && !recipe.scope().equals("aqueous")) || recipe.inputs().size() != 1) return profile;
        var property = properties.get(recipe.inputs().keySet().iterator().next());
        if (property == null) return profile;
        Double expected = property.ksp;
        if (expected == null && property.pKa != null && recipe.outputs().containsKey("hydrogen_ion"))
            expected = Math.pow(10, -property.pKa);
        if (expected == null || !Double.isFinite(expected) || expected <= 0) return profile;
        return new Profile(profile.minimumT, profile.minimumP, profile.exponent, expected, profile.reverse,
                profile.waterCapacity, profile.catalysts, profile.rateMultiplier);
    }

    private static Rule build(ChemistryCatalog.Reaction recipe, Profile profile, Map<String, Thermo> properties) {
        double h = 0, g = 0, s = 0;
        boolean known = true;
        for (var side : List.of(recipe.inputs(), recipe.outputs())) for (var term : side.entrySet()) {
            var property = properties.get(term.getKey());
            if (property == null) { known = false; continue; }
            int coefficient = side == recipe.inputs() ? -term.getValue() : term.getValue();
            h += coefficient * property.h;
            g += coefficient * property.g;
            s += coefficient * property.entropy;
        }
        return new Rule(recipe, profile, known ? h : 0, known ? g : 0, known ? s : 0, known);
    }

    private static void index(Map<String, List<Rule>> result, Rule rule) {
        var keys = new java.util.HashSet<>(rule.recipe.inputs().keySet());
        if (rule.profile.reverse) keys.addAll(rule.recipe.outputs().keySet());
        if (TransitionChemistry.generated(rule.recipe.id())) keys.removeIf(TransitionChemistry::carrier);
        for (var key : keys) result.computeIfAbsent(key, ignored -> new ArrayList<>()).add(rule);
    }

    private record SubstanceSignature(String phase, int charge, Map<String, Integer> atoms) {}

    private static ChemistryCatalog.Reaction analogue(ChemistryCatalog catalog, Map<SubstanceSignature, List<String>> signatures,
                                                       ChemistryCatalog.Reaction recipe, ElementCatalog.Element donor, ElementCatalog.Element alias) {
        boolean contains = java.util.stream.Stream.concat(recipe.inputs().keySet().stream(), recipe.outputs().keySet().stream())
                .anyMatch(id -> catalog.substance(id).atoms().containsKey(donor.symbol()));
        if (!contains) return null;
        var inputs = substitute(catalog, signatures, recipe.inputs(), donor, alias);
        var outputs = substitute(catalog, signatures, recipe.outputs(), donor, alias);
        return inputs == null || outputs == null ? null
                : new ChemistryCatalog.Reaction(recipe.id() + "__" + alias.id(), recipe.scope(), recipe.phase(),
                inputs, outputs, recipe.conditions(), recipe.rate());
    }

    private static Profile inheritedProfile(ChemistryCatalog catalog, Map<SubstanceSignature, List<String>> signatures,
                                            Profile profile, ElementCatalog.Element donor, ElementCatalog.Element alias) {
        if (profile.catalysts().isEmpty()) return profile;
        Map<String, Double> catalysts = new HashMap<>(profile.catalysts());
        profile.catalysts().forEach((id, effect) -> {
            var derived = equivalent(catalog, signatures, id, donor, alias);
            if (derived != null) catalysts.put(derived, effect);
        });
        return new Profile(profile.minimumT(), profile.minimumP(), profile.exponent(), profile.equilibrium(),
                profile.reverse(), profile.waterCapacity(), Map.copyOf(catalysts), profile.rateMultiplier());
    }

    private static Map<String, Integer> substitute(ChemistryCatalog catalog, Map<SubstanceSignature, List<String>> signatures,
                                                   Map<String, Integer> side, ElementCatalog.Element donor, ElementCatalog.Element alias) {
        Map<String, Integer> result = new TreeMap<>();
        for (var entry : side.entrySet()) {
            var match = equivalent(catalog, signatures, entry.getKey(), donor, alias);
            if (match == null) return null;
            result.merge(match, entry.getValue(), Math::addExact);
        }
        return Map.copyOf(result);
    }

    private static String equivalent(ChemistryCatalog catalog, Map<SubstanceSignature, List<String>> signatures,
                                     String id, ElementCatalog.Element donor, ElementCatalog.Element alias) {
        var substance = catalog.substance(id);
        if (!substance.atoms().containsKey(donor.symbol())) return id;
        if (id.equals(donor.id())) return alias.id();
        Map<String, Integer> atoms = new HashMap<>(substance.atoms());
        int count = atoms.remove(donor.symbol());
        if (atoms.putIfAbsent(alias.symbol(), count) != null) return null;
        var matches = signatures.getOrDefault(new SubstanceSignature(substance.phase(), substance.charge(), atoms), List.of());
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    List<Rule> candidates(Set<String> available) {
        Map<String, Rule> unique = new LinkedHashMap<>();
        available.stream().sorted(Comparator.<String>comparingDouble(id -> weights.getOrDefault(id, 0.0))
                .reversed().thenComparing(Comparator.naturalOrder()))
                .forEach(id -> index.getOrDefault(id, List.of()).forEach(rule -> unique.putIfAbsent(rule.recipe.id(), rule)));
        // Reactions compete in stable order; indexing weight does not decide the products.
        return unique.values().stream().filter(rule -> !TransitionChemistry.generated(rule.recipe.id())
                || available.containsAll(rule.recipe.inputs().keySet())).sorted(Comparator.comparingInt((Rule rule) ->
                ReactionEngine.immediate(rule) ? 0 : rule.recipe.scope().equals("phase_transfer") ? 1
                        : TransitionChemistry.generated(rule.recipe.id()) ? 3 : 2)).toList();
    }

    double cp(String id) { var value = thermo.get(id); return value == null ? 40 : value.cp(); }
    double mass(String id) {
        id = LavaMixture.SOLID_BY_MELT.getOrDefault(id, id);
        var value = thermo.get(id);
        if (value != null) return value.molarMass();
        return masses.getOrDefault(id, 50.0);
    }

    private static void rows(String text, String header, int width, Consumer<String[]> consumer) {
        var lines = text.lines().toList();
        require(!lines.isEmpty() && lines.getFirst().replaceFirst("^\\x{FEFF}", "").equals(header), "Invalid chemistry parameter header");
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank() || lines.get(i).startsWith("#")) continue;
            String[] columns = lines.get(i).split("\t", -1);
            require(columns.length == width, "Invalid chemistry parameter row " + (i + 1));
            consumer.accept(columns);
        }
    }

    private static Double optionalPositive(String value) { return value.isBlank() ? null : positive(value); }
    private static double positive(String value) { double v = finite(value); require(v > 0, "Expected positive parameter"); return v; }
    private static double nonnegative(String value) { double v = finite(value); require(v >= 0, "Expected nonnegative parameter"); return v; }
    private static double finite(String value) { double v = Double.parseDouble(value); require(Double.isFinite(v), "Expected finite parameter"); return v; }
    private static void require(boolean ok, String message) { if (!ok) throw new IllegalArgumentException(message); }
}
