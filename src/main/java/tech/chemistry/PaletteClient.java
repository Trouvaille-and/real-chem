package tech.chemistry;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = TechChemistry.MOD_ID, value = Dist.CLIENT)
final class PaletteClient {
    private static Object rendered = PaletteColors.clientSnapshot();

    @SubscribeEvent
    static void registerScreen(RegisterMenuScreensEvent event) {
        event.register(PaletteTool.MENU.get(), PaletteScreen::new);
    }

    @SubscribeEvent
    static void refreshWorldColors(ClientTickEvent.Post event) {
        var current = PaletteColors.clientSnapshot();
        var minecraft = Minecraft.getInstance();
        if (rendered != current && minecraft.level != null) {
            rendered = current;
            minecraft.levelRenderer.allChanged();
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        PaletteColors.clearClient();
        rendered = PaletteColors.clientSnapshot();
    }
}
