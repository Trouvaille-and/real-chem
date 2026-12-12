package tech.chemistry;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

final class PaletteMenu extends AbstractContainerMenu {
    record Choice(String id, int rgb) {}

    private final ItemStack sample;
    private final MixtureBatch material;
    private final List<Choice> choices;

    static PaletteMenu client(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        return new PaletteMenu(id, inventory.player.getOffhandItem(), PalettePayloads.readChoices(buffer));
    }

    PaletteMenu(int id, ItemStack sample, List<Choice> choices) {
        super(PaletteTool.MENU.get(), id);
        this.sample = sample.copy();
        this.material = batch(this.sample);
        this.choices = List.copyOf(choices);
    }

    static MixtureBatch batch(ItemStack sample) {
        var batch = MixtureItems.batch(sample);
        return batch == null ? MixtureContainers.contents(sample) : batch;
    }

    static List<Choice> choicesFor(ItemStack sample) {
        var batch = batch(sample);
        if (batch == null) return List.of();
        return batch.components().entrySet().stream()
                .filter(entry -> PaletteData.validId(entry.getKey()))
                .sorted(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(PaletteData.MAX_COLORS)
                .map(entry -> new Choice(entry.getKey(), TechChemistry.DATA.color(entry.getKey())))
                .toList();
    }

    List<Choice> choices() { return choices; }
    MixtureBatch sampleBatch() { return material; }

    @Override public boolean stillValid(Player player) {
        return player.isCreative() && player.getMainHandItem().is(PaletteTool.item())
                && ItemStack.matches(sample, player.getOffhandItem());
    }

    boolean save(ServerPlayer player, int choice, int rgb) {
        if (!stillValid(player) || choice < 0 || choice >= choices.size() || !PaletteColors.validColor(rgb)) return false;
        var id = choices.get(choice).id();
        var batch = batch(player.getOffhandItem());
        return batch != null && batch.components().containsKey(id) && PaletteTool.save(player.server, id, rgb);
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
}
