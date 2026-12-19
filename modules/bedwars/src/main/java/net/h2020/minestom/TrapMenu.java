package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The trap menu: one item per trap, showing its description and the price at the team's current queue depth.
 * A click queues it for the team (up to three) and re-opens the refreshed menu.
 */
public final class TrapMenu {

    public record Entry(BedwarsGame game, String team, Traps trap) { }

    private static final Map<Inventory, Map<Integer, Entry>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Entry>>();

    private static final int[] SLOTS = {14, 15, 16, 23};

    private TrapMenu() { }

    public static Inventory build(BedwarsGame game, String team) {
        return build(game, team, 0);
    }

    public static Inventory build(BedwarsGame game, String team, int diamonds) {
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW, Component.text("Traps"));
        Map<Integer, Entry> at = new LinkedHashMap<Integer, Entry>();
        Traps[] all = Traps.values();
        for (int i = 0; i < all.length && i < SLOTS.length; i++) {
            Traps t = all[i];
            inv.setItemStack(SLOTS[i], icon(game, team, t, diamonds));
            at.put(SLOTS[i], new Entry(game, team, t));
        }
        MENUS.put(inv, at);
        return inv;
    }

    /** The Bukkit trap icon: description, cost at the queue depth, queue-full / afford line. */
    public static ItemStack icon(BedwarsGame game, String team, Traps t, int diamonds) {
        int queued = game.queuedTraps(team);
        int cost = Traps.cost(queued);
        boolean full = queued >= Traps.MAX_QUEUE;
        boolean afford = !full && diamonds >= cost;
        java.util.List<Component> lore = new java.util.ArrayList<Component>();
        lore.add(Component.text(t.description, NamedTextColor.GRAY));
        lore.add(Component.text(""));
        lore.add(Component.text("Cost: " + UpgradeMenu.diamonds(cost), NamedTextColor.GRAY));
        lore.add(Component.text(""));
        if (full) lore.add(Component.text("Trap queue full!", NamedTextColor.RED));
        else if (afford) lore.add(Component.text("Click to purchase!", NamedTextColor.YELLOW));
        else lore.add(Component.text("You don't have enough Diamonds!", NamedTextColor.RED));
        return ItemStack.of(t.icon)
                .withCustomName(Component.text(t.displayName, afford ? NamedTextColor.GREEN : NamedTextColor.RED))
                .withLore(lore);
    }

    public static boolean isMenu(Inventory inv) { return inv != null && MENUS.containsKey(inv); }

    public static Entry entryAt(Inventory inv, int slot) {
        Map<Integer, Entry> at = MENUS.get(inv);
        return at == null ? null : at.get(slot);
    }
}
