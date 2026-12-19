package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The team-upgrades menu: one item per upgrade, showing the current tier and the price of the next.
 *
 * <p>Built per open because the content is the team's own state (a level changes what the item says). The click
 * carries the inventory, and the inventory carries the team and game it was built for.
 */
public final class UpgradeMenu {

    public record Entry(BedwarsGame game, String team, Upgrades upgrade) { }

    private static final Map<Inventory, Map<Integer, Entry>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Entry>>();

    private static final int[] SLOTS = {10, 11, 12, 14, 15, 16};

    private UpgradeMenu() { }

    /** Build the menu for a team of a game. */
    public static Inventory build(BedwarsGame game, String team) {
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW, Component.text("Team Upgrades"));
        Map<Integer, Entry> at = new LinkedHashMap<Integer, Entry>();
        Upgrades[] all = Upgrades.values();
        for (int i = 0; i < all.length && i < SLOTS.length; i++) {
            Upgrades u = all[i];
            int level = game.upgradeLevel(team, u);
            int cost = game.nextUpgradeCost(team, u, false);
            inv.setItemStack(SLOTS[i], ItemStack.of(Material.DIAMOND)
                    .withCustomName(Component.text(u.displayName, NamedTextColor.GREEN))
                    .withLore(Component.text(u.description, NamedTextColor.GRAY),
                            Component.text("Tier " + level + "/" + u.maxLevel(), NamedTextColor.YELLOW),
                            Component.text(cost < 0 ? "Maxed" : cost + " diamonds", NamedTextColor.AQUA)));
            at.put(SLOTS[i], new Entry(game, team, u));
        }
        MENUS.put(inv, at);
        return inv;
    }

    /** The upgrade at a clicked slot of one of our menus, or null. */
    public static Entry entryAt(Inventory inv, int slot) {
        Map<Integer, Entry> at = MENUS.get(inv);
        return at == null ? null : at.get(slot);
    }
}
