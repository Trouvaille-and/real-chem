package tech.chemistry;

enum MixtureMachineKind {
    GRINDER("creative_universal_grinder"),
    SINTERER("creative_precision_sinterer"),
    REACTOR("creative_high_pressure_reactor"),
    MELTER("creative_stellar_melter"),
    LEGACY_PACKER("creative_four_dimensional_packer");

    boolean reactionVessel() { return this == REACTOR || this == SINTERER; }

    final String id;
    MixtureMachineKind(String id) { this.id = id; }
}
