package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.api.game.PlacedRegistry;
import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.motor.BlockBreaker;
import net.h2020.minestom.ai.nav.NavOptions;
import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.world.Ground;
import net.h2020.minestom.ai.world.WorldView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Out of blocks on a cut bridge: dig up the wool nobody needs to stand on any more, beginning with the loose ends, and
 * go on with it. Only blocks players placed, and never one that something else is reached over.
 */
public final class SalvageTask extends BwTask {
    private static final int SEARCH = 1200;
    /** Ticks a broken block needs to land in the bag: half a second before it can be picked up, and a little. */
    private static final int PICK_UP = 14;

    /** A block to dig, by the cell on top of it; the cell it is reached from is the one to dig it from. */
    private record Loose(Ground.Cell top) {
        Ground.Cell from() { return top.from(); }
    }

    private final Location front;
    private final int want;
    private final BlockBreaker breaker;
    private Loose next;
    private int misses;
    private long pickUpUntil;

    /** @param want blocks to have in the bag before going on */
    public SalvageTask(BedwarsBrain brain, int want) {
        super(brain);
        this.front = ctx.pos();
        this.want = want;
        this.breaker = new BlockBreaker(ctx);
    }

    @Override public String name() { return "salvage"; }

    /** How many blocks could be dug up from here. */
    public static int around(BedwarsBrain brain) {
        return loose(brain, brain.context().pos(), true).size();
    }

    @Override
    public boolean tick() {
        if (age() > 20 * 90 || misses > 4 || brain.blocks() >= want) return false;
        if (ctx.tick < pickUpUntil) return true;
        if (next == null) {
            Location me = ctx.pos();
            double best = Double.MAX_VALUE;
            for (Loose l : loose(brain, front, false)) {
                double d = AIMath.hDistSq(me.getX(), me.getZ(), l.from().x() + 0.5, l.from().z() + 0.5);
                if (d < best) { best = d; next = l; }
            }
            if (next == null) return false;
            CombatStats.inc("salvage.dig");
        }
        Location me = ctx.pos();
        boolean there = Math.abs(me.getX() - next.from().x() - 0.5) < 0.35 && Math.abs(me.getZ() - next.from().z() - 0.5) < 0.35
                && Math.abs(me.getY() - next.from().y()) < 0.8;
        if (!there && !breaker.active()) {
            ctx.nav.goTo(next.from().center(me), 0.6, NavOptions.walk());
            ctx.nav.tick();
            if (ctx.nav.failed()) { misses++; next = null; ctx.nav.stop(); }
            else if (ctx.nav.arrived()) ctx.motor.moveToward(next.from().x() + 0.5 - me.getX(), next.from().z() + 0.5 - me.getZ());
            return true;
        }
        if (!breaker.active()) {
            ctx.nav.stop();
            breaker.start(next.top.x(), next.top.y() - 1, next.top.z(), false);
        }
        switch (breaker.tick()) {
            case DONE: pickUpUntil = ctx.tick + PICK_UP; next = null; break;
            case FAILED: misses++; next = null; breaker.cancel(); break;
            default: break;
        }
        return true;
    }

    @Override
    public void abort() {
        breaker.cancel();
        super.abort();
    }

    /** The ends of the floor around `from` that a player placed: digging one cuts nothing off. */
    private static List<Loose> loose(BedwarsBrain brain, Location from, boolean all) {
        WorldView wv = brain.context().world();
        List<Ground.Cell> cells = Ground.around(wv, from, SEARCH);
        Set<Ground.Cell> passed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Ground.Cell c : cells) passed.add(c.from());
        List<Loose> found = new ArrayList<>();
        for (Ground.Cell c : cells) {
            if (c.from() == null || !all && passed.contains(c)) continue;
            if (!PlacedRegistry.isPlaced(from.getWorld(), c.x(), c.y() - 1, c.z())) continue;
            Material m = wv.type(c.x(), c.y() - 1, c.z());
            if (m == Material.WOOL || m == Material.WOOD) found.add(new Loose(c));      // the rest needs a tool, or gives nothing
        }
        return found;
    }
}
