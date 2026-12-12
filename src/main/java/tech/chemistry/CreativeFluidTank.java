package tech.chemistry;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

final class CreativeFluidTank extends Item {
    CreativeFluidTank(Properties properties) { super(properties); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var held = player.getItemInHand(hand);
        if (!player.isCreative() || hand != InteractionHand.MAIN_HAND
                || !player.getOffhandItem().is(TechChemistry.FLUID_CELL.get())
                || MixtureItems.batch(held) == null || MixtureItems.batch(player.getOffhandItem()) == null)
            return InteractionResultHolder.pass(held);
        if (!level.isClientSide()) {
            try {
                MixtureCommands.mixHands(player, TechChemistry.DATA);
            } catch (IllegalArgumentException | ArithmeticException failure) {
                player.displayClientMessage(Component.translatable("mixture.tank.mix_failed"), true);
                return InteractionResultHolder.fail(held);
            }
        }
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide());
    }
}
