package net.h2020.minestom;

import net.h2020.minestom.ai.BotAI;
import net.h2020.minestom.ai.BotContext;
import net.h2020.minestom.ai.brain.BaseBrain;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * How bots leave the ground before they fall into the void: every tick of the last seconds is kept per bot, and a body
 * that is well below its last floor with nothing under it is reported once with what it was doing when it left.
 */
final class FallTrace {

    private static final int KEPT = 50;

    private record Moment(int tick, Pos at, boolean ground, String task, String nav, float forward, float strafe,
                          boolean jump, boolean sneak, boolean engaged, int sinceHit, int sinceBridge, boolean clutch) { }

    private static final class Track {
        final Deque<Moment> last = new ArrayDeque<>();
        int hitAt = -1000;
        long hurtSeen = Long.MIN_VALUE;
        boolean reported;
        String cause;
    }

    private final BedwarsGame game;
    private final Map<UUID, Track> tracks = new HashMap<>();
    /** Cause to {falls, of these deaths}. */
    private final Map<String, int[]> causes = new TreeMap<>();
    private final boolean print = Boolean.getBoolean("lattice.botgame.falls");

    FallTrace(BedwarsGame game) { this.game = game; }

    void tick(List<Bot> bots, int tick) {
        for (Bot b : bots) {
            Track t = tracks.computeIfAbsent(b.uuid(), k -> new Track());
            BaseBrain brain = BotAI.brainOf(b.player());
            BotContext ctx = brain == null ? null : brain.context();
            Player body = (Player) b.entity();
            if (ctx == null || b.isRemoved() || game.isOut(b.uuid()) || game.respawning(b.uuid())
                    || body.getInstance() != game.arena().instance()) {
                if (t.reported && t.cause != null) causes.get(t.cause)[1]++;
                t.last.clear();
                t.reported = false;
                t.cause = null;
                continue;
            }
            long hurt = ctx.combat.lastHurtTick();
            if (hurt != t.hurtSeen) { if (t.hurtSeen != Long.MIN_VALUE) t.hitAt = tick; t.hurtSeen = hurt; }
            boolean ground = ctx.c.onGround();
            t.last.addLast(new Moment(tick, body.getPosition(), ground, brain.taskName(), ctx.nav.describe(),
                    ctx.motor.forward(), ctx.motor.strafe(), ctx.motor.jumping(), ctx.motor.sneaking(), ctx.combat.engaged(),
                    tick - t.hitAt, (int) Math.min(9999, ctx.tick - ctx.nav.lastBridgeTick()),
                    ctx.tick - ctx.combat.lastClutchTick() < 5));
            while (t.last.size() > KEPT) t.last.removeFirst();
            if (ground) { t.reported = false; t.cause = null; continue; }
            if (t.reported) continue;
            Moment left = null;
            for (Moment m : t.last) if (m.ground) left = m;
            Pos at = body.getPosition();
            if (left == null || at.y() > left.at.y() - 3 || !overVoid(body.getInstance(), at)) continue;
            t.reported = true;
            t.cause = cause(body.getInstance(), left, t);
            causes.computeIfAbsent(t.cause, k -> new int[2])[0]++;
            if (print) System.out.println(describe(b, left, t, tick));
        }
    }

    private static boolean overVoid(Instance in, Pos at) {
        for (int y = at.blockY(); y > at.blockY() - 45 && y > -60; y--)
            if (in.getBlock(at.blockX(), y, at.blockZ()).solid()) return false;
        return true;
    }

    private static String cause(Instance in, Moment left, Track t) {
        Moment after = null;
        for (Moment m : t.last) if (m.tick == left.tick + 1) after = m;
        boolean floorGone = true;
        for (double dx : new double[]{-0.29, 0.29}) for (double dz : new double[]{-0.29, 0.29})
            if (in.getBlock(left.at.add(dx, -0.1, dz)).solid()) floorGone = false;
        if (t.hitAt >= left.tick - 40 || after != null && after.at.distance(left.at) > 0.5) return "hit";
        if (left.task.equals("void")) return "on purpose";
        if (floorGone) return "over the edge";
        String move = left.nav.contains("BRIDGE") ? "bridging" : left.nav.contains("PARKOUR") ? "parkour"
                : left.nav.contains("DROP") ? "drop" : left.nav.startsWith("MOVING") ? "walk"
                : left.nav.startsWith("PLANNING") ? "planning" : "no route";
        boolean jumped = left.jump || after != null && after.at.y() > left.at.y() + 0.2;
        return move + (jumped ? ", jumped" : "") + (left.engaged ? ", fighting" : "");
    }

    private static String describe(Bot b, Moment left, Track t, int tick) {
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT,
                "[fall] %ds %s: %s | task=%s nav=%s left %.2f,%.2f,%.2f sinceHit=%d sinceBridge=%d | ", tick / 20, b.name(),
                t.cause, left.task, left.nav, left.at.x(), left.at.y(), left.at.z(), left.sinceHit, left.sinceBridge));
        List<Moment> trail = new ArrayList<>(t.last);
        for (Moment m : trail) {
            if (m.tick < left.tick - 8 || m.tick > left.tick + 6) continue;
            out.append(String.format(Locale.ROOT, "%d:%.2f,%.2f,%.2f y%.0f %s%s%s%s%.0f/%.0f %s; ", m.tick - left.tick, m.at.x(),
                    m.at.y(), m.at.z(), m.at.yaw(), m.ground ? "G" : "-", m.jump ? "J" : "", m.sneak ? "S" : "", m.clutch ? "C" : "",
                    m.forward, m.strafe, m.nav));
        }
        return out.toString();
    }

    void report() {
        for (Map.Entry<String, int[]> e : causes.entrySet())
            System.out.println("[falls] " + e.getKey() + ": " + e.getValue()[0] + " falls, " + e.getValue()[1] + " deaths");
    }
}
