package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.minestom.server.coordinate.Point;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.instance.block.BlockHandler;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Block handler for the SkyWars chests: a right-click on one opens the inventory filled for that position.
 *
 * <p>One handler instance is shared by every chest of a game and looks the inventory up by block position, because a
 * Minestom block carries no inventory of its own - the block handler and this map are what tie the block to its
 * contents.
 */
public final class ChestHandler implements BlockHandler {

    private static final Key KEY = Key.key("h2020", "chest");

    private final Map<String, Inventory> byPosition = new ConcurrentHashMap<String, Inventory>();

    private static String id(int x, int y, int z) { return x + "," + y + "," + z; }

    /** Bind an inventory to a chest block position. */
    public void put(int x, int y, int z, Inventory inventory) { byPosition.put(id(x, y, z), inventory); }

    /** The inventory bound to a chest block position, or null. */
    public Inventory getAt(int x, int y, int z) { return byPosition.get(id(x, y, z)); }

    /** The chest is gone: takes its inventory out. */
    public Inventory remove(int x, int y, int z) { return byPosition.remove(id(x, y, z)); }

    @Override public Key getKey() { return KEY; }

    @Override public boolean onInteract(Interaction interaction) {
        Point p = interaction.getBlockPosition();
        Inventory inv = byPosition.get(id(p.blockX(), p.blockY(), p.blockZ()));
        if (inv == null) return false;
        interaction.getPlayer().openInventory(inv);
        return true;
    }

    public int count() { return byPosition.size(); }
}
