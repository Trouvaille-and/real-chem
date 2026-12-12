package tech.chemistry;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

final class MaterialBook extends Item {
    MaterialBook(Properties properties) { super(properties); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var held = player.getItemInHand(hand);
        if (!player.isCreative()) return InteractionResultHolder.fail(held);
        if (player instanceof ServerPlayer server) {
            var entries = TechChemistry.DATA.bookEntries();
            var ions = TechChemistry.DATA.bookIons();
            server.openMenu(new SimpleMenuProvider((id, inventory, sender) ->
                    new MaterialBookMenu(id, entries, ions), Component.translatable("item.tech_chemistry.creative_material_book")))
                    .ifPresent(id -> PacketDistributor.sendToPlayer(server, new MaterialBookPayload(id, entries, ions)));
        }
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide());
    }
}
