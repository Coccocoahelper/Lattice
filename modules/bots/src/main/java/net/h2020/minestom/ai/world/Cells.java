package net.h2020.minestom.ai.world;

import net.h2020.minestom.ai.compat.Material;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.collision.ShapeImpl;
import net.minestom.server.coordinate.Point;
import net.minestom.server.instance.block.Block;

/**
 * What every block state means to the walkability model, worked out once per state. A path search asks for the shape
 * of a cell a few hundred thousand times; with this it is one palette read and one array index.
 */
final class Cells {
    private Cells() {}

    private static final int STATES = Block.statesCount();
    private static final boolean[] READY = new boolean[STATES];
    private static final Material[] MATERIAL = new Material[STATES];
    /** From the material table alone. */
    private static final byte[] SHAPE = new byte[STATES];
    private static final float[] HEIGHT = new float[STATES];
    /** Refined with the real collision boxes (stairs, slabs, panes, snow layers...). */
    private static final byte[] BOX_SHAPE = new byte[STATES];
    private static final float[] BOX_HEIGHT = new float[STATES];
    /** Top at the face a body walks in from: +x, -x, +z, -z. */
    private static final float[][] ENTRY = new float[STATES][];

    static Material material(int state) { load(state); return MATERIAL[state]; }

    static byte shape(int state, boolean boxes) { load(state); return boxes ? BOX_SHAPE[state] : SHAPE[state]; }

    static float height(int state, boolean boxes) { load(state); return boxes ? BOX_HEIGHT[state] : HEIGHT[state]; }

    static double entryTop(int state, int dx, int dz) {
        load(state);
        return ENTRY[state][dx > 0 ? 0 : dx < 0 ? 1 : dz > 0 ? 2 : 3];
    }

    private static void load(int state) {
        if (READY[state]) return;
        Block b = Block.fromStateId(state);
        Material m = Material.fromBlock(b);
        int data = Material.dataOf(b);
        MATERIAL[state] = m;
        BOX_SHAPE[state] = SHAPE[state] = Shape.classify(m, data);
        BOX_HEIGHT[state] = HEIGHT[state] = (float) Shape.topHeight(m, data);
        double[][] boxes = boxes(b);
        if (Shape.fromBoxes(SHAPE[state], m) && !m.isOccluding()) refine(state, boxes);
        // near half: entering moving +x means x in [0, 0.5), etc.; lateral extent: the body's 0.6 width at the centre
        ENTRY[state] = new float[] {
                top(boxes, 0, 0.5, 0.2, 0.8), top(boxes, 0.5, 1, 0.2, 0.8),
                top(boxes, 0.2, 0.8, 0, 0.5), top(boxes, 0.2, 0.8, 0.5, 1) };
        READY[state] = true;
    }

    /**
     * Classify a non-cube solid from its real collision boxes instead of the material table: snow layers, flower
     * pots/skulls (low), panes/iron bars (standable top), stairs and slabs in all orientations, brewing stands,
     * hoppers... What matters for walking is the top under a body centred in the cell (x/z 0.2..0.8) and whether
     * anything taller stands at the cell's edges.
     */
    private static void refine(int state, double[][] boxes) {
        if (boxes.length == 0) { BOX_SHAPE[state] = Shape.OPEN; BOX_HEIGHT[state] = 0f; return; }
        double all = top(boxes, 0, 1, 0, 1), centre = top(boxes, 0.2, 0.8, 0.2, 0.8);
        if (all > 1.01) { BOX_SHAPE[state] = Shape.TALL; BOX_HEIGHT[state] = 1.5f; }
        else if (all >= 0.99) { BOX_SHAPE[state] = centre >= 0.99 ? Shape.FULL : Shape.THIN; BOX_HEIGHT[state] = 1f; }
        else if (all > 0.6) { BOX_SHAPE[state] = Shape.HIGH; BOX_HEIGHT[state] = (float) all; }
        else { BOX_SHAPE[state] = Shape.LOW; BOX_HEIGHT[state] = (float) all; }
    }

    /** Highest box top over the given footprint, 0 when nothing is there. */
    private static float top(double[][] boxes, double x0, double x1, double z0, double z1) {
        double top = 0;
        for (double[] b : boxes) if (b[3] > x0 && b[0] < x1 && b[5] > z0 && b[2] < z1) top = Math.max(top, b[4]);
        return (float) top;
    }

    private static double[][] boxes(Block block) {
        net.minestom.server.collision.Shape cs = block.collisionShape();
        if (cs == null) return new double[0][];
        java.util.List<double[]> out = new java.util.ArrayList<>();
        if (cs instanceof ShapeImpl impl) {
            for (BoundingBox box : impl.boundingBoxes()) add(out, box.relativeStart(), box.relativeEnd());
        } else {
            add(out, cs.relativeStart(), cs.relativeEnd());
        }
        return out.toArray(new double[0][]);
    }

    private static void add(java.util.List<double[]> out, Point s, Point e) {
        if (e.x() - s.x() < 1e-6 || e.y() - s.y() < 1e-6 || e.z() - s.z() < 1e-6) return;
        out.add(new double[] { s.x(), s.y(), s.z(), e.x(), e.y(), e.z() });
    }
}
