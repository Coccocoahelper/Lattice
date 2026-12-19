package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The fireball-jump practice drill, from the Bukkit {@code FireballJumpDrill}: two sandstone platforms with a
 * 7-block gap between them and a rim on the far side - the only way across is a good fireball jump.
 *
 * <p>Ported so far: the arena, the spawn and landing points, the kit (16 fire charges, 16 sandstone) and the
 * landing test. Scoring (crossings, boosts, best time) and the fireball launch are not wired yet.
 */
public final class FireballJumpDrill {

    public static final int GAP = 7;
    public static final int PLATFORM = 3;
    public static final int FAR_Z = -(GAP + PLATFORM * 2);   // -13

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 0f, 0f); }
    public Pos landing() { return new Pos(0.5, 65, FAR_Z + 0.5, 0f, 0f); }

    /** Two sandstone platforms (radius 3, two blocks thick), a 7-block gap and a one-high rim on the far one. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++) {
            for (int x = -PLATFORM; x <= PLATFORM; x++)
                for (int z = -PLATFORM; z <= PLATFORM; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
            for (int x = -PLATFORM; x <= PLATFORM; x++)
                for (int z = FAR_Z - PLATFORM; z <= FAR_Z + PLATFORM; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        }
        // rim on the far side: the square's edge at y 65 (skipping the corners, like the Bukkit rim)
        for (int d = -PLATFORM; d <= PLATFORM; d++) {
            instance.setBlock(d, 65, FAR_Z - PLATFORM, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(d, 65, FAR_Z + PLATFORM, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(-PLATFORM, 65, FAR_Z + d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(PLATFORM, 65, FAR_Z + d, Block.fromKey("minecraft:stone_bricks"));
        }
    }

    /** The Bukkit kit(): 16 fire charges in slot 0, 16 sandstone in slot 8. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(0, ItemStack.of(Material.FIRE_CHARGE, 16));
        inv.setItemStack(8, ItemStack.of(Material.SANDSTONE, 16));
    }

    /**
     * True when a position is on the far platform - the Bukkit test: z <= FAR_Z + PLATFORM + 0.5 (and the caller
     * also checks the player is on the ground).
     */
    public boolean onFarSide(Pos p) {
        return p.z() <= FAR_Z + PLATFORM + 0.5;
    }
}
