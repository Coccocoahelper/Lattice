package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.nav.NavOptions;
import net.h2020.minestom.ai.perception.Sighting;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.entity.Player;

/**
 * Hunting a team whose bed is gone: there is nothing left to break, so the win is in the players. The bot walks the
 * last known position of the target (or their base when it has no idea), fights what it finds, and gives up after a
 * while so it does not spend the rest of the game chasing somebody across the map.
 * <p>
 * A team with one player left is the priority: that is a final kill, i.e. a team out of the game.
 */
public final class HuntTask extends BwTask {
    private Player target;
    private long lastSeen;
    private boolean baseSwept;
    private Location tracked;
    private long trackAt;
    private int lost;
    private final long lifeTicks;

    public HuntTask(BedwarsBrain brain, Player target) {
        super(brain);
        this.target = target;
        this.lastSeen = ctx.tick;
        this.lifeTicks = 20L * 90;
    }

    @Override public String name() { return "hunt"; }

    public Player target() { return target; }

    @Override public net.h2020.minestom.ai.compat.Location goal() { return target == null ? null : target.getLocation(); }

    @Override
    public boolean tick() {
        if (age() > lifeTicks) return false;
        if (target == null || !target.isOnline() || target.isDead() || target.getWorld() != ctx.player.getWorld()) {
            // that one is gone: pick the next player of the same team, or give up
            Player next = brain.nextHuntTarget(target);
            if (next == null) return false;
            target = next;
            baseSwept = false;
            tracked = null;
            trackAt = 0;
            lastSeen = ctx.tick;
            return true;
        }
        Sighting s = ctx.perception.get(target);
        Location goal;
        if (s != null && s.lastPos != null) {
            goal = s.estimate(ctx.tick);
            if (ctx.tick - s.lastSeenTick < 40) lastSeen = ctx.tick;
        } else {
            goal = brain.baseOf(target);
        }
        if (goal == null) return false;
        // if we have lost it for a while, sweep its base instead of standing on the old spot, and from there on go
        // where the player tracker points, which is a few seconds old
        if (ctx.tick - lastSeen > 20 * 6) {
            Location base = brain.baseOf(target);
            if (base == null || ctx.pos().distance(base) < 6) baseSwept = true;
            if (baseSwept && ctx.tick >= trackAt) { tracked = target.getLocation(); trackAt = ctx.tick + 20 * 5; }
            goal = baseSwept ? tracked : base;
        } else baseSwept = false;
        double d = ctx.pos().distance(goal);
        boolean seen = s != null && ctx.tick - s.lastSeenTick < 40;
        // a wall in between: go on, through it if need be
        if (d < (seen ? 3.5 : 1.8)) {
            // at the spot: look around for it, the fight itself is Combat's job
            ctx.nav.stop();
            ctx.motor.aimPoint(net.h2020.minestom.ai.motor.Motor.P_LOOK, goal.clone().add(0, 1.2, 0),
                    net.h2020.minestom.ai.api.bot.AimIntent.GLANCE, 2.0);
            return true;
        }
        NavOptions o = NavOptions.bridging(brain.blocks());
        o.maxNodes = 12000;
        o.pillar = true;
        o.breakBlocks = true;
        o.breakable = RushTask.DEFENSE;
        o.avoidEnemies = false;
        ctx.nav.goTo(goal, seen ? 2.5 : 1.2, o);
        ctx.nav.tick();
        // there, and nobody around: go by the tracker, and leave it when that shows an empty place as well
        lost = ctx.nav.arrived() && !seen ? lost + 1 : 0;
        if (lost > 40) {
            if (baseSwept) return false;
            baseSwept = true;
            lastSeen = ctx.tick - 20 * 7;
            lost = 0;
        }
        return !ctx.nav.failed();
    }
}
