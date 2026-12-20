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
 * The Bukkit "Upgrades & Traps" 5-row shop: six upgrades, four traps, the separator bar and the three-slot trap
 * queue display. One menu serves the team-upgrades NPC, like {@code UpgradeShop}.
 */
public final class UpgradeShopMenu {

    public record Entry(BedwarsGame game, String team, Upgrades upgrade, Traps trap) { }

    private static final Map<Inventory, Map<Integer, Entry>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Entry>>();

    private static final int[] UPGRADE_SLOTS = {10, 11, 12, 13, 19, 20, 21};
    private static final int[] TRAP_SLOTS = {14, 15, 16, 23};
    private static final int[] QUEUE_SLOTS = {39, 40, 41};

    private UpgradeShopMenu() { }

    public static Inventory build(BedwarsGame game, String team, int diamonds) {
        Inventory inv = new Inventory(InventoryType.CHEST_5_ROW, Component.text("Upgrades & Traps"));
        Map<Integer, Entry> at = new LinkedHashMap<Integer, Entry>();
        Upgrades[] ups = Upgrades.values();
        for (int i = 0; i < ups.length && i < UPGRADE_SLOTS.length; i++) {
            Upgrades u = ups[i];
            inv.setItemStack(UPGRADE_SLOTS[i], UpgradeMenu.icon(game, team, u, diamonds));
            at.put(UPGRADE_SLOTS[i], new Entry(game, team, u, null));
        }
        Traps[] traps = Traps.values();
        for (int i = 0; i < traps.length && i < TRAP_SLOTS.length; i++) {
            Traps t = traps[i];
            inv.setItemStack(TRAP_SLOTS[i], TrapMenu.icon(game, team, t, diamonds));
            at.put(TRAP_SLOTS[i], new Entry(game, team, null, t));
        }
        for (int i = 27; i < 36; i++) {
            inv.setItemStack(i, ItemStack.of(Material.GRAY_STAINED_GLASS_PANE)
                    .withCustomName(Component.text("\u00a78\u2b06 \u00a77Purchasable"))
                    .withLore(Component.text("\u00a78\u2b07 \u00a77Traps Queue")));
        }
        for (int i = 0; i < QUEUE_SLOTS.length; i++) {
            String head = "Trap #" + (i + 1) + ": ";
            if (i < game.queuedTraps(team)) {
                Traps t = game.trapAt(team, i);
                inv.setItemStack(QUEUE_SLOTS[i], ItemStack.of(t == null ? Material.TRIPWIRE_HOOK : t.icon)
                        .withCustomName(Component.text(head + (t == null ? "" : t.displayName), NamedTextColor.GREEN))
                        .withLore(Component.text(t == null ? "" : t.description, NamedTextColor.GRAY)));
            } else {
                int cost = Traps.cost(game.queuedTraps(team));
                inv.setItemStack(QUEUE_SLOTS[i], ItemStack.of(Material.CYAN_STAINED_GLASS)
                        .withCustomName(Component.text(head + "No Trap!", NamedTextColor.RED))
                        .withLore(Component.text("The first enemy to walk into your base will trigger this trap!",
                                        NamedTextColor.GRAY),
                                Component.text(""),
                                Component.text("Purchasing a trap will queue it here. Its cost will scale based on the "
                                        + "number of traps queued.", NamedTextColor.GRAY),
                                Component.text(""),
                                Component.text("Next trap: " + UpgradeMenu.diamonds(cost), NamedTextColor.GRAY)));
            }
        }
        MENUS.put(inv, at);
        return inv;
    }

    public static boolean isMenu(Inventory inv) { return inv != null && MENUS.containsKey(inv); }

    public static Entry entryAt(Inventory inv, int slot) {
        Map<Integer, Entry> at = MENUS.get(inv);
        return at == null ? null : at.get(slot);
    }
}
