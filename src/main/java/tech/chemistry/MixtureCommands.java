package tech.chemistry;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;

final class MixtureCommands {
    static LiteralArgumentBuilder<CommandSourceStack> commands(ChemistryData data) {
        return Commands.literal("mixture")
                .then(Commands.literal("inspect").executes(safe(context -> {
                    var player = context.getSource().getPlayerOrException();
                    require(player.getItemBySlot(EquipmentSlot.HEAD).is(TechChemistry.GOGGLES.get()), "mixture.command.goggles");
                    var batch = held(player.getMainHandItem());
                    player.sendSystemMessage(Component.literal(batch.describe()));
                    return 1;
                })))
                .then(Commands.literal("debug").requires(s -> s.hasPermission(2) && s.getEntity() instanceof ServerPlayer p && p.isCreative())
                        .then(Commands.literal("sample").then(Commands.argument("form", StringArgumentType.word())
                                .then(Commands.argument("substance", StringArgumentType.word()).executes(safe(context -> {
                                    var form = MixtureBatch.Form.valueOf(StringArgumentType.getString(context, "form").toUpperCase(Locale.ROOT));
                                    var id = StringArgumentType.getString(context, "substance");
                                    var known = data.substance(id);
                                    require(known != null && !form.isFluid() && known.phase().equals("solid"),
                                            "mixture.command.solid_form");
                                    require(form == MixtureBatch.Form.POWDER || form == MixtureBatch.Form.INGOT,
                                            "mixture.command.sample_form");
                                    var batch = MixtureBatch.pure(form, MixtureBatch.POWDER_VOLUME, id);
                                    var stack = form == MixtureBatch.Form.INGOT
                                            ? MixtureItems.ingot(batch, 1) : MixtureItems.powder(batch, 1);
                                    var player = context.getSource().getPlayerOrException();
                                    require(player.getInventory().add(stack), "mixture.command.inventory");
                                    return 1;
                                })))))
                        .then(Commands.literal("mix").executes(safe(context -> mixHands(context.getSource().getPlayerOrException(), data))))
                        .then(Commands.literal("fluid").then(Commands.literal("clear").executes(safe(context -> {
                            ItemStack stack = context.getSource().getPlayerOrException().getMainHandItem();
                            requireCell(stack);
                            clear(stack);
                            return 1;
                        }))).then(Commands.literal("add").then(Commands.argument("substance", StringArgumentType.word())
                                .then(Commands.argument("volume", LongArgumentType.longArg(1)).executes(safe(context -> {
                                    var stack = context.getSource().getPlayerOrException().getMainHandItem();
                                    requireCell(stack);
                                    var id = StringArgumentType.getString(context, "substance");
                                    var known = data.substance(id);
                                    require(known != null && (known.phase().equals("liquid") || known.phase().equals("gas")), "mixture.command.fluid");
                                    var form = known.phase().equals("liquid") ? MixtureBatch.Form.LIQUID : MixtureBatch.Form.GAS;
                                    var added = MixtureBatch.pure(form, LongArgumentType.getLong(context, "volume"), id);
                                    var current = stack.get(MixtureComponent.BATCH.get());
                                    write(stack, ChemistryApi.tankResult(current == null ? added : current.mix(added)), data);
                                    return 1;
                                }))))).then(Commands.literal("split").then(Commands.argument("volume", LongArgumentType.longArg(1))
                                .executes(safe(context -> {
                                    var player = context.getSource().getPlayerOrException();
                                    var source = player.getMainHandItem();
                                    var target = player.getOffhandItem();
                                    requireCell(source);
                                    requireCell(target);
                                    require(!target.has(MixtureComponent.BATCH.get()), "mixture.command.offhand");
                                    var result = held(source).split(LongArgumentType.getLong(context, "volume"));
                                    write(target, result.taken(), data);
                                    if (result.remaining() == null) clear(source);
                                    else write(source, result.remaining(), data);
                                    return 1;
                                }))))));
    }

    static int mixHands(Player player, ChemistryData data) {
        var main = player.getMainHandItem();
        var off = player.getOffhandItem();
        var a = held(main);
        var b = held(off);
        var result = a.mix(b);
        if (result.form().isFluid()) {
            requireCell(main);
            requireCell(off);
            write(main, ChemistryApi.tankResult(result), data);
            clear(off);
        } else {
            require(powder(main) && powder(off), "mixture.command.both_powder");
            int count = main.getCount() + off.getCount();
            var stack = new ItemStack(TechChemistry.POWDER.get());
            require(count <= stack.getMaxStackSize(), "mixture.command.powder_stack");
            stack.setCount(count);
            write(stack, result.withVolume(MixtureBatch.POWDER_VOLUME), data);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, ItemStack.EMPTY);
        }
        return 1;
    }

    static int grind(Player player, ChemistryData data) {
        var stack = player.getMainHandItem();
        var batch = held(stack);
        require(batch.form() == MixtureBatch.Form.INGOT,
                "mixture.command.ingot");
        var powder = new ItemStack(TechChemistry.POWDER.get(), stack.getCount());
        write(powder, batch.asForm(MixtureBatch.Form.POWDER, MixtureBatch.POWDER_VOLUME), data);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, powder);
        return 1;
    }

    private static MixtureBatch held(ItemStack stack) {
        var data = MixtureItems.batch(stack);
        require(data != null, "mixture.command.empty");
        return MixtureItems.total(stack);
    }

    private static boolean powder(ItemStack stack) {
        var batch = MixtureItems.batch(stack);
        return batch != null && batch.form() == MixtureBatch.Form.POWDER;
    }

    private static void requireCell(ItemStack stack) {
        require(stack.is(TechChemistry.FLUID_CELL.get()), "mixture.command.creative_tank");
    }

    static void clear(ItemStack stack) {
        stack.remove(MixtureComponent.BATCH.get());
        stack.remove(DataComponents.DYED_COLOR);
        stack.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
    }

    static void write(ItemStack stack, MixtureBatch batch, ChemistryData data) {
        stack.set(MixtureComponent.BATCH.get(), batch);
        stack.set(DataComponents.DYED_COLOR, new DyedItemColor(data.baseTint(batch), false));
        stack.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
    }

    private static Command<CommandSourceStack> safe(Command<CommandSourceStack> command) {
        return context -> {
            try {
                return command.run(context);
            } catch (IllegalArgumentException | ArithmeticException e) {
                String message = e instanceof ArithmeticException ? "mixture.error.overflow" : e.getMessage();
                context.getSource().sendFailure(message != null && message.startsWith("mixture.")
                        ? Component.translatable(message) : Component.literal(String.valueOf(message)));
                return 0;
            }
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
