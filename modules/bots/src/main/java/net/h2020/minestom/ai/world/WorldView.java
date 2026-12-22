package net.h2020.minestom.ai.world;

import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.block.Block;

import java.util.Arrays;

/**
 * Read-only voxel queries for the walkability model. Optionally caches classifications (one cache per path search so
 * a search sees a consistent snapshot without hammering chunk lookups). Never loads chunks: unloaded = UNKNOWN wall.
 */
public final class WorldView {
    public static final double NO_STAND = Double.NaN;

    private final World world;
    private final boolean caching;
    /**
     * Classification of every (id &lt;&lt; 4 | data) pair, built once: a path search asks for the shape of a cell a
     * few hundred thousand times, and the switch over Material plus the Bukkit block lookup it replaced was the whole
     * cost of a search node. Now it is one char read from the section array and one array index.
     */
    private static final byte[] SHAPE_BY_CELL = new byte[65536];
    private static final float[] HEIGHT_BY_CELL = new float[65536];
    /** Cells whose walkability comes from their real collision boxes (stairs, slabs, panes...) rather than the table. */
    private static final boolean[] BOXY_BY_CELL = new boolean[65536];
    private static final Material[] MATERIAL_BY_ID = new Material[4096];

    static {
        for (int id = 0; id < 4096; id++) {
            Material m = Material.getMaterial(id);
            if (m == null) m = Material.AIR;
            MATERIAL_BY_ID[id] = m;
            for (int data = 0; data < 16; data++) {
                byte sh = Shape.classify(m, data);
                SHAPE_BY_CELL[(id << 4) | data] = sh;
                HEIGHT_BY_CELL[(id << 4) | data] = (float) Shape.topHeight(m, data);
                BOXY_BY_CELL[(id << 4) | data] = Shape.fromBoxes(sh, m) && !m.isOccluding();
            }
        }
    }

    private int lastChunkX = Integer.MIN_VALUE, lastChunkZ = Integer.MIN_VALUE;
    private boolean lastChunkLoaded;

    public WorldView(World world, boolean caching) {
        this.world = world;
        this.caching = caching;
        if (caching) Arrays.fill(voidKeys, Long.MIN_VALUE);
    }

    public World world() { return world; }

    private boolean loaded(int x, int z) {
        int cx = x >> 4, cz = z >> 4;
        if (cx != lastChunkX || cz != lastChunkZ) {
            lastChunkX = cx; lastChunkZ = cz;
            lastChunkLoaded = world.isChunkLoaded(cx, cz);
        }
        return lastChunkLoaded;
    }

    // ---- raw section reads: a path search expands thousands of nodes per second, and CraftBlock per cell is 16 us.
    // The chunk section already holds the canonical (id << 4 | data) char per cell, so read that instead.
    /** The 1.8 section cache is not available off Bukkit; read through compat blocks instead. */
    private boolean computeFromSection(int x, int y, int z, byte[] outShape, float[] outHeight) {
        return false;
    }

    @SuppressWarnings("deprecation")
    private void compute(int x, int y, int z, byte[] outShape, float[] outHeight) {
        if (y < 0) { outShape[0] = Shape.OPEN; outHeight[0] = 0f; return; }
        if (y > 255) { outShape[0] = Shape.OPEN; outHeight[0] = 0f; return; }
        if (!loaded(x, z)) { outShape[0] = Shape.UNKNOWN; outHeight[0] = 1f; return; }
        if (computeFromSection(x, y, z, outShape, outHeight)) return;
        Block b = world.getBlockAt(x, y, z);
        Material m = b.getType();
        int data = b.getData();
        byte s = Shape.classify(m, data);
        outShape[0] = s;
        outHeight[0] = (float) Shape.topHeight(m, data);
        if ((net.h2020.minestom.ai.nav.NavStats.fix & net.h2020.minestom.ai.nav.NavStats.FIX_BOXES) != 0
                && Shape.fromBoxes(s, m) && !m.isOccluding()) boxShape(x, y, z, outShape, outHeight);
    }

    // ------------------------------------------------------------------ exact collision boxes

