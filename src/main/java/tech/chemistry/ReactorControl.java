package tech.chemistry;

final class ReactorControl {
    static final double MAX_PRESSURE = 1e10; // kPa, 10 TPa
    static final double ROOM = 298.15;
    static final double MB_PER_MOL = 144;
    static final double GAS_CONSTANT = 8.3145;
    enum Heat { OFF, ACTIVE, PASSIVE, COOL }
    enum Approximation { LOG, RECIPROCAL, SQRT }

    double temperature = ROOM;
    double fixedVolume = 25;
    double targetPressure = 101.325;
    double contact = 1;
    double rateScale = 1;
    double maxFraction = .2;
    boolean constantPressure;
    boolean active;
    Heat heat = Heat.OFF;
    Approximation approximation = Approximation.LOG;
    String catalyst = "";
    double lastHeat;
    double lastInternalEnergy;
    double mass;
    double heatCapacity;
    int steps;

    double gasMoles(MixtureVessel vessel) {
        return vessel.volume(MixtureBatch.Form.GAS).doubleValue() / MB_PER_MOL;
    }

    double gasVolume(MixtureVessel vessel) {
        double moles = gasMoles(vessel);
        return constantPressure && moles > 0 ? moles * GAS_CONSTANT * temperature / targetPressure : fixedVolume;
    }

    double pressure(MixtureVessel vessel) {
        double moles = gasMoles(vessel);
        return constantPressure ? targetPressure : moles * GAS_CONSTANT * temperature / fixedVolume;
    }

    void setVolume(MixtureVessel vessel, double value) {
        target(value, 1, 100000);
        double moles = gasMoles(vessel);
        if (constantPressure && moles > 0) {
            double pressure = moles * GAS_CONSTANT * temperature / value;
            target(pressure, .001, MAX_PRESSURE);
            targetPressure = pressure;
        }
        fixedVolume = value;
    }

    void setPressure(MixtureVessel vessel, double value) {
        target(value, .001, MAX_PRESSURE);
        double moles = gasMoles(vessel);
        if (!constantPressure) {
            if (moles == 0) throw new IllegalArgumentException("mixture.error.vacuum");
            double volume = moles * GAS_CONSTANT * temperature / value;
            target(volume, 1, 100000);
            fixedVolume = volume;
        }
        targetPressure = value;
    }

    static void target(double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max)
            throw new IllegalArgumentException("mixture.error.target_range");
    }

    void adjustHeat(double seconds) {
        temperature = clamp(temperature + seconds * switch (heat) {
            case OFF -> 0;
            case ACTIVE -> 60;
            case PASSIVE -> 3;
            case COOL -> -30;
        }, 1, 5000);
    }

    void adjustTemperature(double delta) { temperature = clamp(temperature + delta, 1, 5000); }
    void adjustPressureOrVolume(double direction) {
        if (constantPressure) targetPressure = clamp(targetPressure + direction * 25, .001, MAX_PRESSURE);
        else fixedVolume = clamp(fixedVolume + direction * 5, 1, 100000);
    }
    void adjustContact(double direction) { contact = clamp(contact + direction * .25, .25, 16); }
    static double clamp(double value, double min, double max) { return Math.max(min, Math.min(max, value)); }
}
