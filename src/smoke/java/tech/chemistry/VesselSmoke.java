package tech.chemistry;

import java.util.Map;
import static tech.chemistry.MixtureBatch.Form.*;

final class VesselSmoke {
    static void run() {
        var vessel = new MixtureVessel();
        vessel.insert(MixtureBatch.pure(POWDER, 143, "copper"));
        check(vessel.takePowder(64) == null && vessel.get(POWDER).volume() == 143);
        vessel.insert(MixtureBatch.pure(POWDER, 145, "zinc"));
        vessel.insert(MixtureBatch.pure(LIQUID, 300, "water"));
        vessel.insert(MixtureBatch.pure(LIQUID, 100, "methanol"));
        vessel.insert(MixtureBatch.pure(GAS, 50, "nitrogen"));
        check(vessel.takePowder(1).volume() == 144 && vessel.get(POWDER).volume() == 144);
        check(vessel.take(LIQUID, 100).components().get("water") == .75);
        check(vessel.get(GAS).volume() == 50);
        check(MixtureColor.tint(new MixtureBatch(POWDER, 288, Map.of("a", .5, "b", .5)),
                id -> id.equals("a") ? 0xff0000 : 0x0000ff) == 0x800080);
        check(MixtureColor.tint(new MixtureBatch(POWDER, 288, Map.of("a", .45, "b", .45, "trace", .10)),
                id -> id.equals("a") ? 0xff0000 : id.equals("b") ? 0x0000ff : 0x00ff00) == 0x731a73);
        var settling = new MixtureVessel();
        settling.insert(new MixtureBatch(LIQUID, 100, Map.of("water", .95, "silicon_dioxide", .05)),
                id -> id.equals("silicon_dioxide"));
        check(settling.get(POWDER).volume() == 5);
        var drain = settling.take(LIQUID, 95);
        check(drain.components().equals(Map.of("water", 1.0)) && settling.get(LIQUID) == null);
        check(settling.get(POWDER).volume() == 5 && settling.takePowder(1) == null);

        var trace = new MixtureVessel();
        trace.insert(new MixtureBatch(LIQUID, 100, Map.of("water", .9999999, "quartz", 1e-7)),
                id -> id.equals("quartz"));
        check(trace.volume(POWDER).compareTo(new java.math.BigDecimal("0.0000100")) == 0);
        check(trace.take(LIQUID, 99).components().equals(Map.of("water", 1.0)));
        check(trace.volume(LIQUID).compareTo(new java.math.BigDecimal("0.9999900")) == 0);
        var reloaded = new MixtureVessel();
        reloaded.restore(POWDER, trace.snapshot(POWDER));
        reloaded.restore(LIQUID, trace.snapshot(LIQUID));
        check(reloaded.snapshot(POWDER).equals(trace.snapshot(POWDER)));
        check(reloaded.snapshot(LIQUID).equals(trace.snapshot(LIQUID)));

        var nearlySolid = new MixtureVessel();
        nearlySolid.insert(new MixtureBatch(LIQUID, 100, Map.of("water", 1e-40, "quartz", 1.0)),
                id -> id.equals("quartz"));
        check(nearlySolid.volume(LIQUID).signum() > 0);
        check(nearlySolid.volume(LIQUID).add(nearlySolid.volume(POWDER)).compareTo(java.math.BigDecimal.valueOf(100)) == 0);
        var capped = new MixtureVessel();
        capped.insert(MixtureBatch.pure(POWDER, Long.MAX_VALUE, "quartz"));
        try {
            capped.insert(new MixtureBatch(LIQUID, 100, Map.of("water", .95, "quartz", .05)),
                    id -> id.equals("quartz"));
            throw new AssertionError("Settling overflow accepted");
        } catch (ArithmeticException expected) {
            check(capped.get(LIQUID) == null && capped.get(POWDER).volume() == Long.MAX_VALUE);
        }

        System.out.println("Vessel phases, selective draining, residual powder and mixture tint checks passed");
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError("Vessel or tint expectation failed");
    }
}
