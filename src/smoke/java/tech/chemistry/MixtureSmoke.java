package tech.chemistry;

import java.math.BigDecimal;
import java.util.Map;
import static tech.chemistry.MixtureBatch.Form.*;

final class MixtureSmoke {
    static void run() {
        var copper = MixtureBatch.pure(POWDER, 144, "copper");
        var zinc = MixtureBatch.pure(POWDER, 144, "zinc");
        var powder = copper.mix(zinc);
        check(powder.volume() == 288 && powder.form() == POWDER && powder.components().equals(Map.of("copper", .5, "zinc", .5)));
        var split = powder.split(144);
        check(split.taken().mix(split.remaining()).equals(powder));
        var water = MixtureBatch.pure(LIQUID, 300, "water");
        var methanol = MixtureBatch.pure(LIQUID, 100, "methanol");
        check(water.mix(methanol).split(100).taken().components().get("water") == .75);
        check(MixtureBatch.pure(GAS, 50, "nitrogen").mix(MixtureBatch.pure(GAS, 50, "argon")).volume() == 100);
        rejects(() -> water.mix(copper));
        rejects(() -> water.mix(MixtureBatch.pure(GAS, 1, "argon")));
        rejects(() -> copper.mix(MixtureBatch.pure(GAS, 1, "argon")));
        rejects(() -> MixtureBatch.pure(INGOT, 144, "copper").mix(MixtureBatch.pure(INGOT, 144, "zinc")));
        check(MixtureBatch.pure(GAS, Long.MAX_VALUE, "argon").split(1).remaining().volume() == Long.MAX_VALUE - 1);
        try {
            MixtureBatch.pure(GAS, Long.MAX_VALUE, "argon").mix(MixtureBatch.pure(GAS, 1, "nitrogen"));
            throw new AssertionError("overflow accepted");
        } catch (ArithmeticException expected) {
            // volume stays representable
        }
        var trace = new MixtureBatch(POWDER, 144, Map.of("platinum", 1e-7, "quartz", 1 - 1e-7));
        check(trace.mix(copper).components().get("platinum") == 5e-8);
        var feed = new MixtureBatch(LIQUID, new BigDecimal("16.125"),
                Map.of("water", .75, "methanol", .125, "uranium_dioxide", .125));
        var carrier = new MixtureBatch(LIQUID, new BigDecimal("16.125"),
                Map.of("water", .75, "methanol", .25));
        var mixed = feed.mix(carrier);
        check(mixed.exactVolume().compareTo(new BigDecimal("32.25")) == 0);
        check(mixed.components().equals(Map.of("water", .75, "methanol", .1875, "uranium_dioxide", .0625)));
        var transfer = mixed.split(8);
        check(transfer.taken().mix(transfer.remaining()).equals(mixed));
        System.out.println("Mixture composition and volume conservation checks passed");
    }

    private static void rejects(Runnable operation) {
        try {
            operation.run();
            throw new AssertionError("Invalid mixture operation succeeded");
        } catch (IllegalArgumentException expected) {
            // rejected as expected
        }
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Mixture expectation failed");
    }
}
