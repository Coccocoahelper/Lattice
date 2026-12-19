package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The game-sense practice drill, from the Bukkit {@code GameSenseDrill}: a square sandstone pad with a two-high
 * rim and a book in slot 4. Bed trades, 2v1s, height fights and resource calls are graded with the reason in the
 * Bukkit drill; the question flow is not ported yet.
 */
public final class GameSenseDrill {

    public static final int PAD_RADIUS = 4;

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 0f, 0f); }

    /** Sandstone platform (radius 4) with a two-high stone-brick rim around it. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++)
            for (int x = -PAD_RADIUS; x <= PAD_RADIUS; x++)
                for (int z = -PAD_RADIUS; z <= PAD_RADIUS; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        for (int d = -PAD_RADIUS; d <= PAD_RADIUS; d++)
            for (int y = 65; y <= 66; y++) {
                instance.setBlock(d, y, -PAD_RADIUS, Block.fromKey("minecraft:stone_bricks"));
                instance.setBlock(d, y, PAD_RADIUS, Block.fromKey("minecraft:stone_bricks"));
                instance.setBlock(-PAD_RADIUS, y, d, Block.fromKey("minecraft:stone_bricks"));
                instance.setBlock(PAD_RADIUS, y, d, Block.fromKey("minecraft:stone_bricks"));
            }
    }

    /** A book in slot 4. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(4, ItemStack.of(Material.BOOK));
    }
}
