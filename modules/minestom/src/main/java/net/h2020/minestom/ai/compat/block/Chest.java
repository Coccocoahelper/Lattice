package net.h2020.minestom.ai.compat.block;

import net.h2020.minestom.ContainerLookup;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.inventory.Inventory;
import net.h2020.minestom.ai.compat.inventory.ItemStack;

/** A chest block: reads the live container behind it when a game has one, else an empty compat inventory. */
public class Chest extends Block {
    private final Inventory inventory = new Inventory(27);
    public Chest(World world, int x, int y, int z) { super(world, x, y, z); }
    public Inventory getBlockInventory() { return live(); }
    public Inventory getInventory() { return live(); }

    private Inventory live() {
        if (world == null) return inventory;
        net.minestom.server.inventory.AbstractInventory real =
                ContainerLookup.containerAt(world.instance(), x, y, z, null);
        if (real == null) return inventory;
        Inventory out = new Inventory(real.getSize());
        for (int i = 0; i < real.getSize(); i++) out.setItem(i, ItemStack.fromMinestom(real.getItemStack(i)));
        return out;
    }
}
