package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.nav.NavOptions;
import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.world.WorldView;
import net.h2020.minestom.ai.compat.Location;

/**
 * Getting rid of yourself on purpose, the way a team asks for it with "void": walk to the nearest edge and step into
 * the void. With the bed alive that is a free trip home (faster than walking, and it denies the kill); with the bed
 * gone it would be the final death, so the brain never starts this then.
 */
public final class VoidTask extends BwTask {
    private static final int SEARCH = 1500;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** The last cell with a floor, and the hole next to it. */
    record Edge(Location stand, Location hole) {}

    private Edge edge;
    private long looked;

    public VoidTask(BedwarsBrain brain) { super(brain); }

    @Override public String name() { return "void"; }

    @Override
    public boolean tick() {
        if (age() > 20 * 20) return false;
        Location me = ctx.pos();
        if (me.getY() < 8) return false;                     // already falling: done
        if (edge == null || ctx.tick - looked > 100) {
            edge = findEdge(ctx, me);
            looked = ctx.tick;
        }
        if (edge == null) return false;
        if (me.getY() < edge.hole.getY() - 1.5) return true;  // on the way down
        boolean there = Math.abs(me.getX() - edge.stand.getX()) < 0.85 && Math.abs(me.getZ() - edge.stand.getZ()) < 0.85;
        if (!there) {
            NavOptions o = NavOptions.walk();
            o.parkourGap = 0;
            o.avoidEnemies = false;
            ctx.nav.goTo(edge.stand, 0.6, o);
            ctx.nav.tick();
            if (ctx.nav.failed()) { edge = null; ctx.nav.stop(); }
            return true;
        }
        // at the lip: walk off it
        ctx.nav.stop();
        ctx.motor.moveToward(edge.hole.getX() - me.getX(), edge.hole.getZ() - me.getZ());
        ctx.motor.plannedStep(true);                          // the edge guard would take this step for a mistake
        return true;
    }

    /** The closest place on foot from where one step sideways leads into the void. Null when there is none around. */
    static Edge findEdge(net.h2020.minestom.ai.BotContext ctx, Location me) {
        WorldView wv = ctx.world();
        int x = me.getBlockX(), y = (int) Math.floor(me.getY() + 0.01), z = me.getBlockZ();
        java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        // a body that hangs over the side stands on one of the cells next to it
        for (int r = 0; r <= 1 && open.isEmpty(); r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (!wv.standable(x + dx, y, z + dz)) continue;
            open.add(new int[]{x + dx, y, z + dz});
            seen.add(AIMath.pack(x + dx, y, z + dz));
        }
        while (!open.isEmpty() && seen.size() < SEARCH) {
            int[] c = open.poll();
            for (int[] s : SIDES) {
                int nx = c[0] + s[0], nz = c[2] + s[1];
                if (wv.passable(nx, c[1], nz) && wv.passable(nx, c[1] + 1, nz) && wv.voidBelow(nx, c[1], nz, 60))
                    return new Edge(new Location(me.getWorld(), c[0] + 0.5, c[1], c[2] + 0.5),
                            new Location(me.getWorld(), nx + 0.5, c[1], nz + 0.5));
                for (int ny = c[1] + 1; ny >= c[1] - 3; ny--) {
                    if (!wv.standable(nx, ny, nz)) continue;
                    if (seen.add(AIMath.pack(nx, ny, nz))) open.add(new int[]{nx, ny, nz});
                    break;
                }
            }
        }
        return null;
    }
}
