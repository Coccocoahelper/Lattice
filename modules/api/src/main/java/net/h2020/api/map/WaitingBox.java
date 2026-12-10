package net.h2020.api.map;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.List;

/**
 * The Bed Wars waiting box: the glass shell a queue stands in before a game starts.
 *
 * <p>The shape is the same in every Hypixel Bed Wars arena, measured from the waiting spawn point
 * (the {@code waiting.lobby} entry, which is where the player is put):
 *
 * <ul>
 *   <li>{@link #HALF_WIDTH} blocks out on each horizontal side - a 25x25 footprint</li>
 *   <li>{@link #BELOW} blocks down to the floor</li>
 *   <li>{@link #ABOVE} blocks up to the ceiling</li>
 * </ul>
 *
 * <p>It lives in the api module, not in core, because two very different places need the same
 * geometry: the importer builds the box, and the Bed Wars module takes it down when a game starts.
 * A module cannot see core, so a shared constant has to sit in the api they both compile against.
 *
 * <p>The shell is glass with a barrier top: a player cannot leave while the countdown runs, and
 * cannot see a roof either. Because the box is GENERATED rather than part of the map, removing it is
 * position-exact - only the blocks this geometry owns are cleared, and only while they still hold a
 * box material, so an arena's own glass survives.
 */
public final class WaitingBox {

    /** Half-width, measured from the spawn column. 12 gives the 25x25 footprint Hypixel uses. */
    public static final int HALF_WIDTH = 12;
    /** Blocks below the waiting spawn that the floor sits on. */
    public static final int BELOW = 2;
    /** Blocks above the waiting spawn that the ceiling reaches. */
    public static final int ABOVE = 7;

    private WaitingBox() {}

    /** Build the box around a waiting spawn: {@code spawnY} is the player's feet, not the floor. */
    public static boolean build(World w, int x0, int spawnY, int z0) {
        return build(w, x0, spawnY, z0, HALF_WIDTH, BELOW, ABOVE);
    }

    /** The same box with explicit dimensions, for a probe that must not change the constants. */
    public static boolean build(World w, int x0, int spawnY, int z0, int r, int below, int above) {
        if (w == null) return false;
        int floorY = spawnY - below;
        int ceilY = spawnY + above;
        // clear the interior first: a spawn inside a hill would otherwise be a suffocation trap
        for (int x = x0 - r + 1; x <= x0 + r - 1; x++)
            for (int z = z0 - r + 1; z <= z0 + r - 1; z++)
                for (int y = floorY + 1; y < ceilY; y++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (b.getType() != Material.AIR) b.setType(Material.AIR);
                }
        // floor and ceiling across the whole footprint
        for (int x = x0 - r; x <= x0 + r; x++)
            for (int z = z0 - r; z <= z0 + r; z++) {
                w.getBlockAt(x, floorY, z).setType(Material.GLASS);
                w.getBlockAt(x, ceilY, z).setType(Material.BARRIER);
            }
        // the four walls, interior rows only
        for (int y = floorY + 1; y < ceilY; y++)
            for (int i = -r; i <= r; i++) {
                w.getBlockAt(x0 - r, y, z0 + i).setType(Material.GLASS);
                w.getBlockAt(x0 + r, y, z0 + i).setType(Material.GLASS);
                w.getBlockAt(x0 + i, y, z0 - r).setType(Material.GLASS);
                w.getBlockAt(x0 + i, y, z0 + r).setType(Material.GLASS);
            }
        return true;
    }

    /** Every block position the box owns, so it can be removed as precisely as it was built. */
    public static List<int[]> blocks(int x0, int spawnY, int z0) {
        return blocks(x0, spawnY, z0, HALF_WIDTH, BELOW, ABOVE);
    }

    public static List<int[]> blocks(int x0, int spawnY, int z0, int r, int below, int above) {
        List<int[]> out = new ArrayList<int[]>();
        int floorY = spawnY - below, ceilY = spawnY + above;
        for (int x = x0 - r; x <= x0 + r; x++)
            for (int z = z0 - r; z <= z0 + r; z++) {
                out.add(new int[]{x, floorY, z});
                out.add(new int[]{x, ceilY, z});
            }
        for (int y = floorY + 1; y < ceilY; y++)
            for (int i = -r; i <= r; i++) {
                out.add(new int[]{x0 - r, y, z0 + i});
                out.add(new int[]{x0 + r, y, z0 + i});
                out.add(new int[]{x0 + i, y, z0 - r});
                out.add(new int[]{x0 + i, y, z0 + r});
            }
        return out;
    }

    /**
     * Take the box down, leaving the map itself untouched.
     *
     * @return how many blocks were cleared
     */
    public static int hide(World w, int x0, int spawnY, int z0) {
        if (w == null) return 0;
        int cleared = 0;
        for (int[] p : blocks(x0, spawnY, z0)) {
            Block b = w.getBlockAt(p[0], p[1], p[2]);
            Material m = b.getType();
            if (m == Material.GLASS || m == Material.BARRIER) { b.setType(Material.AIR); cleared++; }
        }
        return cleared;
    }

    /** True when this block is part of the box shell at that spawn, which a diagnostic can assert on. */
    public static boolean isBoxBlock(int x, int y, int z, int x0, int spawnY, int z0) {
        for (int[] p : blocks(x0, spawnY, z0)) if (p[0] == x && p[1] == y && p[2] == z) return true;
        return false;
    }
}
