package tech.chemistry;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

final class LegacySubstances {
    private static final Map<String, String> MOLECULES = Map.of(
            "ammonia_solution", "ammonia", "methylamine_solution", "methylamine",
            "boric_acid_solution", "boric_acid", "hydrofluoric_acid", "hydrogen_fluoride",
            "hydrosulfuric_acid", "hydrogen_sulfide", "krypton_solution", "krypton",
            "xenon_solution", "xenon", "radon_solution", "radon", "oganesson_solution", "oganesson");

    static void add(Map<String, Double> contents, String id, double fraction) {
        var products = SaltTable.EXPANSIONS.get(id);
        if (products == null) {
            contents.merge(MOLECULES.getOrDefault(id, id), fraction, Double::sum);
            return;
        }
        int units = products.values().stream().mapToInt(Integer::intValue).sum();
        products.forEach((ion, count) -> contents.merge(ion, fraction * count / units, Double::sum));
    }

    private static class SaltTable {
        static final Map<String, Map<String, Integer>> EXPANSIONS = readExpansions();

        private static Map<String, Map<String, Integer>> readExpansions() {
            var path = "/data/tech_chemistry/fixtures/salt_migration.tsv";
            var resource = LegacySubstances.class.getResourceAsStream(path);
            if (resource == null) throw new IllegalStateException("Missing legacy salt migration table");
            Map<String, Map<String, Integer>> expansions = new HashMap<>();
            expansions.put("hydrochloric_acid", Map.of("hydrogen_ion", 1, "chloride_ion", 1));
            try (var reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
                reader.readLine();
                String row;
                while ((row = reader.readLine()) != null) {
                    if (row.isBlank() || row.startsWith("#")) continue;
                    var fields = row.split("\t");
                    Map<String, Integer> products = new HashMap<>();
                    for (var product : fields[1].split(";")) {
                        var term = product.split(":");
                        products.put(term[0], Integer.parseInt(term[1]));
                    }
                    expansions.put(fields[0], Map.copyOf(products));
                }
            } catch (IOException exception) {
                throw new IllegalStateException("Could not read legacy salt migration table", exception);
            }
            return Map.copyOf(expansions);
        }
    }
}