    /**
     * Refine the material-table shape with Minestom's real collision boxes: the top height of the highest box and
     * (in {@link #entryTop}) the top at the face a body walks in from. Stairs keep their FULL/floor classification
     * but their entered half is 0.5, so a body takes two half steps instead of needing a jump.
     */
    private void boxShape(int x, int y, int z, byte[] outShape, float[] outHeight) {
        net.minestom.server.instance.block.Block raw = world.getBlockAt(x, y, z).raw();
        if (raw == null) return;
        net.minestom.server.collision.Shape cs = raw.collisionShape();
        if (cs == null) return;
        double[] top = { 0.0 };
        boolean[] any = { false };
        forEachBox(cs, (minX, minY, minZ, maxX, maxY, maxZ) -> {
            if (maxX - minX < 1e-6 || maxY - minY < 1e-6 || maxZ - minZ < 1e-6) return;
            any[0] = true;
            if (maxY > top[0]) top[0] = maxY;
        });
        if (!any[0]) { outShape[0] = Shape.OPEN; outHeight[0] = 0f; return; }
        outHeight[0] = (float) top[0];
        if (outShape[0] == Shape.UNKNOWN) outShape[0] = top[0] >= 0.999 ? Shape.FULL : Shape.LOW;
    }

    private interface BoxConsumer {
        void accept(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
    }

    private static void forEachBox(net.minestom.server.collision.Shape cs, BoxConsumer out) {
        if (cs instanceof net.minestom.server.collision.ShapeImpl impl) {
            for (net.minestom.server.collision.BoundingBox box : impl.boundingBoxes()) {
                net.minestom.server.coordinate.Vec s = box.relativeStart(), e = box.relativeEnd();
                out.accept(s.x(), s.y(), s.z(), e.x(), e.y(), e.z());
            }
        } else {
            net.minestom.server.coordinate.Point s = cs.relativeStart(), e = cs.relativeEnd();
            out.accept(s.x(), s.y(), s.z(), e.x(), e.y(), e.z());
        }
    }

    /**
     * Top (relative to the cell) of the half of a solid cell that a body walking in along (dx,dz) reaches first,
     * across the body's width. A stair entered from its low side is 0.5 there: two 0.5 steps, no jump needed.
     * NaN when unknown.
     */
    public double entryTop(int x, int y, int z, int dx, int dz) {
        if (y < 0 || y > 255 || !loaded(x, z)) return Double.NaN;
        net.minestom.server.instance.block.Block raw = world.getBlockAt(x, y, z).raw();
        if (raw == null) return height(x, y, z);
        net.minestom.server.collision.Shape cs = raw.collisionShape();
        if (cs == null) return height(x, y, z);
        // sample the two corners of a 0.6-wide body at the entry edge (0.05 inside the cell)
        double px, pz;
        if (dx > 0) { px = 0.05; pz = 0.5; }
        else if (dx < 0) { px = 0.95; pz = 0.5; }
        else if (dz > 0) { px = 0.5; pz = 0.05; }
        else if (dz < 0) { px = 0.5; pz = 0.95; }
        else return height(x, y, z);
        double[] acc = { Double.NaN };
        forEachBox(cs, (minX, minY, minZ, maxX, maxY, maxZ) -> {
            if (maxX - minX < 1e-6 || maxY - minY < 1e-6 || maxZ - minZ < 1e-6) return;
            double[] perp = { 0.25, 0.75 };
            for (double t : perp) {
                double sx = dx != 0 ? px : t, sz = dz != 0 ? pz : t;
                if (sx >= minX - 1e-6 && sx <= maxX + 1e-6 && sz >= minZ - 1e-6 && sz <= maxZ + 1e-6) {
                    if (Double.isNaN(acc[0]) || maxY > acc[0]) acc[0] = maxY;
                }
            }
        });
        return Double.isNaN(acc[0]) ? height(x, y, z) : acc[0];
    }

    private final byte[] tmpS = new byte[1];
    private final float[] tmpH = new float[1];

    private static long mix(long k) {
        k ^= (k >>> 33);
        k *= 0xff51afd7ed558ccdL;
        k ^= (k >>> 33);
        return k;
    }

    public byte shape(int x, int y, int z) {
        compute(x, y, z, tmpS, tmpH);
        return tmpS[0];
    }

    public double height(int x, int y, int z) {
        compute(x, y, z, tmpS, tmpH);
        return tmpH[0];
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
    @SuppressWarnings("deprecation")
    public boolean occludes(int x, int y, int z) {
        if (y < 0 || y > 255 || !loaded(x, z)) return false;
        Material m = world.getBlockAt(x, y, z).getType();
        return m.isOccluding();
    }

    public Material type(int x, int y, int z) {
        if (y < 0 || y > 255 || !loaded(x, z)) return Material.AIR;
        return world.getBlockAt(x, y, z).getType();
    }
}
