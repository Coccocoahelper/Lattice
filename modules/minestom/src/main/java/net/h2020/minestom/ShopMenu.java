package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The item shop as a two-level chest menu: a home row of categories, then a page per category with its items.
 *
 * <p>Each page is its own inventory and remembers what its slots mean, so a click (which carries the inventory it
 * happened in) resolves to a category or an item without depending on which menu is open. The click event is not
 * cancellable in this Minestom version, so the caller restores the display stack after a click.
 */
public final class ShopMenu {

    /** One open page: its inventory, the items in it and the category buttons in it. */
    public static final class Page {
        public final Inventory inventory;
        public final Map<Integer, ShopItem> items = new LinkedHashMap<Integer, ShopItem>();
        public final Map<Integer, ShopCategory> categories = new LinkedHashMap<Integer, ShopCategory>();
        public final Map<Integer, ItemStack> display = new LinkedHashMap<Integer, ItemStack>();

        Page(Inventory inventory) { this.inventory = inventory; }
    }

    private static final Map<Inventory, Page> PAGES = new LinkedHashMap<Inventory, Page>();

    private ShopMenu() { }

    /** The home page: one button per shopping category. */
    public static Inventory home() {
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW, Component.text("Item Shop", NamedTextColor.DARK_GRAY));
        Page page = new Page(inv);
        int slot = 10;
        for (ShopCategory cat : ShopCategory.shopping()) {
            ItemStack icon = ItemStack.of(cat.icon)
                    .withCustomName(Component.text(cat.displayName, NamedTextColor.GREEN))
                    .withLore(Component.text("Click to browse", NamedTextColor.GRAY));
            inv.setItemStack(slot, icon);
            page.categories.put(slot, cat);
            page.display.put(slot, icon);
            slot += 2;
        }
        PAGES.put(inv, page);
        return inv;
    }

    /** A category page: every item in that category with its price. */
    public static Inventory category(ShopCategory cat) {
        Inventory inv = new Inventory(InventoryType.CHEST_6_ROW, Component.text(cat.displayName, NamedTextColor.DARK_GRAY));
        Page page = new Page(inv);
        int slot = 0;
        for (ShopItem item : ShopItem.values()) {
            if (item.category != cat || slot >= 54) continue;
            ItemStack stack = ItemStack.of(item.material, 1)
                    .withCustomName(Component.text(pretty(item), NamedTextColor.GREEN))
                    .withLore(Component.text(item.cost + " " + item.currency.name().toLowerCase() + " for "
                            + item.amount, NamedTextColor.GRAY));
            inv.setItemStack(slot, stack);
            page.items.put(slot, item);
            page.display.put(slot, stack);
            slot++;
        }
        PAGES.put(inv, page);
        return inv;
    }

    public static Page pageOf(Inventory inv) { return PAGES.get(inv); }

    /** Put the display stack back so a click cannot take it out of the menu. */
    public static void restore(Page page, int slot) {
        ItemStack s = page.display.get(slot);
        if (s != null) page.inventory.setItemStack(slot, s);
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
