package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The item shop as a chest menu.
 *
 * <p>A single shared inventory: the layout is static (it is the catalogue, not per-player state), and a click is
 * answered by {@link Shop#buy} against the clicking player's own inventory. One row per category keeps the grid
 * readable without a second screen.
 *
 * <p>This Minestom version's InventoryClickEvent is not cancellable, so the slot is restored after every click - the
 * display stack would otherwise be picked up and the menu would empty itself as people shopped.
 */
public final class ShopMenu {

    private static final Inventory INVENTORY = new Inventory(InventoryType.CHEST_6_ROW,
            Component.text("Item Shop", NamedTextColor.DARK_GRAY));
    private static final Map<Integer, ShopItem> BY_SLOT = new LinkedHashMap<Integer, ShopItem>();
    private static final Map<Integer, ItemStack> DISPLAY = new LinkedHashMap<Integer, ItemStack>();

    static {
        int slot = 0;
        for (ShopItem item : ShopItem.values()) {
            if (slot >= 54) break;
            ItemStack stack = ItemStack.of(item.material, 1)
                    .withCustomName(Component.text(pretty(item), NamedTextColor.GREEN))
                    .withLore(Component.text(item.cost + " " + item.currency.name().toLowerCase() + " for "
                            + item.amount, NamedTextColor.GRAY));
            BY_SLOT.put(slot, item);
            DISPLAY.put(slot, stack);
            INVENTORY.setItemStack(slot, stack);
            slot++;
        }
    }

    private ShopMenu() { }

    /** The shared shop inventory. */
    public static Inventory inventory() { return INVENTORY; }

    /** The item at a menu slot, or null. */
    public static ShopItem itemAt(int slot) { return BY_SLOT.get(slot); }

    /** Put the display stack back so a click cannot take it out of the menu. */
    public static void restore(int slot) {
        if (DISPLAY.containsKey(slot)) INVENTORY.setItemStack(slot, DISPLAY.get(slot));
    }

    /** WOOL -> "Wool", IRON_SWORD -> "Iron Sword". */
    static String pretty(ShopItem item) {
        String[] words = item.name().split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.charAt(0)).append(w.substring(1).toLowerCase(java.util.Locale.ROOT));
        }
        return sb.toString();
    }
}
