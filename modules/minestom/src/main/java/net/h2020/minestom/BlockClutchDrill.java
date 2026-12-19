package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The block-clutching practice drill, from the Bukkit {@code BlockClutchDrill}: a wide sandstone ledge (11 x 9, two
 * blocks thick at y 70-71), the spawn at its lip facing -X, and a kit of wool and sandstone - blocks and nothing
 * else, because the drill is the clutch, not the fight.
 *
 * <p>Ported so far: the ledge, the spawn and the kit. The knocks that push the player off the lip and the clutch
 * scoring are not wired yet.
 */
public final class BlockClutchDrill {

    public static final int PLATFORM_Y = 72;

    public Pos spawn() { return new Pos(1.5, PLATFORM_Y, 0.5, 270f, 0f); }

    /** Floor 11 x 9 (x -8..2, z -4..4) at y 71 with one block of body under it at y 70. */
    public void build(Instance instance) {
        for (int y = PLATFORM_Y - 2; y <= PLATFORM_Y - 1; y++)
            for (int x = -8; x <= 2; x++)
                for (int z = -4; z <= 4; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
    }

    /** Slot 0 wool x64, slot 1 sandstone x64. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(0, ItemStack.of(Material.WHITE_WOOL, 64));
        inv.setItemStack(1, ItemStack.of(Material.SANDSTONE, 64));
    }
}
