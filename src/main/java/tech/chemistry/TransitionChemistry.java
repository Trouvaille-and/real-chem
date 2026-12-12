package tech.chemistry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Compiles the inorganic reaction families once per data reload. */
final class TransitionChemistry {
    @FunctionalInterface
    interface FixtureReader {
        String read(String file) throws IOException;
    }

    private enum Medium { OXIDE, NEUTRAL, ACID, ALKALINE }

    private record Transfer(String id, Medium medium, double strength, int kelvin, int units,
                            Map<String, Integer> oxidized, Map<String, Integer> reduced) {
        boolean canPair(Transfer other) {
            if (medium == Medium.OXIDE || other.medium == Medium.OXIDE) return medium == other.medium;
            return medium == other.medium || medium == Medium.NEUTRAL || other.medium == Medium.NEUTRAL;
        }
    }

    private static final String HEADER = "id\tmedium\tstrength\tmin_kelvin\tunits\toxidized\treduced";
    private static final String PREFIX = "transfer_";

    private TransitionChemistry() {}

    static ReactionRules load(ElementCatalog elements, FixtureReader reader) throws IOException {
        var substances = elements.withFixtureSubstances(join(reader.read("substances.tsv"), reader.read("transition_substances.tsv")));
        var explicit = join(reader.read("reactions.tsv"), reader.read("transition_reactions.tsv"));
        var kinetics = join(reader.read("kinetics.tsv"), reader.read("transition_kinetics.tsv"));
        var catalog = ChemistryCatalog.parse(substances, explicit);
        var families = readTransfers(reader.read("transition_transfers.tsv"), catalog);
        var reactions = new StringBuilder(explicit);
        var profiles = new StringBuilder(kinetics);
        var equations = new HashSet<String>();
        for (var id : catalog.reactionIds()) {
            var recipe = catalog.reaction(id);
            equations.add(equationKey(net(recipe.inputs(), recipe.outputs())));
        }

        for (var acceptor : families) for (var donor : families) {
            double difference = acceptor.strength() - donor.strength();
            if (difference < .18 || !acceptor.canPair(donor)) continue;
            int shared = gcd(acceptor.units(), donor.units());
            var equation = new TreeMap<String, Integer>();
            combine(equation, acceptor, donor.units() / shared);
            combine(equation, donor, -acceptor.units() / shared);
            equation.values().removeIf(value -> value == 0);
            if (equation.size() < 3 || !equations.add(equationKey(equation))) continue;

            var lhs = side(equation, -1);
            var rhs = side(equation, 1);
            boolean dry = acceptor.medium() == Medium.OXIDE;
            if (!dry) {
                keepPresent(lhs, rhs, "water");
                if (acceptor.medium() == Medium.ACID || donor.medium() == Medium.ACID)
                    keepPresent(lhs, rhs, "hydrogen_ion");
                if (acceptor.medium() == Medium.ALKALINE || donor.medium() == Medium.ALKALINE)
                    keepPresent(lhs, rhs, "hydroxide_ion");
            }

            var phase = lhs.keySet().stream().map(id -> catalog.substance(id).phase()).min(
                    java.util.Comparator.comparingInt(value -> List.of("solid", "gas", "liquid").indexOf(value))).orElseThrow();
            String id = PREFIX + acceptor.id() + "_by_" + donor.id();
            reactions.append(id).append(dry ? "\tsintering\t" : "\tvessel_only\t").append(phase)
                    .append('\t').append(terms(lhs)).append('\t').append(terms(rhs)).append(dry
                            ? "\t烧结炉氧转移，游戏反应性顺序\t一级\n" : "\t反应釜净离子氧化还原，按介质和还原顺序筛选\t一级\n");
            int threshold = Math.max(acceptor.kelvin(), donor.kelvin());
            double equilibrium = Math.pow(10, Math.min(11, 1.5 + 9 * difference));
            profiles.append(id).append('\t').append(threshold).append("\t0\t")
                    .append(dry ? '2' : '1').append('\t').append(equilibrium).append("\tfalse\t0\t\t\n");
        }
        var expandedCatalog = ChemistryCatalog.parse(substances, reactions.toString());
        expandedCatalog.configurePhases(reader.read("phase_profiles.tsv"));
        return ReactionRules.parse(expandedCatalog, elements, profiles.toString(), reader.read("thermo.tsv"));
    }

    static boolean generated(String id) { return id.startsWith(PREFIX); }

    static boolean carrier(String id) {
        return id.equals("water") || id.equals("hydrogen_ion") || id.equals("hydroxide_ion");
    }

