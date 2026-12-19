package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Spectator compass "Teleporter": a head per player still in the game; click to teleport to them. */
final class SpectatorMenu {

    private static final Map<Inventory, Map<Integer, UUID>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, UUID>>();

    private SpectatorMenu() { }

    static Inventory build(BedwarsGame g) {
        List<UUID> alive = new java.util.ArrayList<UUID>();
        for (List<UUID> team : g.teams().values())
            for (UUID id : team) if (!g.isOut(id) && !g.respawning(id)) alive.add(id);
        int rows = Math.max(1, Math.min(6, (alive.size() + 8) / 9));
        InventoryType type = switch (rows) {
            case 1 -> InventoryType.CHEST_1_ROW;
            case 2 -> InventoryType.CHEST_2_ROW;
            case 3 -> InventoryType.CHEST_3_ROW;
            case 4 -> InventoryType.CHEST_4_ROW;
            case 5 -> InventoryType.CHEST_5_ROW;
            default -> InventoryType.CHEST_6_ROW;
        };
        Inventory inv = new Inventory(type, Component.text("Teleporter"));
        Map<Integer, UUID> bySlot = new LinkedHashMap<Integer, UUID>();
        int slot = 0;
        for (UUID id : alive) {
            if (slot >= rows * 9) break;
            Player p = net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p == null) continue;
            String team = g.teamOf(id);
            ItemStack head = ItemStack.of(Material.PLAYER_HEAD)
                    .withCustomName(Component.text(TeamColors.chat(team) + p.getUsername()))
                    .withLore(Component.text("\u00a77Health: \u00a7f" + (int) Math.ceil(p.getHealth() * 5.0) + "%"),
                            Component.text("\u00a77Team: " + TeamColors.coloredName(team)),
                            Component.text(""),
                            Component.text("Click to spectate!", NamedTextColor.YELLOW));
            inv.setItemStack(slot, head);
            bySlot.put(slot, id);
            slot++;
        }
        MENUS.put(inv, bySlot);
        return inv;
    }

    static boolean isMenu(Inventory inv) { return MENUS.containsKey(inv); }

    /** Handle a click; returns true when the click was in a teleporter menu. */
    static boolean click(Player viewer, Inventory inv, int slot) {
        Map<Integer, UUID> bySlot = MENUS.remove(inv);
        if (bySlot == null) return false;
        UUID id = bySlot.get(slot);
        if (id == null) return true;
        Player target = net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        if (target == null) {
            viewer.sendMessage(Component.text("\u00a7cThat player is no longer alive!"));
            return true;
        }
        viewer.closeInventory();
        viewer.teleport(target.getPosition());
        return true;
    }
}
