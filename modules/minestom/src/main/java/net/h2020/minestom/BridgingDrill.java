package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;

/**
 * The bridging practice drill, ported from the Bukkit {@code BridgeDrill}: a start pad, a void gap and a far
 * platform. The gap starts at 10 blocks and grows by two after every crossing (up to 22), so the drill measures
 * holding speed when the gap is long. Straight or diagonal.
 *
 * <p>The arena matches the Bukkit one: the pad runs from behind the spawn up to the spawn block, so the block the
 * player stands on is the last solid one before the void; the far platform is a 3x3 (radius 2) with a glowstone
 * marker on top.
 */
public final class BridgingDrill {

    public static final int START_LENGTH = 10;
    public static final int MAX_LENGTH = 22;
    public static final int GROWTH = 2;
    public static final int START_X = 0;

    private final boolean diagonal;
    private int length = START_LENGTH;
    private int endX;

    public BridgingDrill(boolean diagonal) { this.diagonal = diagonal; }

    public int length() { return length; }
    public int endX() { return endX; }
    /** Blocks a bridge across the current gap needs (the Bukkit gapBlocks). */
    public int gapBlocks() { return length + 1; }
    public boolean diagonal() { return diagonal; }

    private int fz() { return diagonal ? length : 0; }

    /** Lay the arena for the current length: start pad, lip behind it, far platform and its marker. */
    public void build(Instance instance) {
        for (int x = START_X - 3; x <= START_X; x++)
            for (int z = -1; z <= 1; z++)
                for (int y = 63; y <= 64; y++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        // lip behind the spawn: rim around (startX-3, 0), radius 1, one high
        for (int d = -1; d <= 1; d++) {
            instance.setBlock(START_X - 4, 65, d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(START_X - 2, 65, d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(START_X - 3 + d, 65, -1, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(START_X - 3 + d, 65, 1, Block.fromKey("minecraft:stone_bricks"));
        }
        int ex = START_X + length + 1;
        int fz = fz();
        for (int x = ex - 2; x <= ex + 2; x++)
            for (int z = fz - 2; z <= fz + 2; z++)
                for (int y = 63; y <= 64; y++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        instance.setBlock(ex, 65, fz, Block.fromKey("minecraft:glowstone"));
        endX = ex;
    }

    /** True when a position is on the far platform (the Bukkit nearFinish: within 2 in x and z, at or above y 64). */
    public boolean nearFinish(Pos l) {
        return Math.abs(l.blockX() - endX) <= 2 && Math.abs(l.blockZ() - fz()) <= 2 && l.y() >= 64;
    }

    /** The gap grows by two after a crossing, capped at 22; returns the new length. */
    public int grow() {
        length = Math.min(MAX_LENGTH, length + GROWTH);
        return length;
    }

    /** The drill kit: 128 sandstone to bridge with and a wooden pickaxe, the Bukkit kit(). */
    public void applyKit(net.minestom.server.inventory.PlayerInventory inv) {
        inv.setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.SANDSTONE, 128));
        inv.setItemStack(1, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.WOODEN_PICKAXE));
    }
}