    private static List<Transfer> readTransfers(String source, ChemistryCatalog catalog) {
        var lines = source.lines().toList();
        if (lines.isEmpty() || !lines.getFirst().equals(HEADER)) throw new IllegalArgumentException("Invalid transfer table header");
        var entries = new ArrayList<Transfer>();
        var ids = new HashSet<String>();
        for (var line : lines.subList(1, lines.size())) {
            if (line.isBlank() || line.startsWith("#")) continue;
            var fields = line.split("\t", -1);
            if (fields.length != 7 || !fields[0].matches("[a-z0-9_]+") || !ids.add(fields[0]))
                throw new IllegalArgumentException("Invalid or duplicate transfer entry: " + line);
            var transfer = new Transfer(fields[0], Medium.valueOf(fields[1]), Double.parseDouble(fields[2]),
                    Integer.parseInt(fields[3]), Integer.parseInt(fields[4]), parseSide(fields[5]), parseSide(fields[6]));
            validate(transfer, catalog);
            entries.add(transfer);
        }
        return List.copyOf(entries);
    }

    private static void validate(Transfer transfer, ChemistryCatalog catalog) {
        if (!Double.isFinite(transfer.strength()) || transfer.units() <= 0 || transfer.kelvin() < 273)
            throw new IllegalArgumentException("Invalid transfer parameters: " + transfer.id());
        var composition = new HashMap<String, Integer>();
        for (var term : net(transfer.oxidized(), transfer.reduced()).entrySet()) {
            var substance = catalog.substance(term.getKey());
            if (substance == null) throw new IllegalArgumentException("Unknown transfer material: " + term.getKey());
            int count = term.getValue();
            substance.atoms().forEach((atom, amount) -> composition.merge(atom, Math.multiplyExact(amount, count), Math::addExact));
            composition.merge("charge", Math.multiplyExact(substance.charge(), count), Math::addExact);
            if (transfer.medium() == Medium.OXIDE && !substance.phase().equals("solid"))
                throw new IllegalArgumentException("Oxygen transfer requires solids: " + transfer.id());
        }
        composition.values().removeIf(value -> value == 0);
        var expected = transfer.medium() == Medium.OXIDE ? Map.of("O", -transfer.units()) : Map.of("charge", -transfer.units());
        if (!composition.equals(expected)) throw new IllegalArgumentException("Unbalanced transfer " + transfer.id() + ": " + composition);
    }

    private static Map<String, Integer> parseSide(String text) {
        var side = new TreeMap<String, Integer>();
        for (var term : text.split(";")) {
            var fields = term.split(":", -1);
            if (fields.length != 2 || !fields[0].matches("[a-z0-9_]+"))
                throw new IllegalArgumentException("Invalid transfer term: " + term);
            int count = Integer.parseInt(fields[1]);
            if (count <= 0 || side.putIfAbsent(fields[0], count) != null)
                throw new IllegalArgumentException("Invalid transfer coefficient: " + term);
        }
        return side;
    }

    static String join(String first, String second) {
        String header = first.lines().findFirst().orElseThrow().replace("\uFEFF", "");
        if (!header.equals(second.lines().findFirst().orElse("").replace("\uFEFF", "")))
            throw new IllegalArgumentException("Mismatched chemistry table header: " + header);
        return first.replaceFirst("[\r\n]+$", "") + "\n" + second.lines().skip(1).collect(Collectors.joining("\n")) + "\n";
    }

    private static void keepPresent(Map<String, Integer> lhs, Map<String, Integer> rhs, String id) {
        if (lhs.containsKey(id)) return;
        lhs.put(id, 1);
        rhs.merge(id, 1, Integer::sum);
    }

    private static void combine(Map<String, Integer> equation, Transfer transfer, int scale) {
        transfer.reduced().forEach((id, count) -> equation.merge(id, Math.multiplyExact(scale, count), Math::addExact));
        transfer.oxidized().forEach((id, count) -> equation.merge(id, Math.multiplyExact(-scale, count), Math::addExact));
    }

    private static Map<String, Integer> net(Map<String, Integer> lhs, Map<String, Integer> rhs) {
        var result = new TreeMap<>(rhs);
        lhs.forEach((id, coefficient) -> result.merge(id, -coefficient, Integer::sum));
        result.values().removeIf(value -> value == 0);
        return result;
    }

    private static Map<String, Integer> side(Map<String, Integer> equation, int direction) {
        int divisor = equation.values().stream().mapToInt(Math::abs).reduce(0, TransitionChemistry::gcd);
        var result = new TreeMap<String, Integer>();
        equation.forEach((id, count) -> {
            if (Integer.signum(count) == direction) result.put(id, Math.abs(count) / divisor);
        });
        return result;
    }

    private static String equationKey(Map<String, Integer> equation) {
        if (equation.isEmpty()) return "";
        String forward = terms(side(equation, -1));
        String reverse = terms(side(equation, 1));
        return forward.compareTo(reverse) <= 0 ? forward + '>' + reverse : reverse + '>' + forward;
    }

    private static String terms(Map<String, Integer> side) {
        return side.entrySet().stream().map(term -> term.getKey() + ":" + term.getValue()).collect(Collectors.joining(";"));
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int remainder = a % b;
            a = b;
            b = remainder;
        }
        return a;
    }
}
