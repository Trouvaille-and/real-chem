package tech.chemistry;

import java.math.BigDecimal;
import java.math.RoundingMode;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MixtureContainers {
    private static final int BUCKET_VOLUME = FluidType.BUCKET_VOLUME;
    private static final BigDecimal CAPABILITY_CAPACITY = BigDecimal.valueOf(Integer.MAX_VALUE);
    private static final ResourceLocation CREATE_TANK = ResourceLocation.fromNamespaceAndPath("create", "fluid_tank");
    private static final ResourceLocation CREATE_CREATIVE_TANK = ResourceLocation.fromNamespaceAndPath("create", "creative_fluid_tank");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TechChemistry.MOD_ID);
    private static final java.util.function.Supplier<Item> BUCKET = ITEMS.registerSimpleItem("mixture_bucket",
            new Item.Properties().stacksTo(1).craftRemainder(Items.BUCKET));

    private MixtureContainers() {}

    public static Item bucket() { return BUCKET.get(); }

    static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(MixtureContainers::registerCapabilities);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, MixtureContainers::useTank);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.FluidHandler.ITEM, (stack, ignored) -> new BucketHandler(stack), bucket());
        event.registerItem(Capabilities.FluidHandler.ITEM, (stack, ignored) -> new BulkHandler(stack), TechChemistry.FLUID_CELL.get());
    }

    public static ItemStack filledBucket(FluidStack fluid) {
        if (!MixtureFluids.isCarrier(fluid)) return ItemStack.EMPTY;
        var batch = MixtureFluids.decode(fluid.copyWithAmount(BUCKET_VOLUME));
        if (batch == null) return ItemStack.EMPTY;
        try {
            return MixtureItems.withBatch(new ItemStack(bucket()), MixtureFluids.settleInTank(batch));
        } catch (IllegalArgumentException rejected) {
            return ItemStack.EMPTY;
        }
    }

    static boolean isFilledBucket(ItemStack stack) {
        return stack.is(bucket()) || stack.is(Items.WATER_BUCKET) || stack.is(Items.LAVA_BUCKET);
    }

    static MixtureBatch contents(ItemStack stack) {
        if (stack.is(bucket()) || stack.is(TechChemistry.FLUID_CELL.get())) {
            var batch = MixtureItems.batch(stack);
            return batch != null && batch.form().isFluid() ? batch : null;
        }
        if (stack.is(Items.WATER_BUCKET)) return MixtureFluids.decode(new FluidStack(Fluids.WATER, BUCKET_VOLUME));
        if (stack.is(Items.LAVA_BUCKET)) return MixtureFluids.decode(new FluidStack(Fluids.LAVA, BUCKET_VOLUME));
        return null;
    }

    static int bucketTint(ItemStack stack, int layer) {
        if (layer != 1) return -1;
        var color = stack.get(DataComponents.DYED_COLOR);
        return 0xFF000000 | (color == null ? 0xA7BDC9 : color.rgb());
    }

    private static void useTank(PlayerInteractEvent.RightClickBlock event) {
        var level = event.getLevel();
        var pos = event.getPos();
        var block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        if (!CREATE_TANK.equals(block) && !CREATE_CREATIVE_TANK.equals(block)) return;
        var player = event.getEntity();
        var held = event.getItemStack();
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, event.getFace(), held)) return;
        var handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
        if (handler == null || !transfer(player, event.getHand(), handler)) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide()));
        event.setCanceled(true);
    }

    static boolean transfer(Player player, InteractionHand hand, IFluidHandler handler) {
        var held = player.getItemInHand(hand);
        boolean draw;
        if (held.is(Items.BUCKET)) {
            if (MixtureFluids.decode(handler.drain(BUCKET_VOLUME, FluidAction.SIMULATE)) == null) return false;
            draw = true;
        } else if (isFilledBucket(held)) {
            draw = false;
        } else if (held.is(TechChemistry.FLUID_CELL.get())) {
            draw = contents(held) == null || player.isShiftKeyDown();
        } else return false;

        var container = held.copyWithCount(1).getCapability(Capabilities.FluidHandler.ITEM);
        if (container == null) return false;
        var level = player.level();
        boolean execute = !level.isClientSide();
        var transferred = draw ? FluidUtil.tryFluidTransfer(container, handler, Integer.MAX_VALUE, execute)
                : FluidUtil.tryFluidTransfer(handler, container, Integer.MAX_VALUE, execute);
        if (transferred.isEmpty()) return false;
        if (!execute) return true;
        var returned = container.getContainer();
        if (held.getCount() == 1) {
            player.setItemInHand(hand, returned);
        } else {
            held.shrink(1);
            ItemHandlerHelper.giveItemToPlayer(player, returned);
        }
        var sound = transferred.getFluidType().getSound(transferred, draw ? SoundActions.BUCKET_FILL : SoundActions.BUCKET_EMPTY);
        if (sound != null) level.playSound(null, player.blockPosition(), sound, SoundSource.BLOCKS, 1, 1);
        return true;
    }

    private static void writeBulk(ItemStack stack, MixtureBatch next) {
        if (next == null) MixtureCommands.clear(stack);
        else MixtureCommands.write(stack, next, TechChemistry.DATA);
        var name = stack.get(DataComponents.CUSTOM_NAME);
        if (name != null && name.getContents() instanceof TranslatableContents text && text.getKey().equals("mixture.sample.tank"))
            stack.remove(DataComponents.CUSTOM_NAME);
    }

    private static final class BucketHandler implements IFluidHandlerItem {
        private ItemStack stack;

        BucketHandler(ItemStack stack) { this.stack = stack; }

        @Override public ItemStack getContainer() { return stack; }
        @Override public int getTanks() { return 1; }
        @Override public int getTankCapacity(int tank) { return tank == 0 ? BUCKET_VOLUME : 0; }

        @Override public FluidStack getFluidInTank(int tank) {
            var batch = contents(stack);
            return tank == 0 && batch != null && batch.form().isLiquid()
                    ? MixtureFluids.encode(batch, BUCKET_VOLUME) : FluidStack.EMPTY;
        }

        @Override public boolean isFluidValid(int tank, FluidStack fluid) { return false; }
        @Override public int fill(FluidStack fluid, FluidAction action) { return 0; }

        @Override public FluidStack drain(FluidStack requested, FluidAction action) {
            var available = getFluidInTank(0);
            return FluidStack.isSameFluidSameComponents(available, requested) ? drain(requested.getAmount(), action) : FluidStack.EMPTY;
        }

        @Override public FluidStack drain(int maximum, FluidAction action) {
            if (maximum < BUCKET_VOLUME || stack.getCount() != 1) return FluidStack.EMPTY;
            var available = getFluidInTank(0);
            if (action.execute() && !available.isEmpty()) stack = new ItemStack(Items.BUCKET);
            return available;
        }
    }

    private static final class BulkHandler implements IFluidHandlerItem {
        private final ItemStack stack;

        BulkHandler(ItemStack stack) { this.stack = stack; }

        @Override public ItemStack getContainer() { return stack; }
        @Override public int getTanks() { return 1; }
        @Override public int getTankCapacity(int tank) { return tank == 0 ? Integer.MAX_VALUE : 0; }
        @Override public FluidStack getFluidInTank(int tank) {
            return tank == 0 ? drain(Integer.MAX_VALUE, FluidAction.SIMULATE) : FluidStack.EMPTY;
        }

        @Override public boolean isFluidValid(int tank, FluidStack fluid) {
            var present = contents(stack);
            return tank == 0 && (present == null || present.form().isLiquid()) && MixtureFluids.decode(fluid) != null;
        }

        @Override public int fill(FluidStack resource, FluidAction action) {
            if (stack.getCount() != 1) return 0;
            var incoming = MixtureFluids.decode(resource);
            var present = contents(stack);
            if (incoming == null || present != null && !present.form().isLiquid()) return 0;
            var initial = present == null ? BigDecimal.ZERO : present.exactVolume();
            var room = CAPABILITY_CAPACITY.subtract(initial);
            if (room.signum() <= 0) return 0;
            int accepted = resource.getAmount();
            if (incoming.exactVolume().compareTo(room) > 0) {
                accepted = room.multiply(BigDecimal.valueOf(accepted)).divide(incoming.exactVolume(), 0, RoundingMode.FLOOR).intValueExact();
                if (accepted == 0) return 0;
                incoming = MixtureFluids.decode(resource.copyWithAmount(accepted));
                // A scaled basis may round when the exact quotient cannot be represented.
                if (incoming != null && incoming.exactVolume().compareTo(room) > 0)
                    incoming = MixtureFluids.decode(resource.copyWithAmount(--accepted));
                if (incoming == null || incoming.exactVolume().compareTo(room) > 0) return 0;
            }
            try {
                var next = present == null ? MixtureFluids.settleInTank(incoming) : MixtureFluids.mix(present, incoming);
                if (next == null || !next.form().isLiquid() || next.exactVolume().compareTo(CAPABILITY_CAPACITY) > 0)
                    return 0;
                if (action.execute()) writeBulk(stack, next);
                return accepted;
            } catch (IllegalArgumentException | ArithmeticException failure) {
                return 0;
            }
        }

        @Override public FluidStack drain(FluidStack requested, FluidAction action) {
            return FluidStack.isSameFluidSameComponents(getFluidInTank(0), requested)
                    ? drain(requested.getAmount(), action) : FluidStack.EMPTY;
        }

        @Override public FluidStack drain(int maximum, FluidAction action) {
            var present = contents(stack);
            if (maximum <= 0 || stack.getCount() != 1 || present == null || !present.form().isLiquid())
                return FluidStack.EMPTY;
            int amount = (int) Math.min(maximum, present.volume());
            if (amount == 0) return FluidStack.EMPTY;
            var drained = MixtureFluids.encode(present.withVolume(amount), amount);
            if (action.execute() && !drained.isEmpty()) {
                var remainder = present.exactVolume().subtract(BigDecimal.valueOf(amount));
                writeBulk(stack, remainder.signum() == 0 ? null : present.withVolume(remainder));
            }
            return drained;
        }
    }
}
