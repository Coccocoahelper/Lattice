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
 * The trap menu: one item per trap, showing its description and the price at the team's current queue depth.
 * A click queues it for the team (up to three) and re-opens the refreshed menu.
 */
public final class TrapMenu {

    public record Entry(BedwarsGame game, String team, Traps trap) { }

    private static final Map<Inventory, Map<Integer, Entry>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Entry>>();

    private static final int[] SLOTS = {10, 12, 14, 16};

    private TrapMenu() { }

    public static Inventory build(BedwarsGame game, String team) {
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW, Component.text("Traps"));
        Map<Integer, Entry> at = new LinkedHashMap<Integer, Entry>();
        Traps[] all = Traps.values();
        int cost = game.trapCost(team);
        for (int i = 0; i < all.length && i < SLOTS.length; i++) {
            Traps t = all[i];
            inv.setItemStack(SLOTS[i], ItemStack.of(Material.TRIPWIRE_HOOK)
                    .withCustomName(Component.text(t.displayName, NamedTextColor.GREEN))
                    .withLore(Component.text(t.description, NamedTextColor.GRAY),
                            Component.text("Queued: " + game.queuedTraps(team) + "/" + Traps.MAX_QUEUE,
                                    NamedTextColor.YELLOW),
                            Component.text(cost + " diamonds", NamedTextColor.AQUA)));
            at.put(SLOTS[i], new Entry(game, team, t));
        }
        MENUS.put(inv, at);
        return inv;
    }

    public static Entry entryAt(Inventory inv, int slot) {
        Map<Integer, Entry> at = MENUS.get(inv);
        return at == null ? null : at.get(slot);
    }
}
