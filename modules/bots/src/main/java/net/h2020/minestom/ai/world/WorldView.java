package net.h2020.minestom.ai.world;

import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.World;
import net.minestom.server.instance.Chunk;
import net.minestom.server.instance.palette.Palette;

import java.util.Arrays;

/**
 * Read-only voxel queries for the walkability model. Optionally caches classifications (one cache per path search so
 * a search sees a consistent snapshot without hammering chunk lookups). Never loads chunks: unloaded = UNKNOWN wall.
 */
public final class WorldView {
    public static final double NO_STAND = Double.NaN;

    private final World world;
    private final boolean caching;
    private Chunk chunk;
    private int chunkX = Integer.MIN_VALUE, chunkZ = Integer.MIN_VALUE;
    private Palette section;
    private int sectionY = Integer.MIN_VALUE;

    public WorldView(World world, boolean caching) {
        this.world = world;
        this.caching = caching;
        if (caching) Arrays.fill(voidKeys, Long.MIN_VALUE);
    }

    public World world() { return world; }

    private boolean loaded(int x, int z) {
        int cx = x >> 4, cz = z >> 4;
        if (cx != chunkX || cz != chunkZ || chunk == null || !chunk.isLoaded()) {
            chunk = world.instance().getChunk(cx, cz);
            chunkX = cx; chunkZ = cz;
            section = null; sectionY = Integer.MIN_VALUE;
        }
        return chunk != null && chunk.isLoaded();
    }

    /**
     * Block state id of a cell, straight from the chunk's palette, or -1 when the chunk is not loaded. A search node
     * looks at dozens of cells, so this has to stay a plain read: no block objects, no registry keys.
     */
    private int cell(int x, int y, int z) {
        if (!loaded(x, z)) return -1;
        int sy = y >> 4;
        if (sy != sectionY) {
            sectionY = sy;
            section = sy >= chunk.getMinSection() && sy < chunk.getMaxSection() ? chunk.getSection(sy).blockPalette() : null;
        }
        return section == null ? 0 : section.get(x & 15, y & 15, z & 15);
    }

    private static boolean useBoxes() {
        return (net.h2020.minestom.ai.nav.NavStats.fix & net.h2020.minestom.ai.nav.NavStats.FIX_BOXES) != 0;
    }

    /**
     * Top (relative to the cell) of the half of a solid cell that a body walking in along (dx,dz) reaches first,
     * across the body's width. A stair entered from its low side is 0.5 there: two 0.5 steps, no jump needed.
     * NaN when unknown.
     */
    public double entryTop(int x, int y, int z, int dx, int dz) {
        int c = y < 0 || y > 255 ? -1 : cell(x, y, z);
        return c < 0 ? Double.NaN : Cells.entryTop(c, dx, dz);
    }

    private static long mix(long k) {
        k ^= (k >>> 33);
        k *= 0xff51afd7ed558ccdL;
        k ^= (k >>> 33);
        return k;
    }

    public byte shape(int x, int y, int z) {
        if (y < 0 || y > 255) return Shape.OPEN;
        int c = cell(x, y, z);
        return c < 0 ? Shape.UNKNOWN : Cells.shape(c, useBoxes());
    }

    public double height(int x, int y, int z) {
        if (y < 0 || y > 255) return 0;
        int c = cell(x, y, z);
        return c < 0 ? 1 : Cells.height(c, useBoxes());
    }

    public boolean passable(int x, int y, int z) { return Shape.passable(shape(x, y, z)); }

    public boolean solid(int x, int y, int z) { return Shape.solid(shape(x, y, z)); }

    /** A block that can be placed against / stood on (also for block placing support). */
    public boolean supportive(int x, int y, int z) {
        byte s = shape(x, y, z);
        return s == Shape.FULL || s == Shape.HIGH;
    }

    /**
     * Standing height if a player's feet can be in cell (x,y,z), else NaN.
     * Handles low floors inside the cell (slabs, beds, carpets), floors from the cell below, ladders and water.
     */
    public double stand(int x, int y, int z) {
        byte feet = shape(x, y, z);
        if (feet == Shape.LOW) {
            double h = height(x, y, z);
            if (!passable(x, y + 1, z)) return NO_STAND;
            if (h > 0.2 && !passable(x, y + 2, z)) return NO_STAND;
            return y + h;
        }
        if (!Shape.passable(feet)) return NO_STAND;
        if (!passable(x, y + 1, z)) return NO_STAND;
        if (feet == Shape.CLIMB || feet == Shape.WATER) return y;
        byte below = shape(x, y - 1, z);
        if (below == Shape.FULL) return y;
        if (below == Shape.HIGH) return y - 1 + height(x, y - 1, z);
        return NO_STAND;
    }

