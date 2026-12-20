package net.h2020.api.map;

import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;

import java.util.ArrayList;
import java.util.List;

/**
 * The Bed Wars waiting box: the glass shell a queue stands in before a game starts. Ported from the Bukkit
 * geometry to Minestom instances/blocks; the constants and block positions are unchanged.
 */
public final class WaitingBox {

    public static final int HALF_WIDTH = 12;
    public static final int BELOW = 2;
    public static final int ABOVE = 7;

    private WaitingBox() {}

    public static boolean build(Instance w, int x0, int spawnY, int z0) {
        return build(w, x0, spawnY, z0, HALF_WIDTH, BELOW, ABOVE);
    }

    public static boolean build(Instance w, int x0, int spawnY, int z0, int r, int below, int above) {
        if (w == null) return false;
        int floorY = spawnY - below;
        int ceilY = spawnY + above;
        for (int x = x0 - r + 1; x <= x0 + r - 1; x++)
            for (int z = z0 - r + 1; z <= z0 + r - 1; z++)
                for (int y = floorY + 1; y < ceilY; y++) {
                    if (!w.getBlock(x, y, z).air()) w.setBlock(x, y, z, Block.AIR);
                }
        for (int x = x0 - r; x <= x0 + r; x++)
            for (int z = z0 - r; z <= z0 + r; z++) {
                w.setBlock(x, floorY, z, Block.GLASS);
                w.setBlock(x, ceilY, z, Block.BARRIER);
            }
        for (int y = floorY + 1; y < ceilY; y++)
            for (int i = -r; i <= r; i++) {
                w.setBlock(x0 - r, y, z0 + i, Block.GLASS);
                w.setBlock(x0 + r, y, z0 + i, Block.GLASS);
                w.setBlock(x0 + i, y, z0 - r, Block.GLASS);
                w.setBlock(x0 + i, y, z0 + r, Block.GLASS);
            }
        return true;
    }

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

    public static int hide(Instance w, int x0, int spawnY, int z0) {
        if (w == null) return 0;
        int cleared = 0;
        for (int[] p : blocks(x0, spawnY, z0)) {
            Block b = w.getBlock(p[0], p[1], p[2]);
            String n = b.name();
            if (n.endsWith(":glass") || n.endsWith(":barrier")) { w.setBlock(p[0], p[1], p[2], Block.AIR); cleared++; }
        }
        return cleared;
    }

    private static boolean isWaitingBlock(Block b) {
        String n = b.name();
        return n.endsWith(":glass") || n.endsWith("stained_glass") || n.endsWith(":barrier");
    }

    public static int[] detect(Instance w, int x0, int spawnY, int z0) {
        if (w == null) return null;
        int reach = 24;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int found = 0;
        for (int y = spawnY - 3; y <= spawnY + 2; y++) {
            for (int x = x0 - reach; x <= x0 + reach; x++) {
                for (int z = z0 - reach; z <= z0 + reach; z++) {
                    if (!isWaitingBlock(w.getBlock(x, y, z))) continue;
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
        if (found < 40) return null;
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ, found};
    }

    public static boolean hasNative(Instance w, int x0, int spawnY, int z0) {
        return detect(w, x0, spawnY, z0) != null;
    }

    public static boolean buildIfMissing(Instance w, int x0, int spawnY, int z0) {
        if (hasNative(w, x0, spawnY, z0)) return false;
        return build(w, x0, spawnY, z0);
    }

    public static int hideAny(Instance w, int x0, int spawnY, int z0) {
        if (w == null) return 0;
        int[] box = detect(w, x0, spawnY, z0);
        int cleared = 0;
        if (box != null) {
            for (int y = box[1]; y <= box[4]; y++)
                for (int x = box[0]; x <= box[3]; x++)
                    for (int z = box[2]; z <= box[5]; z++) {
                        if (isWaitingBlock(w.getBlock(x, y, z))) {
                            w.setBlock(x, y, z, Block.AIR);
                            cleared++;
                        }
                    }
            return cleared;
        }
        return hide(w, x0, spawnY, z0);
    }

    public static boolean isBoxBlock(int x, int y, int z, int x0, int spawnY, int z0) {
        for (int[] p : blocks(x0, spawnY, z0)) if (p[0] == x && p[1] == y && p[2] == z) return true;
        return false;
    }
}
