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

    private static final int[] SLOTS = {10, 11, 12, 13, 19, 20, 21};

    private UpgradeMenu() { }

    /** Build the menu for a team of a game. */
    public static Inventory build(BedwarsGame game, String team) {
        return build(game, team, 0);
    }

    /** Build the menu for a team of a game with the viewer's diamond count for the afford line. */
    public static Inventory build(BedwarsGame game, String team, int diamonds) {
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW, Component.text("Upgrades & Traps"));
        Map<Integer, Entry> at = new LinkedHashMap<Integer, Entry>();
        Upgrades[] all = Upgrades.values();
        for (int i = 0; i < all.length && i < SLOTS.length; i++) {
            Upgrades u = all[i];
            inv.setItemStack(SLOTS[i], icon(game, team, u, diamonds));
            at.put(SLOTS[i], new Entry(game, team, u));
        }
        MENUS.put(inv, at);
        return inv;
    }

    /** The Bukkit upgrade icon: description, every tier with its price, owned/afford state, tiered amount. */
    public static ItemStack icon(BedwarsGame game, String team, Upgrades u, int diamonds) {
        int level = game.upgradeLevel(team, u);
        boolean maxed = level >= u.maxLevel();
        int next = Math.min(level + 1, u.maxLevel());
        boolean big = game.bigMode();
        int cost = u.cost(next, big);
        boolean afford = !maxed && diamonds >= cost;
        java.util.List<Component> lore = new java.util.ArrayList<Component>();
        lore.add(Component.text(u.description, NamedTextColor.GRAY));
        lore.add(Component.text(""));
        String name;
        if (u.maxLevel() == 1) {
            lore.add(Component.text("Cost: " + diamonds(cost), NamedTextColor.GRAY));
            name = u.displayName;
        } else {
            for (int t = 1; t <= u.maxLevel(); t++) {
                lore.add(Component.text("Tier " + t + ": " + u.tierNames[t - 1] + ", " + diamonds(u.cost(t, big)),
                        t <= level ? NamedTextColor.GREEN : NamedTextColor.GRAY));
            }
            name = u == Upgrades.FORGE ? Upgrades.FORGE_NAMES[next - 1] : u.displayName + " " + roman(next);
        }
        lore.add(Component.text(""));
        if (maxed) lore.add(Component.text(u.maxLevel() == 1 ? "UNLOCKED" : "MAXED!", NamedTextColor.GREEN));
        else if (afford) lore.add(Component.text("Click to purchase!", NamedTextColor.YELLOW));
        else lore.add(Component.text("You don't have enough Diamonds!", NamedTextColor.RED));
        return ItemStack.of(u.icon, Math.max(1, Math.min(level + 1, u.maxLevel())))
                .withCustomName(Component.text(name, (maxed || afford) ? NamedTextColor.GREEN : NamedTextColor.RED))
                .withLore(lore)
                .with(net.minestom.server.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, level > 0);
    }

    public static String diamonds(int n) {
        return n + (n == 1 ? " Diamond" : " Diamonds");
    }

    private static String roman(int n) {
        return n <= 1 ? "I" : n == 2 ? "II" : n == 3 ? "III" : n == 4 ? "IV" : String.valueOf(n);
    }


    /** The upgrade at a clicked slot of one of our menus, or null. */
    public static boolean isMenu(Inventory inv) { return inv != null && MENUS.containsKey(inv); }

    public static Entry entryAt(Inventory inv, int slot) {
        Map<Integer, Entry> at = MENUS.get(inv);
        return at == null ? null : at.get(slot);
    }
}