    public boolean standable(int x, int y, int z) { return !Double.isNaN(stand(x, y, z)); }

    /** Nothing to land on in the next `depth` blocks below the feet cell (void / huge fall). */
    public boolean voidBelow(int x, int y, int z, int depth) {
        // every node asks this for its four neighbours: a column scan is cheap but not free, and it is the same
        // answer for every node on that column, so memoise it in a flat table (no boxing, fixed size)
        if (!caching || depth != 24) return voidBelowScan(x, y, z, depth);
        long k = AIMath.pack(x, y, z);
        int mask = voidKeys.length - 1;
        int i = (int) (mix(k) & mask);
        while (true) {
            long kk = voidKeys[i];
            if (kk == k) return voidVals[i];
            if (kk == Long.MIN_VALUE) {
                boolean r = voidBelowScan(x, y, z, depth);
                if (voidCount * 2 >= voidKeys.length) { growVoid(); return r; }
                voidKeys[i] = k; voidVals[i] = r; voidCount++;
                return r;
            }
            i = (i + 1) & mask;
        }
    }

    private long[] voidKeys = new long[1 << 12];
    private boolean[] voidVals = new boolean[1 << 12];
    private int voidCount;

    private void growVoid() {
        long[] ok = voidKeys; boolean[] ov = voidVals;
        voidKeys = new long[ok.length * 2];
        voidVals = new boolean[ok.length * 2];
        Arrays.fill(voidKeys, Long.MIN_VALUE);
        int mask = voidKeys.length - 1;
        for (int j = 0; j < ok.length; j++) {
            if (ok[j] == Long.MIN_VALUE) continue;
            int i = (int) (mix(ok[j]) & mask);
            while (voidKeys[i] != Long.MIN_VALUE) i = (i + 1) & mask;
            voidKeys[i] = ok[j]; voidVals[i] = ov[j];
        }
    }


    private boolean voidBelowScan(int x, int y, int z, int depth) {
        int min = Math.max(0, y - depth);
        for (int yy = y - 1; yy >= min; yy--) {
            byte s = shape(x, yy, z);
            if (s != Shape.OPEN && s != Shape.CLIMB) return false;
        }
        return true;
    }

    /** First cell (feet y) at or below startY where one can stand, scanning down maxScan cells. Integer.MIN_VALUE if none. */
    public int landing(int x, int startY, int z, int maxScan) {
        return landingScan(x, startY, z, maxScan);
    }


    private int landingScan(int x, int startY, int z, int maxScan) {
        for (int yy = startY; yy >= Math.max(0, startY - maxScan); yy--) {
            byte s = shape(x, yy, z);
            if (!Shape.passable(s) && s != Shape.LOW) {
                // hit something solid: feet would be on top of it
                if (standable(x, yy + 1, z)) return yy + 1;
                return Integer.MIN_VALUE;
            }
            if (s == Shape.WATER && standable(x, yy, z)) return yy;
            if (s == Shape.LOW && standable(x, yy, z)) return yy;
        }
        return Integer.MIN_VALUE;
    }

    /** Count of the 4 horizontal neighbours at feet level that drop into the void (edge danger). */
    public int voidSides(int x, int y, int z) {
        int n = 0;
        if (passable(x + 1, y, z) && voidBelow(x + 1, y, z, 24)) n++;
        if (passable(x - 1, y, z) && voidBelow(x - 1, y, z, 24)) n++;
        if (passable(x, y, z + 1) && voidBelow(x, y, z + 1, 24)) n++;
        if (passable(x, y, z - 1) && voidBelow(x, y, z - 1, 24)) n++;
        return n;
    }

    public boolean lavaNear(int x, int y, int z) {
        return lavaNearScan(x, y, z);
    }

    private boolean lavaNearScan(int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                for (int dy = -1; dy <= 1; dy++)
                    if (shape(x + dx, y + dy, z + dz) == Shape.LAVA) return true;
        return false;
    }

    /** Opaque for vision raycasts. */
    public boolean occludes(int x, int y, int z) { return type(x, y, z).isOccluding(); }

    public Material type(int x, int y, int z) {
        int c = y < 0 || y > 255 ? -1 : cell(x, y, z);
        return c < 0 ? Material.AIR : Cells.material(c);
    }
}
