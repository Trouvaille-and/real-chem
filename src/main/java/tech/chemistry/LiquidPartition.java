package tech.chemistry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Set;

import static tech.chemistry.MixtureBatch.Form.*;

/** Solvent-layer partitioning using equivalent volumes, with explicit phase affinities. */
final class LiquidPartition {
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal NINE = BigDecimal.valueOf(9);
    private static final BigDecimal EIGHTY = BigDecimal.valueOf(80);
    private static final Set<String> OIL_SOLVENTS = Set.of("carbon_tetrachloride", "carbon_disulfide");
    private static final Set<String> OIL_SOLUTES = Set.of("iodine", "iodine_129", "sulfur", "oxygen", "phenol", "bromine", "chlorine");
    private static final BigDecimal TRACE = new BigDecimal("1e-24");

    static MixtureBatch.Form liquidForm(ChemistryCatalog.Substance material) {
        return isOilSolvent(material) ? OIL : LIQUID;
    }

    private static boolean isOilSolvent(ChemistryCatalog.Substance material) {
        return OIL_SOLVENTS.contains(material.id()) || material.tags().contains("oil_solvent");
    }

    static void apply(MixtureVessel vessel, ReactionRules rules) {
        apply(vessel, rules, null);
    }

    static void apply(MixtureVessel vessel, ReactionRules rules, ReactorControl control) {
        double pressure = control == null ? 0 : control.pressure(vessel);
        var inventory = new ReactionEngine.Inventory(vessel);
        var ids = inventory.ids();
        var solvents = ids.stream().filter(id -> {
            var material = rules.catalog.substance(id);
            return material != null && isOilSolvent(material) && total(inventory, id).signum() > 0;
        }).toList();
        var waterSolvents = ids.stream().filter(id -> ("water".equals(id) || MolecularPhases.waterLike(rules.catalog, id))
                && total(inventory, id).signum() > 0).toList();
        var water = waterSolvents.stream().map(id -> total(inventory, id)).reduce(BigDecimal.ZERO, BigDecimal::add);
        var oil = solvents.stream().map(id -> total(inventory, id)).reduce(BigDecimal.ZERO, BigDecimal::add);
        var waterInOil = water.min(oil.multiply(NINE).subtract(water).max(BigDecimal.ZERO).divide(EIGHTY, MC));
        var oilInWater = oil.min(water.multiply(NINE).subtract(oil).max(BigDecimal.ZERO).divide(EIGHTY, MC));
        for (var id : waterSolvents)
            allocate(inventory, id, waterInOil.multiply(total(inventory, id)).divide(water, MC));
        for (var id : solvents) {
            var amount = total(inventory, id);
            allocate(inventory, id, amount.subtract(oilInWater.multiply(amount).divide(oil, MC)));
        }

        var waterLayer = water.subtract(waterInOil);
        var oilLayer = oil.subtract(oilInWater);
        for (var id : ids) {
            if (waterSolvents.contains(id) || solvents.contains(id)) continue;
            var material = rules.catalog.substance(id);
            if (material == null) continue;
            if (material.charge() != 0) {
                var destination = waterLayer.signum() > 0 ? LIQUID : POWDER;
                move(inventory, id, OIL, destination, inventory.amount(OIL, id));
                var source = destination == LIQUID ? POWDER : LIQUID;
                move(inventory, id, source, destination, inventory.amount(source, id));
                continue;
            }
            // A melt or condensed gas is already a bulk liquid. Do not undo the phase solver here.
            if (control != null && !material.phase().equals("liquid")
                    && MolecularPhases.phase(rules.catalog, id, control.temperature, pressure) == MolecularPhases.Phase.LIQUID)
                continue;
            boolean prefersOil = OIL_SOLUTES.contains(id) || material.tags().contains("oil_affinity");
            boolean dual = prefersOil || id.equals("methanol") || id.equals("ethanol")
                    || material.tags().contains("water_affinity");
            if (!dual) {
                allocate(inventory, id, BigDecimal.ZERO);
                continue;
            }
            var waterCapacity = waterLayer.divide(prefersOil ? BigDecimal.valueOf(100) : NINE, MC);
            var oilCapacity = oilLayer.divide(prefersOil ? NINE : BigDecimal.valueOf(100), MC);
            var reservoir = material.phase().equals("gas") ? GAS : POWDER;
            boolean external = prefersOil && !material.phase().equals("liquid");
            var dissolved = total(inventory, id);
            var available = external ? dissolved.add(inventory.amount(reservoir, id)) : dissolved;
            var first = available.min(prefersOil ? oilCapacity : waterCapacity);
            var second = available.subtract(first).min(prefersOil ? waterCapacity : oilCapacity);
            var desiredOil = prefersOil ? first : second;
            var desiredWater = prefersOil ? second : first;
            if (external) {
                var desiredTotal = desiredWater.add(desiredOil);
                if (desiredTotal.compareTo(dissolved) > 0)
                    move(inventory, id, reservoir, LIQUID, desiredTotal.subtract(dissolved));
                allocate(inventory, id, desiredOil);
                move(inventory, id, LIQUID, reservoir, inventory.amount(LIQUID, id).subtract(desiredWater));
            } else {
                // Excess liquid solute remains in its preferred layer. This also gives a pure liquid a phase.
                if (prefersOil) desiredOil = desiredOil.add(available.subtract(first).subtract(second));
                allocate(inventory, id, desiredOil);
            }
        }
        inventory.commit(vessel);
    }

    private static BigDecimal total(ReactionEngine.Inventory inventory, String id) {
        return inventory.amount(LIQUID, id).add(inventory.amount(OIL, id));
    }

    private static void allocate(ReactionEngine.Inventory inventory, String id, BigDecimal oilAmount) {
        var difference = oilAmount.subtract(inventory.amount(OIL, id));
        if (difference.abs().compareTo(TRACE) < 0 && oilAmount.signum() > 0 && oilAmount.compareTo(total(inventory, id)) < 0) return;
        if (difference.signum() > 0) move(inventory, id, LIQUID, OIL, difference);
        else move(inventory, id, OIL, LIQUID, difference.negate());
    }

    private static void move(ReactionEngine.Inventory inventory, String id, MixtureBatch.Form from,
                             MixtureBatch.Form to, BigDecimal amount) {
        if (amount.signum() <= 0) return;
        inventory.consume(from, id, amount);
        inventory.produce(to, id, amount);
    }
}
