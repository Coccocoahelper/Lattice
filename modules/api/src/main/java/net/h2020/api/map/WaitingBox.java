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

    // ---------------------------------------------------------------- detection

    /** Block ids a waiting-room floor is built from: glass, stained glass, barrier. */
    private static boolean isWaitingMaterial(Material m) {
        return m == Material.GLASS || m == Material.STAINED_GLASS || m == Material.BARRIER;
    }

    /**
     * The waiting room already baked into a map, if it has one.
     *
     * <p>Every Hypixel Bed Wars capture ships its own waiting lobby: a 21x21 stained-glass floor
     * (265 blocks, measured) sitting exactly one layer below the waiting spawn, with a barrier rim.
     * That is the real thing and it should be used as-is rather than replaced with a generated box -
     * so this scans a few layers under the spawn for it and reports the extent.
     *
     * @return {minX, minY, minZ, maxX, maxY, maxZ, blockCount}, or null when the map has none
     */
    public static int[] detect(World w, int x0, int spawnY, int z0) {
        if (w == null) return null;
        int reach = 24;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int found = 0;
        // the floor is one layer under the spawn; allow a couple either way so a capture that shifted
        // by a block still matches
        for (int y = spawnY - 3; y <= spawnY + 2; y++) {
            for (int x = x0 - reach; x <= x0 + reach; x++) {
                for (int z = z0 - reach; z <= z0 + reach; z++) {
                    if (!isWaitingMaterial(w.getBlockAt(x, y, z).getType())) continue;
                    found++;
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (z < minZ) minZ = z;
                    if (z > maxZ) maxZ = z;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        // a real lobby floor is hundreds of blocks; a few stray panes in an arena are not one
        if (found < 40) return null;
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ, found};
    }

    /** Does this map already carry its own waiting room? */
    public static boolean hasNative(World w, int x0, int spawnY, int z0) {
        return detect(w, x0, spawnY, z0) != null;
    }

    // ---------------------------------------------------------------- fallback shell

    /**
     * Build the fallback shell, but only when the map has no waiting room of its own.
     *
     * <p>Most of the archive ships one, so this normally does nothing. It exists for a map that was
     * never captured with a lobby, and returns false in that case so the caller can say which
     * happened rather than assuming.
     */
    public static boolean buildIfMissing(World w, int x0, int spawnY, int z0) {
        if (hasNative(w, x0, spawnY, z0)) return false;
        return build(w, x0, spawnY, z0);
    }

    /**
     * Remove whatever waiting room this map has, native or generated.
     *
     * <p>Uses detect() rather than the generated geometry, because the craft is Hypixel's: its extent
     * is 21x21 at one layer, not the fallback's 25x25. Only glass, stained glass and barrier are
     * cleared, so an arena's own coloured panes survive elsewhere.
     *
     * @return how many blocks were cleared
     */
    public static int hideAny(World w, int x0, int spawnY, int z0) {
        if (w == null) return 0;
        int[] box = detect(w, x0, spawnY, z0);
        int cleared = 0;
        if (box != null) {
            for (int y = box[1]; y <= box[4]; y++)
                for (int x = box[0]; x <= box[3]; x++)
                    for (int z = box[2]; z <= box[5]; z++) {
                        org.bukkit.block.Block b = w.getBlockAt(x, y, z);
                        if (isWaitingMaterial(b.getType())) { b.setType(Material.AIR); cleared++; }
                    }
            return cleared;
        }
        // no native room found: fall back to the generated geometry, in case one was built
        return hide(w, x0, spawnY, z0);
    }

    /** True when this block is part of the box shell at that spawn, which a diagnostic can assert on. */
    public static boolean isBoxBlock(int x, int y, int z, int x0, int spawnY, int z0) {
        for (int[] p : blocks(x0, spawnY, z0)) if (p[0] == x && p[1] == y && p[2] == z) return true;
        return false;
    }
}
