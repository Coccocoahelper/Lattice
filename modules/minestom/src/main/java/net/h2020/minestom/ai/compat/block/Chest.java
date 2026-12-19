package net.h2020.minestom.ai.compat.block;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.inventory.Inventory;

/** Chest marker: the compat view does not expose a live container inventory yet. */
public class Chest extends Block {
    private final Inventory inventory = new Inventory(27);
    public Chest(World world, int x, int y, int z) { super(world, x, y, z); }
    public Inventory getBlockInventory() { return inventory; }
    public Inventory getInventory() { return inventory; }
}
