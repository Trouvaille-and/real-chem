package tech.chemistry;

import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

final class PaletteTool extends Item {
    private static final String ITEM_ID = "creative_substance_palette";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TechChemistry.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, TechChemistry.MOD_ID);
    private static final java.util.function.Supplier<PaletteTool> ITEM = ITEMS.register(ITEM_ID,
            () -> new PaletteTool(new Properties().stacksTo(1).rarity(Rarity.EPIC)));
    static final java.util.function.Supplier<MenuType<PaletteMenu>> MENU = MENUS.register(
            "substance_palette", () -> IMenuTypeExtension.create(PaletteMenu::client));

    private PaletteTool(Properties properties) { super(properties); }

    static Item item() { return ITEM.get(); }

    static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(PalettePayloads::register);
        NeoForge.EVENT_BUS.addListener(PaletteTool::start);
        NeoForge.EVENT_BUS.addListener(PaletteTool::stop);
        NeoForge.EVENT_BUS.addListener(PaletteTool::syncCatalog);
    }

    private static void start(ServerStartedEvent event) {
        PaletteColors.setServer(PaletteData.get(event.getServer()).colors());
    }

    private static void stop(ServerStoppedEvent event) {
        PaletteColors.setServer(java.util.Map.of());
    }

    private static void syncCatalog(OnDatapackSyncEvent event) {
        var colors = snapshot(PaletteData.get(event.getPlayerList().getServer()));
        var radiation = new PalettePayloads.RadiationSync(RadiationAppearance.compounds());
        event.getRelevantPlayers().forEach(player -> {
            PalettePayloads.send(player, colors);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, radiation);
        });
    }

    private static PalettePayloads.Sync snapshot(PaletteData saved) {
        return new PalettePayloads.Sync(TechChemistry.DATA.defaultPalette(), saved.colors());
    }

    static boolean save(MinecraftServer server, String id, int rgb) {
        var storage = server.overworld().getDataStorage();
        var palette = PaletteData.get(server);
        if (!palette.store(id, rgb)) return false;
        PaletteColors.setServer(palette.colors());
        if (palette.isDirty()) {
            storage.save();
            var colors = snapshot(palette);
            server.getPlayerList().getPlayers().forEach(player -> PalettePayloads.send(player, colors));
        }
        return true;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var held = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND || !player.isCreative()) return InteractionResultHolder.fail(held);
        var sample = player.getOffhandItem();
        if (PaletteMenu.batch(sample) == null) {
            if (!level.isClientSide()) player.displayClientMessage(Component.translatable("mixture.palette.sample_required"), true);
            return InteractionResultHolder.fail(held);
        }
        if (player instanceof ServerPlayer server) {
            List<PaletteMenu.Choice> choices = PaletteMenu.choicesFor(sample);
            if (choices.isEmpty()) {
                player.displayClientMessage(Component.translatable("mixture.palette.sample_required"), true);
                return InteractionResultHolder.fail(held);
            }
            server.openMenu(new SimpleMenuProvider((id, inventory, unused) -> new PaletteMenu(id, sample, choices),
                            Component.translatable("item.tech_chemistry." + ITEM_ID)),
                    buffer -> PalettePayloads.writeChoices(buffer, choices));
        }
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide());
    }
}
