package tech.chemistry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.nio.charset.StandardCharsets;

final class MolecularPhases {
    enum Phase { SOLID, LIQUID, GAS, SUPERCRITICAL }

    enum Tier { CRYOGENIC, GAS, LIQUID, SOLID, HIGH_MELTING, REFRACTORY }

    record Profile(Tier tier, double melt, double boil, double critical,
                   double criticalPressure, double liquidPressure, double solidPressure) {
        boolean hasDiagram() { return tier == Tier.GAS || tier == Tier.LIQUID; }

        double solidMeltingPoint() {
            if (Double.isFinite(melt)) return melt;
            return switch (tier) {
                case HIGH_MELTING -> 1773.15;
                case REFRACTORY -> 2273.15;
                default -> 1173.15;
            };
        }

        Phase withoutDiagram(double kelvin, double pressure) {
            if (tier != Tier.CRYOGENIC) return kelvin < solidMeltingPoint() ? Phase.SOLID : Phase.LIQUID;
            if (kelvin <= melt && pressure >= solidPressure) return Phase.SOLID;
            if (kelvin <= boil && pressure >= liquidPressure) return Phase.LIQUID;
            return Phase.GAS;
        }
    }

    private static final String PROFILE_HEADER =
            "id\ttier\tmelt_c\tboil_atm_c\tcritical_c\tcritical_kpa\tmin_liquid_kpa\tmin_solid_kpa";

