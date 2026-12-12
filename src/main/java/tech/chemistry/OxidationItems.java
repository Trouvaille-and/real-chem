package tech.chemistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

final class OxidationItems {
    private record Stage(String metal, int stage) {}
    private record Oxide(Supplier<? extends Item> item, int color) {}
    private final Map<Stage, Supplier<? extends Item>> stages = new java.util.LinkedHashMap<>();
    private final Map<String, Oxide> oxides = new java.util.LinkedHashMap<>();

    OxidationItems(ElementCatalog elements, ElementItems solids, DeferredRegister.Items items) {
        var catalog = ChemistryCatalog.parse(elements.withFixtureSubstances(
                fixture("substances.tsv") + "\n" + fixture("transition_substances.tsv").lines().skip(1)
                        .collect(java.util.stream.Collectors.joining("\n"))), fixture("reactions.tsv"));
        MetalWeathering.selectOxides(elements, catalog).entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            String metal = entry.getKey();
            String oxide = entry.getValue();
            if (!metal.equals("copper")) {
                for (int stage = 1; stage <= 3; stage++) {
                    var key = new Stage(metal, stage);
                    String prefix = switch (stage) {
                        case 1 -> "mottled";
                        case 2 -> "corroded";
                        default -> "oxidized";
                    };
                    var item = items.register(prefix + "_" + metal + "_block", () -> {
                        Block block = metal.equals("iron") ? TechChemistry.WEATHERED_IRON.get()
                                : Block.byItem(solids.item(metal, MixtureBatch.Form.BLOCK));
                        return new MetalWeatheringItem(block, new Item.Properties().component(DataComponents.BLOCK_STATE,
                                MetalWeathering.stageProperties(key.stage)),
                                MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, metal));
                    });
                    stages.put(key, item);
                }
            }
            oxides.computeIfAbsent(oxide, id -> new Oxide(items.register("pure_" + id + "_block",
                    () -> new MetalWeatheringItem(TechChemistry.MATERIAL_BLOCK.get(), new Item.Properties(),
                            MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, id))), catalog.substance(id).color()));
        });
    }

    void defaults(ModifyDefaultComponentsEvent event) {
        stages.forEach((key, item) -> event.modify(item.get(), changes -> changes.set(DataComponents.DYED_COLOR,
                new DyedItemColor(TechChemistry.ELEMENT_TABLE.get(key.metal).color(), false))));
        oxides.values().forEach(oxide -> event.modify(oxide.item.get(), changes ->
                changes.set(DataComponents.DYED_COLOR, new DyedItemColor(oxide.color, false))));
    }

    void addToTab(CreativeModeTab.Output output) {
        stages.values().forEach(item -> output.accept(item.get()));
        oxides.values().forEach(oxide -> output.accept(oxide.item.get()));
    }

    Item[] tintable() {
        return java.util.stream.Stream.concat(stages.values().stream(), oxides.values().stream().map(Oxide::item))
                .map(Supplier::get).toArray(Item[]::new);
    }

    ItemStack weathered(String metal, int stage, int count) {
        var item = stages.get(new Stage(metal, stage));
        return item == null ? ItemStack.EMPTY : new ItemStack(item.get(), count);
    }

    ItemStack oxide(String id, int count) {
        var oxide = oxides.get(id);
        return oxide == null ? ItemStack.EMPTY : new ItemStack(oxide.item.get(), count);
    }

    private static String fixture(String name) {
        try (var resource = OxidationItems.class.getResourceAsStream("/data/tech_chemistry/fixtures/" + name)) {
            return new String(java.util.Objects.requireNonNull(resource).readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) { throw new IllegalStateException(failure); }
    }
}
