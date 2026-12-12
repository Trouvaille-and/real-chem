package tech.chemistry;

import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;

final class MaterialBookMenu extends AbstractContainerMenu {
    private static final int INDEX_BITS = 12;
    private static final int INDEX_MASK = (1 << INDEX_BITS) - 1;
    private static final int SALT_BUTTON = 1 << (INDEX_BITS * 2);

    enum Shape { POWDER, INGOT, NUGGET, BLOCK, TANK }

    record Entry(String id, String name, String formula, String phase, int categories, int charge) {
        boolean supports(Shape shape) {
            return charge == 0 && (shape == Shape.TANK || phase.equals("solid"));
        }
    }

    private List<Entry> entries;
    private List<Entry> anions;
    private List<Entry> cations;

    static MaterialBookMenu client(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        return new MaterialBookMenu(id, List.of(), List.of());
    }

    MaterialBookMenu(int id, List<Entry> entries, List<Entry> ions) {
        super(TechChemistry.MATERIAL_BOOK_MENU.get(), id);
        receive(entries, ions);
    }

    List<Entry> entries() { return entries; }
    List<Entry> anions() { return anions; }
    List<Entry> cations() { return cations; }

    void receive(List<Entry> rows, List<Entry> ions) {
        entries = List.copyOf(rows);
        anions = ions.stream().filter(ion -> ion.charge() < 0).limit(INDEX_MASK + 1).toList();
        cations = ions.stream().filter(ion -> ion.charge() > 0).limit(INDEX_MASK + 1).toList();
    }

    static int saltButton(int anion, int cation) {
        if (anion < 0 || anion > INDEX_MASK || cation < 0 || cation > INDEX_MASK)
            throw new IllegalArgumentException("Invalid salt ion selection");
        return SALT_BUTTON | (anion << INDEX_BITS) | cation;
    }

    @Override public boolean stillValid(Player player) {
        return player.isCreative() && (player.getMainHandItem().is(TechChemistry.MATERIAL_BOOK.get())
                || player.getOffhandItem().is(TechChemistry.MATERIAL_BOOK.get()));
    }

    @Override public boolean clickMenuButton(Player player, int selection) {
        if (!stillValid(player) || selection < 0) return false;
        if (selection >= SALT_BUTTON) {
            if (selection >= SALT_BUTTON * 2) return false;
            return grantSalt(player, (selection >> INDEX_BITS) & INDEX_MASK, selection & INDEX_MASK);
        }
        int index = selection / Shape.values().length;
        if (index >= entries.size()) return false;
        var entry = entries.get(index);
        var shape = Shape.values()[selection % Shape.values().length];
        var live = TechChemistry.DATA.substance(entry.id());
        if (!entry.supports(shape) || !ChemistryData.ordinaryBookMaterial(live) || !entry.phase().equals(live.phase())) return false;
        return grant(player, MixtureItems.sample(live, shape));
    }

    private boolean grantSalt(Player player, int anionIndex, int cationIndex) {
        if (anionIndex >= anions.size() || cationIndex >= cations.size()) return false;
        var anion = anions.get(anionIndex);
        var cation = cations.get(cationIndex);
        var liveAnion = TechChemistry.DATA.substance(anion.id());
        var liveCation = TechChemistry.DATA.substance(cation.id());
        if (liveAnion == null || liveCation == null || liveAnion.charge() != anion.charge() || liveCation.charge() != cation.charge())
            return false;
        var powder = SaltMixtures.pair(anion.id(), anion.charge(), cation.id(), cation.charge(), MixtureBatch.POWDER_VOLUME);
        var precipitate = TechChemistry.DATA.bookPrecipitate(anion.id(), cation.id(), powder.components());
        var product = precipitate == null ? powder : MixtureBatch.pure(MixtureBatch.Form.POWDER,
                MixtureBatch.POWDER_VOLUME, precipitate);
        return grant(player, MixtureItems.powder(product, 1));
    }

    private static boolean grant(Player player, ItemStack sample) {
        if (sample.isEmpty()) return false;
        // Inventory.add may discard the remainder in creative mode when every slot is occupied.
        var remaining = ItemHandlerHelper.insertItemStacked(
                new PlayerMainInvWrapper(player.getInventory()), sample, false);
        if (remaining.isEmpty()) return true;
        player.displayClientMessage(Component.translatable("mixture.book.inventory_full"), true);
        return false;
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
}