    static Map<String, Profile> parseProfiles(String text, ChemistryCatalog catalog) {
        var lines = text.lines().toList();
        if (lines.isEmpty() || !lines.getFirst().equals(PROFILE_HEADER))
            throw new IllegalArgumentException("Invalid phase_profiles.tsv header");
        Map<String, Profile> result = new HashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank() || line.startsWith("#")) continue;
            var cells = line.split("\t", -1);
            if (cells.length != 8 || !cells[0].matches("[a-z0-9_]+")
                    || (catalog != null && (catalog.substance(cells[0]) == null || catalog.substance(cells[0]).charge() != 0)))
                throw new IllegalArgumentException("Invalid phase profile: " + line);
            var profile = new Profile(Tier.valueOf(cells[1]), number(cells[2], true, Double.NaN),
                    number(cells[3], true, Double.NaN), number(cells[4], true, Double.NaN),
                    number(cells[5], false, Double.NaN), number(cells[6], false, 0), number(cells[7], false, 0));
            if ((profile.tier == Tier.CRYOGENIC && (!(profile.melt < profile.boil)
                    || profile.solidPressure < profile.liquidPressure
                    || Double.isFinite(profile.critical) || Double.isFinite(profile.criticalPressure)))
                    || (Double.isFinite(profile.melt) && Double.isFinite(profile.boil) && profile.melt >= profile.boil)
                    || (Double.isFinite(profile.critical) && Double.isFinite(profile.boil) && profile.critical <= profile.boil)
                    || (Double.isFinite(profile.criticalPressure) && profile.criticalPressure <= 101.325)
                    || result.putIfAbsent(cells[0], profile) != null)
                throw new IllegalArgumentException("Invalid or duplicate phase limits for " + cells[0]);
        }
        return Map.copyOf(result);
    }

    private static double number(String text, boolean celsius, double fallback) {
        if (text.isBlank()) return fallback;
        double value = Double.parseDouble(text) + (celsius ? 273.15 : 0);
        if (!Double.isFinite(value) || value < 0 || (celsius && value == 0))
            throw new IllegalArgumentException("Invalid phase parameter: " + text);
        return value;
    }

    static Map<String, Profile> bundledProfiles() { return Bundled.PROFILES; }

    private static class Bundled {
        private static final Map<String, Profile> PROFILES = load();

        private static Map<String, Profile> load() {
            try (var input = MolecularPhases.class.getResourceAsStream("/data/tech_chemistry/fixtures/phase_profiles.tsv")) {
                if (input == null) throw new IllegalStateException("Missing phase_profiles.tsv");
                return parseProfiles(new String(input.readAllBytes(), StandardCharsets.UTF_8), null);
            } catch (java.io.IOException failure) {
                throw new IllegalStateException("Could not load phase_profiles.tsv", failure);
            }
        }
    }

    private static final MixtureBatch.Form SOLID = MixtureBatch.Form.POWDER;
    private static final MixtureBatch.Form LIQUID = MixtureBatch.Form.LIQUID;
    private static final MixtureBatch.Form GAS = MixtureBatch.Form.GAS;
    private static final double ATMOSPHERE = 101.325; // kPa
    private static final double NO_COMPRESSION_FREEZING = Double.POSITIVE_INFINITY;
    private static final double EVAPORATION_PER_SECOND = .08;
    private static final double PRESSURE_TOLERANCE = 1e-12;
    private static final String WATER = "water";
    private static final String STEAM = "steam";

    private record Point(double kelvin, double kPa) {}

    private record Boundary(Point low, Point high) {
        double pressure(double temperature) {
            if (temperature == low.kelvin()) return low.kPa();
            if (temperature == high.kelvin()) return high.kPa();
            double fraction = (temperature - low.kelvin()) / (high.kelvin() - low.kelvin());
            return low.kPa() * Math.pow(high.kPa() / low.kPa(), fraction);
        }
    }

    record Diagram(String id, double meltKelvin, double solidPressure, Boundary vapor, Boundary sublimation) {
        Phase phase(double kelvin, double kPa) {
            if (kPa >= solidPressure) return Phase.SOLID;
            if (kelvin < meltKelvin)
                return sublimation == null || kPa >= sublimation.pressure(kelvin) ? Phase.SOLID : Phase.GAS;
            var critical = vapor.high();
            if (kelvin >= critical.kelvin())
                return kPa >= critical.kPa() ? Phase.SUPERCRITICAL : Phase.GAS;
            return kPa >= vapor.pressure(kelvin) ? Phase.LIQUID : Phase.GAS;
        }
    }

    private static final Boundary WATER_VAPOR = boundary(373.15, ATMOSPHERE, 500, 100_000);

    // Water is the supplied gameplay diagram. Other anchors use rounded NIST WebBook phase data.
    private static final List<Diagram> DIAGRAMS = List.of(
            new Diagram(WATER, 273.15, 1_000_000_000, WATER_VAPOR, WATER_VAPOR),
            molecule("hydrogen", 13.81, 20.28, 33.18, 1_300),
            molecule("nitrogen", 63.14, 77.34, 126.19, 3_398),
            molecule("oxygen", 54.33, 90.2, 154.58, 5_043),
            molecule("methane", 90.67, 111.65, 190.6, 4_610),
            industrial("ammonia", 195.4, 239.8, 405.4, 11_340),
            industrial("carbon_monoxide", 68.2, 81.6, 134.2, 3_550),
            industrial("chlorine", 172, 239.1, 417.2, 7_710),
            industrial("hydrogen_chloride", 159, 188.2, 324.6, 8_270),
            industrial("sulfur_dioxide", 197.7, 263.1, 430.6, 7_880),
            industrial("hydrogen_sulfide", 187.7, 212.9, 373.1, 8_960),
            industrial("methanol", 175.6, 337.8, 512.6, 8_100),
            molecule("helium", .95, 4.22, 5.2, 227),
            industrial("argon", 83.8, 87.3, 150.7, 4_860),
            industrial("carbon_tetrachloride", 250.3, 349.9, 556.4, 4_560),
            industrial("carbon_disulfide", 161.6, 319.4, 552, 7_900),
            new Diagram("carbon_dioxide", 216.58, NO_COMPRESSION_FREEZING,
                    boundary(216.58, 518.5, 304.18, 7_380),
                    boundary(194.67, ATMOSPHERE, 216.58, 518.5)));

    private static final Map<String, Diagram> BY_ID = DIAGRAMS.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Diagram::id, d -> d));

    private MolecularPhases() {}

    private static Diagram molecule(String id, double melt, double boil, double criticalK, double criticalKPa) {
        return new Diagram(id, melt, NO_COMPRESSION_FREEZING, boundary(boil, ATMOSPHERE, criticalK, criticalKPa), null);
    }

    private static Diagram industrial(String id, double melt, double boil, double criticalK, double criticalKPa) {
        var vapor = boundary(boil, ATMOSPHERE, criticalK, criticalKPa);
        return new Diagram(id, melt, 1_000_000_000, vapor, vapor);
    }

    private static Boundary boundary(double lowK, double lowKPa, double highK, double highKPa) {
        return new Boundary(new Point(lowK, lowKPa), new Point(highK, highKPa));
    }

    static boolean waterLike(ChemistryCatalog catalog, String id) {
        var profile = profile(catalog, id);
        return profile.tier == Tier.LIQUID && profile.melt >= 263.15 && profile.melt <= 283.15;
    }

    private static Profile defaultProfile(Tier tier) {
        return new Profile(tier, Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0, 0);
    }

    private static Profile profile(ChemistryCatalog catalog, String id) {
        var configured = catalog == null ? bundledProfiles().get(id) : catalog.phaseProfile(id);
        if (configured != null) return configured;
        if (catalog != null) {
            var material = catalog.substance(id);
            if (material != null) {
                if (material.tags().contains("hard_to_liquefy")) return bundledProfiles().get("nitrogen");
                return defaultProfile(switch (material.phase()) {
                    case "gas" -> Tier.GAS;
                    case "solid" -> Tier.SOLID;
                    default -> Tier.LIQUID;
                });
            }
        }
        return defaultProfile(BY_ID.containsKey(id)
                && !java.util.Set.of(WATER, "methanol", "carbon_tetrachloride", "carbon_disulfide").contains(id)
                ? Tier.GAS : Tier.LIQUID);
    }

    static Diagram diagram(String id, Profile profile) {
        Diagram base = BY_ID.get(id);
        if (base == null && profile.tier == Tier.GAS)
            base = BY_ID.get("chlorine");
        if (base == null) {
            boolean waterLike = profile.melt >= 263.15 && profile.melt <= 283.15;
            var vapor = waterLike ? WATER_VAPOR : boundary(393.15, ATMOSPHERE, 550, 80_000);
            base = new Diagram(id, waterLike ? 273.15 : 248.15, 1_000_000_000, vapor, vapor);
        }
        if (!Double.isFinite(profile.melt) && !Double.isFinite(profile.boil) && !Double.isFinite(profile.critical)
                && !Double.isFinite(profile.criticalPressure))
            return new Diagram(id, base.meltKelvin, base.solidPressure, base.vapor, base.sublimation);
        double boil = choose(profile.boil, base.vapor.low.kelvin);
        double critical = choose(profile.critical, Math.max(boil + 60, base.vapor.high.kelvin));
        var vapor = boundary(boil, base.vapor.low.kPa, critical, choose(profile.criticalPressure, base.vapor.high.kPa));
        var sublimation = base.sublimation == base.vapor ? vapor : base.sublimation;
        return new Diagram(id, choose(profile.melt, base.meltKelvin), base.solidPressure, vapor, sublimation);
    }

    private static double choose(double custom, double fallback) {
        return Double.isFinite(custom) ? custom : fallback;
    }

    static Phase phase(String id, double temperature, double kPa) {
        return phase(null, id, temperature, kPa);
    }

    static Phase phase(ChemistryCatalog catalog, String id, double temperature, double kPa) {
        String material = STEAM.equals(id) ? WATER : id;
        var profile = profile(catalog, material);
        return profile.hasDiagram() ? (catalog == null ? diagram(material, profile) : catalog.diagram(material, profile)).phase(temperature, kPa)
                : profile.withoutDiagram(temperature, kPa);
    }

    static double vaporPressure(String id, double temperature) {
        String material = STEAM.equals(id) ? WATER : id;
        var profile = profile(null, material);
        return profile.hasDiagram() ? diagram(material, profile).vapor().pressure(temperature) : Double.NaN;
    }

    static boolean advance(MixtureVessel vessel, ReactorControl control, double seconds, ChemistryCatalog catalog) {
        if (!Double.isFinite(seconds) || seconds <= 0) return false;
        return settle(vessel, control, seconds, catalog);
    }

    static boolean settle(MixtureVessel vessel, ReactorControl control, double seconds, ChemistryCatalog catalog) {
        var work = new ReactionEngine.Inventory(vessel);
        double gasAmount = work.volume(GAS).doubleValue();
        double pressure = control.constantPressure ? control.targetPressure : control.pressure(vessel);
        double amountPerKPa = control.fixedVolume * ReactorControl.MB_PER_MOL
                / (ReactorControl.GAS_CONSTANT * control.temperature);
        double evaporationFraction = -Math.expm1(-EVAPORATION_PER_SECOND * seconds);
        boolean changed = false;
        var present = new java.util.TreeSet<>(work.ids());
        if (present.remove(STEAM)) present.add(WATER);
        for (var id : present) {
            var substance = catalog == null ? null : catalog.substance(id);
            if (substance == null || substance.charge() != 0 || LavaMixture.SOLID_BY_MELT.containsKey(id)) continue;
            var profile = profile(catalog, id);
            var liquid = work.amount(MixtureBatch.Form.OIL, id).signum() > 0 && work.amount(LIQUID, id).signum() == 0
                    ? MixtureBatch.Form.OIL : LIQUID;
            if (profile.hasDiagram()) {
                // One vapor budget per molecule, even when both solvent layers contain it.
                if (liquid == LIQUID)
                    changed |= move(work, MixtureBatch.Form.OIL, LIQUID, id, id, work.amount(MixtureBatch.Form.OIL, id));
                changed |= advanceSpecies(work, catalog.diagram(id, profile), liquid, control.temperature, pressure,
                        gasAmount, amountPerKPa, control.constantPressure, evaporationFraction);
            } else {
                // Fixed-temperature tiers use no vapor pressure or critical boundary.
                Phase phase = profile.withoutDiagram(control.temperature, pressure);
                var destination = phase == Phase.SOLID ? SOLID : phase == Phase.LIQUID ? liquid : GAS;
                for (var source : MixtureVessel.CHANNELS) {
                    if (source == destination || (source == GAS && profile.tier != Tier.CRYOGENIC)) continue;
                    changed |= move(work, source, destination, id, id, work.amount(source, id));
                }
            }
        }
        if (changed) work.commit(vessel);
        return changed;
    }

    private static boolean advanceSpecies(ReactionEngine.Inventory work, Diagram diagram, MixtureBatch.Form liquid, double temperature,
                                          double pressure, double totalGas, double amountPerKPa,
                                          boolean constantPressure, double evaporationFraction) {
        String id = diagram.id();
        String vaporId = WATER.equals(id) ? STEAM : id;
        BigDecimal vapor = work.amount(GAS, vaporId);
        if (!vaporId.equals(id)) vapor = vapor.add(work.amount(GAS, id));

        double solidPressure = diagram.solidPressure();
        boolean compressionFreezes = pressure >= solidPressure * (1 - PRESSURE_TOLERANCE);
        boolean coolingFreezes = temperature < diagram.meltKelvin() && diagram.sublimation() == null;
        if (compressionFreezes || coolingFreezes) {
            boolean changed = move(work, liquid, SOLID, id, id, work.amount(liquid, id));
            var freeze = vapor;
            // In a rigid vessel compression can only remove the amount above the pressure boundary.
            if (!constantPressure && !coolingFreezes) {
                double excessPressure = pressure > solidPressure * (1 + PRESSURE_TOLERANCE) ? pressure - solidPressure : 0;
                freeze = freeze.min(BigDecimal.valueOf(excessPressure * amountPerKPa));
            }
            changed |= condense(work, SOLID, id, vaporId, freeze);
            return changed;
        }
        if (temperature >= diagram.vapor().high().kelvin()) {
            boolean changed = move(work, SOLID, GAS, id, vaporId, work.amount(SOLID, id));
            changed |= move(work, liquid, GAS, id, vaporId, work.amount(liquid, id));
            return changed;
        }

        boolean belowMelt = temperature < diagram.meltKelvin();
        var condensed = belowMelt ? SOLID : liquid;
        var other = belowMelt ? liquid : SOLID;
        boolean changed = move(work, other, condensed, id, id, work.amount(other, id));
        var boundary = belowMelt ? diagram.sublimation() : diagram.vapor();
        double saturation = boundary.pressure(temperature);
        double otherGas = Math.max(0, totalGas - vapor.doubleValue());
        double equilibrium = constantPressure
                ? saturation >= pressure ? Double.POSITIVE_INFINITY : otherGas * saturation / (pressure - saturation)
                : saturation * amountPerKPa;
        double excess = vapor.doubleValue() - equilibrium;
        double tolerance = 1e-10 * Math.max(1, vapor.doubleValue());
        if (excess > tolerance) {
            changed |= condense(work, condensed, id, vaporId, vapor.min(BigDecimal.valueOf(excess)));
            return changed;
        }
        if (excess >= -tolerance) return changed;

        var available = work.amount(condensed, id);
        var deficit = Double.isFinite(equilibrium) ? available.min(BigDecimal.valueOf(-excess)) : available;
        double fastVaporization = constantPressure
                ? saturation >= pressure ? Double.POSITIVE_INFINITY : 0
                : Math.max(0, (saturation - pressure) * amountPerKPa);
        var fast = Double.isFinite(fastVaporization) ? deficit.min(BigDecimal.valueOf(fastVaporization)) : deficit;
        var slow = deficit.subtract(fast).multiply(BigDecimal.valueOf(evaporationFraction), MathContext.DECIMAL128);
        changed |= move(work, condensed, GAS, id, vaporId, fast.add(slow).min(deficit));
        return changed;
    }

    private static boolean condense(ReactionEngine.Inventory work, MixtureBatch.Form condensed, String id,
                                    String vaporId, BigDecimal amount) {
        var fromVapor = work.amount(GAS, vaporId).min(amount);
        boolean changed = move(work, GAS, condensed, vaporId, id, fromVapor);
        if (!vaporId.equals(id)) changed |= move(work, GAS, condensed, id, id, amount.subtract(fromVapor));
        return changed;
    }

    private static boolean move(ReactionEngine.Inventory work, MixtureBatch.Form from, MixtureBatch.Form to,
                                String source, String destination, BigDecimal quantity) {
        if (quantity.signum() <= 0) return false;
        work.consume(from, source, quantity);
        work.produce(to, destination, quantity);
        return true;
    }
}
