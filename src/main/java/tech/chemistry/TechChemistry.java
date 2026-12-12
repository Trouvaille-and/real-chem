package tech.chemistry;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;

import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(TechChemistry.MOD_ID)
public final class TechChemistry {
    public static final String MOD_ID = "tech_chemistry";
    static final ChemistryData DATA = new ChemistryData();
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    static final DeferredItem<CreativeGoggles> GOGGLES = ITEMS.register(
            "creative_chemical_goggles", () -> new CreativeGoggles(creativeItem()));
    static final DeferredItem<MaterialBook> MATERIAL_BOOK = ITEMS.register("creative_material_book", () ->
            new MaterialBook(creativeItem().component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)));
    static final DeferredBlock<SpinSuppressorBlock> SUPPRESSOR = BLOCKS.register("creative_spin_suppressor",
            () -> new SpinSuppressorBlock(BlockBehaviour.Properties.of().strength(3.0F).lightLevel(state -> 5)));
    static final DeferredItem<BlockItem> SUPPRESSOR_ITEM = ITEMS.registerSimpleBlockItem(SUPPRESSOR, creativeItem());
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SpinSuppressorEntity>> SUPPRESSOR_ENTITY =
            BLOCK_ENTITIES.register("spin_suppressor", () -> BlockEntityType.Builder.of(SpinSuppressorEntity::new,
                    SUPPRESSOR.get()).build(null));
    static final DeferredBlock<MetalWeatheringBlock> WEATHERED_IRON = BLOCKS.register("weathered_iron_block",
            () -> new MetalWeatheringBlock(BlockBehaviour.Properties.ofFullCopy(net.minecraft.world.level.block.Blocks.IRON_BLOCK)
                    .randomTicks(), "iron"));
    static final DeferredItem<MetalWeatheringItem> WEATHERED_IRON_ITEM = ITEMS.register("weathered_iron_block",
            () -> new MetalWeatheringItem(WEATHERED_IRON.get(), new Item.Properties()));

    static final DeferredBlock<MaterialStorageBlock> MATERIAL_BLOCK = BLOCKS.register("material_block",
            () -> new MaterialStorageBlock(BlockBehaviour.Properties.of().strength(3.0F).randomTicks()));
    static final DeferredItem<BlockItem> MATERIAL_BLOCK_ITEM = ITEMS.register("material_block", () -> new MetalWeatheringItem(MATERIAL_BLOCK.get(), new Item.Properties()));
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MaterialStorageEntity>> STORAGE_ENTITY =
            BLOCK_ENTITIES.register("material_storage", () -> BlockEntityType.Builder.of(MaterialStorageEntity::new,
                    MATERIAL_BLOCK.get()).build(null));
    static final DeferredHolder<MenuType<?>, MenuType<MaterialBookMenu>> MATERIAL_BOOK_MENU =
            MENUS.register("material_book", () -> IMenuTypeExtension.create(MaterialBookMenu::client));

    static final DeferredItem<Item> POWDER = ITEMS.registerSimpleItem("material_powder");
    static final DeferredItem<Item> INGOT = ITEMS.registerSimpleItem("material_ingot");
    static final DeferredItem<Item> NUGGET = ITEMS.registerSimpleItem("material_nugget");
    static final DeferredItem<CreativeFluidTank> FLUID_CELL = ITEMS.register("creative_fluid_container", () -> new CreativeFluidTank(creativeItem()));
    static final ElementCatalog ELEMENT_TABLE = ElementCatalog.bundled();
    static final ElementItems ELEMENT_ITEMS = new ElementItems(ELEMENT_TABLE, BLOCKS, ITEMS);

    static final OxidationItems OXIDATION_ITEMS = new OxidationItems(ELEMENT_TABLE, ELEMENT_ITEMS, ITEMS);

    private static final Map<MixtureMachineKind, DeferredBlock<CreativeMixtureMachine>> MACHINES = new EnumMap<>(MixtureMachineKind.class);
    static {
        for (var kind : MixtureMachineKind.values()) {
            var block = BLOCKS.register(kind.id, () -> new CreativeMixtureMachine(BlockBehaviour.Properties.of().strength(3.0F), kind));
            MACHINES.put(kind, block);
            ITEMS.registerSimpleBlockItem(block, creativeItem());
        }
    }

    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MixtureMachineEntity>> MACHINE_ENTITY =
            BLOCK_ENTITIES.register("mixture_machine", () -> BlockEntityType.Builder.of(MixtureMachineEntity::new,
                    MACHINES.values().stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));
    static final DeferredHolder<MenuType<?>, MenuType<MixtureMachineMenu>> MACHINE_MENU =
            MENUS.register("mixture_machine", () -> IMenuTypeExtension.create(MixtureMachineMenu::client));

    static final DeferredHolder<CreativeModeTab, CreativeModeTab> CHEMISTRY_TAB = TABS.register("chemistry",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.tech_chemistry.chemistry"))
                    .icon(() -> new ItemStack(GOGGLES.get()))
                    .displayItems(ChemistryCreativeTab::fill)
                    .build());

    public TechChemistry(IEventBus modBus) {
        MixtureFluids.register(modBus);
        MixtureContainers.register(modBus);
        PaletteTool.register(modBus);
        AlkaliReactivity.register();
        SpinSuppressorEntity.registerEvents();
        modBus.addListener(SpinSuppressorEntity::register);
        MixtureComponent.TYPES.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENUS.register(modBus);
        TABS.register(modBus);
        modBus.addListener(ELEMENT_ITEMS::defaults);
        modBus.addListener(OXIDATION_ITEMS::defaults);
        modBus.addListener(ReactorLiquidHandler::register);
        modBus.addListener(MaterialBookPayload::register);
        modBus.addListener(ReactorPayloads::register);
        NeoForge.EVENT_BUS.addListener(DATA::registerReload);
        NeoForge.EVENT_BUS.addListener(DATA::registerCommands);
    }

    private static Item.Properties creativeItem() {
        return new Item.Properties().rarity(Rarity.EPIC).stacksTo(1);
    }

    static CreativeMixtureMachine machine(MixtureMachineKind kind) { return MACHINES.get(kind).get(); }

    static Component mixtureName(String id) {
        return Component.translatableWithFallback("material.tech_chemistry." + id, id);
    }
}
