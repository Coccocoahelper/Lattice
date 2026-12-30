package net.h2020.minestom.ai.motor;

import net.h2020.minestom.ai.world.Shape;
import net.h2020.minestom.ai.world.WorldView;

/**
 * Where the body ends up when it keeps its keys: the walking, jumping and falling of the next ticks, block by block.
 * It answers the question a player answers by feeling, "do I still land if I go on like this?", before the step is taken.
 */
public final class Footing {
    private static final double HALF = 0.299, JUMP = 0.42, GROUND_DRAG = 0.6 * 0.91, AIR_DRAG = 0.91;
    private static final double WALK = 0.215, SPRINT = 0.28, SNEAK = 0.065;
    private static final int TICKS = 45, DEPTH = 24;

    /** One moment of the body: feet, the motion it carries over into the next tick, and whether it stands. */
    public static final class Body {
        double x, y, z, vx, vy, vz;
        boolean ground;

        public Body set(double x, double y, double z, double vx, double vy, double vz, boolean ground) {
            this.x = x; this.y = y; this.z = z; this.vx = vx; this.vy = vy; this.vz = vz; this.ground = ground;
            return this;
        }

        Body set(Body b) { return set(b.x, b.y, b.z, b.vx, b.vy, b.vz, b.ground); }

        public double x() { return x; }
        public double y() { return y; }
        public double z() { return z; }
    }

    private final Body run = new Body();

    /** The body where the last {@link #lands} ended. */
    public Body end() { return run; }

    /**
     * Does the body stand on something again (or still) with these keys? (mx,mz) is the walking direction, length 1 or 0,
     * held for `hold` ticks; after that the keys work against the motion, the way a jump is cut short.
     */
    public boolean lands(WorldView wv, Body from, double mx, double mz, boolean sprint, boolean jump, int hold) {
        Body b = run.set(from);
        double floor = from.y - DEPTH;
        for (int i = 0; i < TICKS; i++) {
            double dx = mx, dz = mz;
            if (i >= hold) {
                double v = Math.hypot(b.vx, b.vz);
                dx = v < 0.03 ? 0 : -b.vx / v;
                dz = v < 0.03 ? 0 : -b.vz / v;
            }
            step(wv, b, dx, dz, sprint && i < hold, false, jump && i == 0);
            if (b.y < floor || b.y < 1) return false;
            // the body keeps its footing for the tick in which it walks off the floor
            if (b.ground && supported(wv, b.x, b.y, b.z)) return true;
            byte in = wv.shape(cell(b.x), cell(b.y), cell(b.z));
            if (in == Shape.WATER || in == Shape.CLIMB) return true;
        }
        return false;
    }

    /** Is there still a floor under the body after one more tick with these keys? */
    public boolean stays(WorldView wv, Body from, double mx, double mz, boolean sprint) {
        Body b = run.set(from);
        step(wv, b, mx, mz, sprint, false, false);
        return supported(wv, b.x, b.y, b.z);
    }

    /** The middle of the block that carries the body, null when it stands on none. */
    public static double[] middle(WorldView wv, Body b) {
        double[] best = null;
        double bd = 9;
        for (int cx = cell(b.x - HALF); cx <= cell(b.x + HALF); cx++) for (int cz = cell(b.z - HALF); cz <= cell(b.z + HALF); cz++) {
            if (!supported(wv, cx + 0.5, b.y, cz + 0.5)) continue;
            double d = Math.hypot(cx + 0.5 - b.x, cz + 0.5 - b.z);
            if (d < bd) { bd = d; best = new double[]{cx + 0.5, cz + 0.5}; }
        }
        return best;
    }

    private static void step(WorldView wv, Body b, double mx, double mz, boolean sprint, boolean sneak, boolean jump) {
        boolean was = b.ground;
        if (jump && b.ground) { b.vy = JUMP; b.ground = false; }
        else if (b.ground && !supported(wv, b.x, b.y, b.z)) { b.vy = 0; b.ground = false; }
        if (!b.ground) {
            double to = b.y + b.vy;
            double top = b.vy < 0 ? floorBetween(wv, b.x, b.z, b.y, to) : Double.NaN;
            if (!Double.isNaN(top)) { b.y = top; b.vy = 0; b.ground = true; }
            else if (b.vy > 0 && blocked(wv, b.x, to, b.z)) b.vy = 0;
            else b.y = to;
        }
        double accel = was || b.ground ? (sneak ? SNEAK : sprint ? SPRINT : WALK) * (1 - GROUND_DRAG) : (sprint ? 0.026 : 0.02) * 0.98;
        double dx = b.vx + mx * accel, dz = b.vz + mz * accel;
        double lift = b.ground ? 0.6 : 0;
        if (blocked(wv, b.x + dx, b.y + lift, b.z)) dx = 0;
        b.x += dx;
        if (blocked(wv, b.x, b.y + lift, b.z + dz)) dz = 0;
        b.z += dz;
        if (b.ground) {
            double up = floorBetween(wv, b.x, b.z, b.y + 0.6, b.y);
            if (!Double.isNaN(up)) b.y = up;
        }
        double drag = b.ground ? GROUND_DRAG : AIR_DRAG;
        b.vx = dx * drag;
        b.vz = dz * drag;
        b.vy = b.ground ? 0 : (b.vy - 0.08) * 0.98;
    }

    public static boolean supported(WorldView wv, double x, double y, double z) {
        return !Double.isNaN(floorBetween(wv, x, z, y + 0.01, y - 0.06));
    }

    /** Height of the highest floor under the body's width between two heights, NaN if there is none. */
    private static double floorBetween(WorldView wv, double x, double z, double high, double low) {
        double best = Double.NaN;
        for (int cx = cell(x - HALF); cx <= cell(x + HALF); cx++) for (int cz = cell(z - HALF); cz <= cell(z + HALF); cz++) {
            for (int cy = cell(high); cy >= cell(low) - 1; cy--) {
                double top = top(wv, cx, cy, cz);
                if (Double.isNaN(top) || top > high + 1e-6) continue;
                if (top >= low - 1e-6 && !(best >= top)) best = top;
                break;
            }
        }
        return best;
    }

    private static boolean blocked(WorldView wv, double x, double y, double z) {
        for (int cx = cell(x - HALF); cx <= cell(x + HALF); cx++) for (int cz = cell(z - HALF); cz <= cell(z + HALF); cz++)
            for (int cy = cell(y + 0.001); cy <= cell(y + 1.79); cy++) {
                double top = top(wv, cx, cy, cz);
                if (!Double.isNaN(top) && top > y + 0.001) return true;
            }
        return false;
    }

    /** Top of a solid cell, NaN for one the body passes through. */
    private static double top(WorldView wv, int x, int y, int z) {
        byte s = wv.shape(x, y, z);
        if (!Shape.solid(s)) return Double.NaN;
        return y + (s == Shape.TALL ? 1.5 : s == Shape.FULL || s == Shape.UNKNOWN ? 1 : wv.height(x, y, z));
    }

    private static int cell(double v) { return (int) Math.floor(v); }
}
