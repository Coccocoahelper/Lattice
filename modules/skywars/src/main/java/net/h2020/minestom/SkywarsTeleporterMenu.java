package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** SkyWars spectator "Teleporter" compass: one head per alive player. */
final class SkywarsTeleporterMenu {

    private static final Map<Inventory, Map<Integer, UUID>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, UUID>>();

    private SkywarsTeleporterMenu() { }

    static Inventory build(SkywarsGame game) {
        int rows = Math.max(1, Math.min(6, (game.alive().size() + 8) / 9));
        InventoryType type = switch (rows) {
            case 1 -> InventoryType.CHEST_1_ROW;
            case 2 -> InventoryType.CHEST_2_ROW;
            case 3 -> InventoryType.CHEST_3_ROW;
            case 4 -> InventoryType.CHEST_4_ROW;
            case 5 -> InventoryType.CHEST_5_ROW;
            default -> InventoryType.CHEST_6_ROW;
        };
        Inventory inv = new Inventory(type, Component.text("Teleporter"));
        Map<Integer, UUID> targets = new LinkedHashMap<Integer, UUID>();
        int slot = 0;
        for (UUID id : game.alive()) {
            if (slot >= rows * 9) break;
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p == null) continue;
            inv.setItemStack(slot, ItemStack.of(Material.PLAYER_HEAD)
                    .withCustomName(Component.text(p.getUsername(), NamedTextColor.WHITE))
                    .withLore(Component.text("Health: " + (int) Math.ceil(p.getHealth()) + "\u2764",
                                    NamedTextColor.GRAY),
                            Component.text("Kills: " + game.kills(id), NamedTextColor.GRAY),
                            Component.text(""),
                            Component.text("Click to spectate!", NamedTextColor.YELLOW)));
            targets.put(slot, id);
            slot++;
        }
        MENUS.put(inv, targets);
        return inv;
    }

    static boolean isMenu(Inventory inv) { return MENUS.containsKey(inv); }

    static boolean click(Player viewer, Inventory inv, int slot) {
        Map<Integer, UUID> targets = MENUS.remove(inv);
        if (targets == null) return false;
        UUID id = targets.get(slot);
        if (id == null) return true;
        Player target = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        if (target == null) {
            viewer.sendMessage(Component.text("\u00a7cThat player is no longer online."));
            return true;
        }
        viewer.closeInventory();
        viewer.teleport(target.getPosition());
        viewer.spectate(target);
        return true;
    }
}
