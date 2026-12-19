package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.instance.Instance;
import net.minestom.server.inventory.AbstractInventory;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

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

    /**
     * Handle a click on a shop page: a category click returns that category's page for the caller to open; an item
     * click buys it (or walks the tool tier ladder) and reports the result. The display slot is restored first.
     */
    public static Inventory click(Instance instance, java.util.UUID playerId, AbstractInventory playerInventory,
                                  Page page, int slot, Consumer<String> reply) {
        restore(page, slot);
        ShopCategory cat = page.categories.get(slot);
        if (cat != null) return category(cat);
        ShopItem item = page.items.get(slot);
        if (item == null) return null;
        if (item == ShopItem.PICKAXE || item == ShopItem.AXE) {
            buyTool(instance, playerId, playerInventory, item, reply);
            return null;
        }
        boolean ok = Shop.buy(playerInventory, item);
        reply.accept(ok ? "Bought " + pretty(item)
                : "Not enough " + item.currency.name().toLowerCase() + " for " + pretty(item));
        return null;
    }

    // buying a pickaxe or axe walks the ToolTiers ladder for that player instead of handing over a flat item
    private static void buyTool(Instance instance, java.util.UUID playerId, AbstractInventory inventory,
                                ShopItem item, Consumer<String> reply) {
        boolean pick = item == ShopItem.PICKAXE;
        Object g = Games.gameAtInstance(instance);
        if (!(g instanceof BedwarsGame bw)) {
            reply.accept("Tools are bought in a Bed Wars game.");
            return;
        }
        int max = pick ? ToolTiers.PICKAXES.length : ToolTiers.AXES.length;
        if (bw.toolTier(playerId, pick) >= max) {
            reply.accept("Already at the top tier.");
            return;
        }
        net.minestom.server.item.Material currency = item.currency.material;
        if (Shop.count(inventory, currency) < item.cost) {
            reply.accept("Not enough " + item.currency.name().toLowerCase() + " for " + pretty(item));
            return;
        }
        Shop.remove(inventory, currency, item.cost);
        bw.buyTool(playerId, pick);
        ToolTiers.Tier tier = bw.tool(playerId, pick);
        String team = bw.teamOf(playerId);
        int sharp = team == null ? 0 : bw.upgradeLevel(team, Upgrades.SHARPNESS);
        inventory.addItemStack(ToolTiers.build(tier, sharp));
        reply.accept("Bought " + tier.name());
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
