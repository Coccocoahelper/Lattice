package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.api.game.BedwarsView;
import net.h2020.minestom.ai.BotContext;
import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.nav.NavOptions;

/** One Bed Wars activity (shop trip, defend, rush...). tick() returns false when finished (or given up). */
public abstract class BwTask {
    protected final BedwarsBrain brain;
    protected final BotContext ctx;
    protected final BedwarsView view;
    protected long started;

    protected BwTask(BedwarsBrain brain) {
        this.brain = brain;
        this.ctx = brain.context();
        this.view = brain.view();
        this.started = ctx.tick;
    }

    public abstract String name();

    /** @return true while still running. */
    public abstract boolean tick();

    /**
     * Where this task is taking the bot (a bed, a generator, a player). Teammates compare goals to decide who
     * bridges: one bridger per target, not one per bed. Null when the task has no place to go.
     */
    public Location goal() { return null; }

    /** Interrupted or replaced: release anything held (GUI, actions). */
    public void abort() {
        ctx.nav.stop();
        if (ctx.c.containerOpen()) ctx.c.closeWindow();
    }

    /**
     * How to get to a place in the own base. The bridge the bot left over may be cut, or it came another way: the
     * blocks in its bag are the way back then.
     */
    protected NavOptions homeward(Location to) {
        NavOptions o = NavOptions.bridging(brain.blocks());
        o.pillar = true;
        return digging(o);
    }

    /** Shut in by blocks players placed (the hole a broken bed leaves in its walls): the way out goes through them. */
    protected NavOptions digging(NavOptions o) {
        if (!brain.shutIn()) return o;
        o.breakBlocks = true;
        o.breakable = RushTask.DEFENSE;
        return o;
    }

    public long startedTick() { return started; }

    protected long age() { return ctx.tick - started; }

    /** Whether a fight may interrupt this task right now. */
    public boolean interruptible() { return true; }
}
