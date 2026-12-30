package net.h2020.minestom.ai.brain;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.entity.Player;

/**
 * Flat PvP arena: no objectives, no bed, no chores. Find the nearest other fighter and fight it, with the same combat
 * stack (stances, aim model, zest tapping) that a real game uses - which is the point of the arena.
 */
public final class ArenaBrain extends BaseBrain implements EmergencyBrain {
    private long nextScan;
    private Player target;

    /** A range drill sets this: the arena brain still finds and closes on the target, but always with the bow. */
    /** A range drill's brain: the targets are fake players, so only the bow flag differs from a normal arena. */
    private boolean rangedOnly;

    public ArenaBrain rangedOnly() { this.rangedOnly = true; return this; }

    /**
     * Fight to a finish. Used by trainer duels, where a retreat is a wasted sample: the fight model learns from who
     * died, and a duel that ends by disengagement teaches it nothing about the outcome. Ordinary arena sparring keeps
     * the retreat behaviour, which is correct there.
     */
    private boolean committed;
    public ArenaBrain committed() { this.committed = true; return this; }

    @Override
    protected void onActive() {
        if (rangedOnly) ctx.combat.forceBow = true;
        ctx.combat.onlyEnemy = true;
    }

    private net.h2020.minestom.ai.nav.NavOptions way;
    private boolean fighting;
    private long repathAt;
    private net.h2020.minestom.ai.compat.Location roamTo;

    @Override
    protected void think() {
        if (committed) {
            // a committed duel body does not break off: the generic retreat exists so a bot survives a real game, and
            // here surviving is the failure mode - the label is the death.
            ctx.combat.noRetreat(true);
        }
        // with blocks in the bag a wall is climbed; without them there is only the way round
        if (ctx.tick % 20 == 0 || way == null) {
            way = net.h2020.minestom.ai.nav.NavOptions.walk();
            if (net.h2020.minestom.ai.inv.Inv.count(ctx.player, net.h2020.minestom.ai.inv.Inv.BLOCK) > 0) {
                way = net.h2020.minestom.ai.nav.NavOptions.bridging(8);
                way.pillar = true;
            }
            ctx.combat.chaseOptions = net.h2020.minestom.ai.combat.Combat.chase(way);
        }
        if (ctx.tick >= nextScan || target == null || !target.isOnline() || target.isDead()) {
            nextScan = ctx.tick + 10;
            target = nearest();
        }
        boolean other = target != null && target.getLocation().getWorld() == ctx.player.getWorld()
                && ctx.pos().distance(target.getLocation()) < (committed ? 48 : 24)
                && (committed || !ctx.combat.pointless(target));    // behind a wall: the fight would be dropped again, walk round
        if (ctx.combat.target() != target) {
            if (other) ctx.combat.engage(target);
            else if (!committed) ctx.combat.disengage();
        }
        // a committed duel keeps the fight alive: a target that wandered out of reach is chased, not released
        if (committed && target != null && ctx.combat.target() == null && target.isOnline() && !target.isDead()) {
            ctx.combat.engage(target);
        }
        if (other) {
            // the walk up to the fight ends here; from now on the way belongs to the fight, which may need one itself
            if (!fighting) ctx.nav.stop();
            fighting = true;
            ctx.combat.tick();
            return;
        }
        if (fighting) { fighting = false; ctx.nav.stop(); roamTo = null; }
        // No target in range: walk to it instead of standing still. The arena used to leave a bot rooted the moment
        // its opponent died or spawned across the pad, which is most of the "bots barely move" report.
        // (a tick of combat without a target ends the fight, and with it the walk to the other fighter)
        if (ctx.combat.target() != null) ctx.combat.tick();
        if (target == null) { idleRoam(); return; }
        boolean sameWorld = target.getLocation().getWorld() == ctx.player.getWorld();
        double d2 = sameWorld ? ctx.pos().distanceSquared(target.getLocation()) : Double.MAX_VALUE;
        if (!sameWorld) { idleRoam(); return; }
        if (ctx.tick >= repathAt || roamTo == null || roamTo.distanceSquared(target.getLocation()) > 9.0) {
            repathAt = ctx.tick + 20;
            roamTo = target.getLocation().clone();
            ctx.nav.goTo(roamTo, 2.0, way);
        }
        // Always tick: goTo() only sets the goal, and the path is walked by tick(). Guarding this on being close
        // already meant two fighters twenty-eight blocks apart each set a goal and then never moved - the arena
        // reported "bots barely move" and a duel was two statues facing each other for the whole round.
        ctx.nav.tick();
    }

    /** Nothing to chase at all: wander the pad so a duel is never two statues. */
    private void idleRoam() {
        if (ctx.tick < repathAt && ctx.nav.active()) { ctx.nav.tick(); return; }
        repathAt = ctx.tick + 60;
        double a = ctx.rng.nextDouble() * Math.PI * 2;
        double r = 4 + ctx.rng.nextDouble() * 10;
        net.h2020.minestom.ai.compat.Location me = ctx.pos();
        ctx.nav.goTo(new net.h2020.minestom.ai.compat.Location(me.getWorld(), me.getX() + Math.cos(a) * r, me.getY(), me.getZ() + Math.sin(a) * r), 2.0);
        ctx.nav.tick();
    }

    private Player nearest() {
        Player best = null;
        double bd = 1e9;
        World mine = ctx.player.getWorld();
        net.h2020.minestom.ai.api.game.GameManager gm = net.h2020.minestom.ai.api.H2020.find(net.h2020.minestom.ai.api.game.GameManager.class);
        net.h2020.minestom.ai.api.game.Game duel = gm == null ? null : gm.gameOf(ctx.player);
        for (Player p : mine.getPlayers()) {
            if (p == ctx.player || p.isDead()) continue;
            if (duel != null && duel.isSpectator(p)) continue;       // somebody watching the duel is not in it
            // getPlayers() on a world can hand back a body whose location still belongs to the world it left (a bot
            // teleported out this tick), and Location.distance throws across two worlds - which killed the ticker and
            // took the whole server with it. Compare in one world or not at all.
            Location l = p.getLocation();
            if (l.getWorld() != mine) continue;
            double d = ctx.pos().distance(l);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    @Override
    public String toString() { return "ArenaBrain"; }
}
