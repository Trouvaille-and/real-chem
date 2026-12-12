package tech.chemistry;

import java.util.Locale;

enum SubstanceCategory {
    ELEMENT, OXIDE, HYDRIDE, SULFIDE, ACID, BASE, OTHER;

    int bit() { return 1 << ordinal(); }

    static int mask(ChemistryCatalog.Substance substance) {
        int mask = 0;
        var flags = java.util.Set.copyOf(java.util.Arrays.asList(substance.tags().split(";")));
        for (var type : values()) if (flags.contains("category_" + type.name().toLowerCase(Locale.ROOT))) mask |= type.bit();
        if (flags.contains("element")) mask |= ELEMENT.bit();
        if (flags.contains("strong_acid")) mask |= ACID.bit();
        if (flags.contains("strong_base") || substance.id().endsWith("_hydroxide")) mask |= BASE.bit();
        var atoms = substance.atoms();
        if (atoms.size() == 2 && atoms.containsKey("O") && ((mask & (ACID.bit() | BASE.bit())) == 0)) mask |= OXIDE.bit();
        if (atoms.size() == 2 && atoms.containsKey("H") && !flags.contains("ion")) mask |= HYDRIDE.bit();
        if (atoms.size() == 2 && atoms.containsKey("S") && !atoms.containsKey("O")) mask |= SULFIDE.bit();
        if (substance.id().endsWith("_acid")) mask |= ACID.bit();
        return mask == 0 ? OTHER.bit() : mask;
    }
}
