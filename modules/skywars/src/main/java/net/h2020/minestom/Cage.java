package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A Hypixel "Default" glass cage around an island spawn, ported from the Bukkit one: interior is width x width x 3
 * tall with the player's feet on the interior floor level; solo cages are 1x1, team cages 2x2. Remembers the blocks
 * it replaced so it can be put back.
 */
public final class Cage {

    private final Pos feet;
    private final int width;
    /** position key -> what was there before the cage went up. */
    private final Map<String, Block> replaced = new LinkedHashMap<String, Block>();
    private boolean built;

    public Cage(Pos feet, int width) {
        this.feet = feet;
        this.width = Math.max(1, width);
    }

    private static String at(int x, int y, int z) { return x + "," + y + "," + z; }

    /** Farther out than this and a cage is no longer a cage but the scenery it touches. */
    private static final int REACH = 4;

    /**
     * Take away the cage that the map's own world has around a spawn: whatever hangs free in the air there, and else its
     * walls only, when a tree or a roof touches them. Without this the players stay locked in when the round starts.
     */
    static int removeOwn(InstanceContainer instance, Pos feet) {
        int fx = feet.blockX(), fy = feet.blockY(), fz = feet.blockZ();
        List<int[]> walls = new ArrayList<int[]>();
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                for (int y = -3; y <= 3; y++) if (solid(instance, fx + x, fy + y, fz + z)) walls.add(new int[]{x, y, z});
        java.util.Deque<int[]> next = new java.util.ArrayDeque<int[]>(walls);
        Map<String, int[]> hanging = new LinkedHashMap<String, int[]>();
        for (int[] w : walls) hanging.put(at(w[0], w[1], w[2]), w);
        boolean free = true;
        while (free && !next.isEmpty()) {
            int[] c = next.poll();
            for (int side = 0; side < 27; side++) {
                int[] n = {c[0] + side % 3 - 1, c[1] + side / 3 % 3 - 1, c[2] + side / 9 - 1};
                if (hanging.containsKey(at(n[0], n[1], n[2])) || !solid(instance, fx + n[0], fy + n[1], fz + n[2])) continue;
                if (Math.abs(n[0]) > REACH || Math.abs(n[2]) > REACH || n[1] < -REACH || n[1] > REACH + 3) { free = false; break; }
                hanging.put(at(n[0], n[1], n[2]), n);
                next.add(n);
            }
        }
        java.util.Collection<int[]> gone = free ? hanging.values() : walls;
        for (int[] b : gone) instance.setBlock(fx + b[0], fy + b[1], fz + b[2], Block.AIR);
        return gone.size();
    }

    private static boolean solid(InstanceContainer instance, int x, int y, int z) {
        return y >= instance.getCachedDimensionType().minY() && y < instance.getCachedDimensionType().maxY()
                && instance.isChunkLoaded(x >> 4, z >> 4) && !instance.getBlock(x, y, z).air();
    }

    /** Raise the cage, remembering what it covers. */
    public void build(InstanceContainer instance, Block material) {
        if (built) return;
        built = true;
        int bx = (int) Math.floor(feet.x()), by = (int) Math.floor(feet.y()), bz = (int) Math.floor(feet.z());
        for (int x = -1; x <= width; x++) {
            for (int z = -1; z <= width; z++) {
                for (int y = -1; y <= 3; y++) {
                    boolean wall = x == -1 || z == -1 || x == width || z == width;
                    boolean floorOrRoof = y == -1 || y == 3;
                    if (wall || floorOrRoof) {
                        // corners above/below are skipped like Hypixel's cage (cleaner silhouette)
                        boolean corner = (x == -1 || x == width) && (z == -1 || z == width);
                        if (corner && floorOrRoof) continue;
                        // a chunk that is not loaded cannot be read or written; skip it rather than throw
                        if (!instance.isChunkLoaded((bx + x) >> 4, (bz + z) >> 4)) continue;
                        Block had = instance.getBlock(bx + x, by + y, bz + z);
                        replaced.put(at(bx + x, by + y, bz + z), had);
                        instance.setBlock(bx + x, by + y, bz + z, material);
                    } else if (instance.isChunkLoaded((bx + x) >> 4, (bz + z) >> 4)
                            && !instance.getBlock(bx + x, by + y, bz + z).air()) {
                        // interior must be free; not restored on open so nobody gets stuck inside a block
                        instance.setBlock(bx + x, by + y, bz + z, Block.AIR);
                    }
                }
            }
        }
    }

    /** Break the cage: restore what was there before. */
    public void remove(InstanceContainer instance) {
        if (!built) return;
        built = false;
        for (Map.Entry<String, Block> e : replaced.entrySet()) {
            String[] p = e.getKey().split(",");
            instance.setBlock(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), e.getValue());
        }
        replaced.clear();
    }

    public boolean isBuilt() { return built; }
    public int blocks() { return replaced.size(); }
    public Pos feet() { return feet; }
    public int width() { return width; }
}
