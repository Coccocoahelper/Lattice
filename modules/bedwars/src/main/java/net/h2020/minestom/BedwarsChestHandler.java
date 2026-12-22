package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.minestom.server.coordinate.Point;
import net.minestom.server.instance.block.BlockHandler;
import net.minestom.server.inventory.Inventory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-block chest inventories for Bed Wars: every chest block in an arena is a real openable container bound to its
 * block position (mirrors Spigot's Chest block state), not a team-wide virtual inventory. The Bed Wars interaction
 * listener still owns the punch-to-deposit / ownership rules and cancels the event before this handler runs; this
 * handler covers direct block interaction paths and gives bots the same position-keyed inventory.
 */
public final class BedwarsChestHandler implements BlockHandler {

    private static final Key KEY = Key.key("h2020", "bedwars_chest");

    private final BedwarsGame game;
    private final Map<String, Inventory> byPosition = new ConcurrentHashMap<String, Inventory>();

    BedwarsChestHandler(BedwarsGame game) {
        this.game = game;
    }

    private static String id(int x, int y, int z) { return x + "," + y + "," + z; }

    /** Bind an inventory to a chest block position (keeping an existing one). */
    public Inventory putIfAbsent(int x, int y, int z, Inventory inventory) {
        return byPosition.putIfAbsent(id(x, y, z), inventory);
    }

    public Inventory getAt(int x, int y, int z) {
        return byPosition.get(id(x, y, z));
    }

    public Inventory getOrCreate(int x, int y, int z) {
        return byPosition.computeIfAbsent(id(x, y, z), k ->
                new Inventory(net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "Chest"));
    }

    public Inventory remove(int x, int y, int z) {
        return byPosition.remove(id(x, y, z));
    }

    public void clear() { byPosition.clear(); }

    public int count() { return byPosition.size(); }

    @Override public Key getKey() { return KEY; }

    @Override public boolean onInteract(Interaction interaction) {
        if (game == null) return false;
        Point p = interaction.getBlockPosition();
        int x = p.blockX(), y = p.blockY(), z = p.blockZ();
        if (!game.canUseChest(interaction.getPlayer(), x, y, z)) return false;
        Inventory inv = getOrCreate(x, y, z);
        interaction.getPlayer().openInventory(inv);
        return true;
    }
}
