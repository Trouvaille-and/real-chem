package tech.chemistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import static tech.chemistry.MixtureBatch.Form.BLOCK;
import static tech.chemistry.MixtureBatch.Form.INGOT;
import static tech.chemistry.MixtureBatch.Form.NUGGET;
import static tech.chemistry.MixtureBatch.Form.POWDER;

final class ElementItems {
    private record MaterialItem(Supplier<? extends Item> item, ElementCatalog.Element element,
                                MixtureBatch batch, boolean vanilla) {}
    record StorageBlock(DeferredBlock<?> block, String id, int color) {}

    private static final Map<Item, MixtureBatch> VANILLA_BATCHES = Map.of(
            Items.IRON_INGOT, MixtureBatch.pure(INGOT, 144, "iron"),
            Items.IRON_NUGGET, MixtureBatch.pure(NUGGET, 16, "iron"),
            Items.IRON_BLOCK, MixtureBatch.pure(BLOCK, 1296, "iron"),
            Items.GOLD_INGOT, MixtureBatch.pure(INGOT, 144, "gold"),
            Items.GOLD_NUGGET, MixtureBatch.pure(NUGGET, 16, "gold"),
            Items.GOLD_BLOCK, MixtureBatch.pure(BLOCK, 1296, "gold"),
            Items.COPPER_INGOT, MixtureBatch.pure(INGOT, 144, "copper"),
            Items.COPPER_BLOCK, MixtureBatch.pure(BLOCK, 1296, "copper"),
            Items.GLASS, MixtureBatch.pure(BLOCK, 1296, "glass"));

    private final List<MaterialItem> items = new ArrayList<>();
    private final List<StorageBlock> storage = new ArrayList<>();

    ElementItems(ElementCatalog table, DeferredRegister.Blocks blocks, DeferredRegister.Items registry) {
        for (var element : table.elements()) {
            if (!element.solid()) continue;
            register(element, POWDER, 144, "powder", blocks, registry);
            register(element, INGOT, 144, "ingot", blocks, registry);
            register(element, NUGGET, 16, "nugget", blocks, registry);
            register(element, BLOCK, 1296, "block", blocks, registry);
        }
    }

    private void register(ElementCatalog.Element element, MixtureBatch.Form form, long units, String suffix,
                          DeferredRegister.Blocks blocks, DeferredRegister.Items registry) {
        var id = element.id() + "_" + suffix;
        var batch = MixtureBatch.pure(form, units, element.id());
        var vanilla = vanillaItem(batch);
        if (vanilla != null) {
            var legacyId = ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, id);
            var vanillaId = BuiltInRegistries.ITEM.getKey(vanilla);
            registry.addAlias(legacyId, vanillaId);
            if (form == BLOCK) blocks.addAlias(legacyId, vanillaId);
            items.add(new MaterialItem(() -> vanilla, element, batch, true));
        } else if (form == BLOCK) {
            var block = blocks.register(id, () -> new MetalWeatheringBlock(BlockBehaviour.Properties.of().strength(3.0F).randomTicks(), element.id()));
            items.add(new MaterialItem(registry.register(id, () -> new MetalWeatheringItem(block.get(), new Item.Properties())), element, batch, false));
            storage.add(new StorageBlock(block, element.id(), element.color()));
        } else {
            items.add(new MaterialItem(registry.registerSimpleItem(id), element, batch, false));
        }
    }

    static MixtureBatch vanillaBatch(Item item) { return VANILLA_BATCHES.get(item); }

    static Item vanillaItem(MixtureBatch batch) {
        for (var entry : VANILLA_BATCHES.entrySet()) {
            if (entry.getValue().equals(batch)) return entry.getKey();
        }
        return null;
    }

    void defaults(ModifyDefaultComponentsEvent event) {
        for (var entry : items) {
            if (entry.vanilla()) continue;
            event.modify(entry.item().get(), changes -> changes
                    .set(MixtureComponent.BATCH.get(), entry.batch())
                    .set(DataComponents.DYED_COLOR, new DyedItemColor(entry.element().color(), false)));
        }
    }

    Item item(String id, MixtureBatch.Form form) {
        for (var item : items) {
            if (item.batch().form() == form && item.element().id().equals(id)) return item.item().get();
        }
        return null;
    }

    void addToTab(CreativeModeTab.Output output, MixtureBatch.Form form) {
        for (var entry : items) {
            if (entry.batch().form() == form) output.accept(entry.item().get());
        }
    }

    List<StorageBlock> storageBlocks() { return List.copyOf(storage); }

    ItemLike[] tintableItems() {
        return items.stream().filter(entry -> !entry.vanilla()).map(entry -> entry.item().get()).toArray(ItemLike[]::new);
    }
}
