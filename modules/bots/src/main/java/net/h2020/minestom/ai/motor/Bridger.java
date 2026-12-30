package net.h2020.minestom.ai.motor;

import net.h2020.minestom.ai.BotContext;
import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.block.BlockFace;
import net.h2020.minestom.ai.compat.util.Vector;
import net.h2020.minestom.ai.inv.Inv;
import net.h2020.minestom.ai.perception.Sighting;
import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.world.Shape;
import net.h2020.minestom.ai.world.WorldView;

import java.util.Locale;

/**
 * Bridging over the void the way a player does it: back turned to the travel direction, walking backwards, looking
 * down at the side of the block underfoot, right-clicking when the crosshair is on that side.
 * <p>
 * Everything follows from one distance: h, how far the body centre is past the edge of the support block. The ray
 * leaves the eye, comes back by h and has dropped h * tan(pitch) / cos(head turn) when it meets the block's side, so
 * there is one pitch that hits the side at the distance where a crouching body comes to rest (h = 0.25..0.30). The
 * click goes out only when the real crosshair is on the face, never on a timer.
 * <p>
 * The view is set once, before the first step, and then stays: the bot stands on the block until the crosshair is where
 * it belongs, and from there on only the feet and shift work. It is set again only after a look up, or when a hit pushed
 * the body off its line, and each time standing on the block. {@link #setView} is the one place that picks it.
 * <p>
 * A diagonal is walked over the corners of the blocks: straight back, one key. A crouched body comes to rest over the
 * corner, and from there one ray meets the side of the block underfoot, and once a block is on it, the side of that
 * new block: two clicks, two blocks, and the next corner is one step on. Where walls leave no room for that the
 * diagonal is built as a staircase, one side after the other.
 * <p>
 * A technique is two numbers: how far the head is turned off the line, and where shift goes down.
 */
public final class Bridger {
    public enum Result { RUNNING, DONE, FAILED }

    public enum Tech {
        /** Half sideways, shift held, stops to think. */
        NOOB(30, ALWAYS),
        /** Straight back, shift held the whole way: slow and safe. */
        SHIFT(0, ALWAYS),
        /** Straight back, a tap of shift at every edge. */
        SPEED(0, -0.10),
        /** Head at 45 degrees, S and one strafe key, a tap at every edge. */
        NINJA(45, -0.05),
        /** Straight back without shift; it only goes down to save a missed click. */
        BREEZILY(0, NEVER);

        final float head;
        final double shiftAt;

        Tech(float head, double shiftAt) { this.head = head; this.shiftAt = shiftAt; }

        /** By name, null for anything that is not a technique ("auto"). */
        public static Tech of(String name) {
            if (name == null) return null;
            for (Tech t : values()) if (t.name().equalsIgnoreCase(name.trim())) return t;
            return null;
        }
    }

    private static final double ALWAYS = -9, NEVER = 9;
    /** Where the body is when the click should land, and the drop from the eye to the point it aims at. */
    private static final double REACH = 0.27, DROP = 2.0;
    /** A crouched body is held at 0.3 past the edge; beyond this an uncrouched one falls. */
    private static final double LIP = 0.28;
    /**
     * The same for a corner: the horizontal way back to it from where the crouched body rests, and how far along the
     * diagonal from the middle of the block the body stands when h is 0 (it falls at h = 0.3 like at a straight edge).
     */
    private static final double CORNER_REACH = 0.41, CORNER = Math.sqrt(0.5) * 1.6 - 0.3;
    private static final int GIVE_UP = 100;
    /** Ticks at the lip without a click before the feet try again from the middle of the block. */
    private static final int RESTEP = 12;

    /** Turning on the spot, walking and clicking with a still view, stopping for a look up, looking up. */
    private enum Phase { AIM, WALK, STOP, LOOK }

    private static long launchTicks, launchCount;

    private final BotContext ctx;
    private Tech tech, forced;
    private Phase phase = Phase.AIM;
    private boolean active, retreating, restep;
    /** Diagonal over the corners; half = the first of the two blocks of this corner is down. */
    private boolean corner, half;
    /** The crouched body has come to rest over the corner. */
    private boolean over;
    /** Support block, the step to the next one, and the direction of the whole bridge. */
    private int sx, sy, sz, dx, dz, vx, vz;
    /** Steps left along each axis: a diagonal bridge is a staircase that alternates them. */
    private int leftX, leftZ;
    private int placed, needed;
    private int ticks, onBlock, cooldown, reaction, rejected, pause, waiting, swapWait;
    private int side, blocksToGlance, glance, still;
    private Location glanceAt;
    private long shiftUntil, hurt;
    private float yaw, pitch;
    private double shiftAt;

    public Bridger(BotContext ctx) { this.ctx = ctx; }

    public boolean active() { return active; }
    /** The view is set and the feet are at work. */
    public boolean walking() { return active && phase == Phase.WALK && !retreating; }
    public int placed() { return placed; }
    public int needed() { return needed; }
    public int dirX() { return dx; }
    public int dirZ() { return dz; }
    public Tech tech() { return tech; }
    /** One technique for this bot's bridges (the practice drills), null = its own. */
    public void forceTech(Tech t) { forced = t; }
    public void cancel() { active = false; }

    /** Average ticks from the start of a bridge to its first block. */
    public static double averageLaunchTicks() { return launchCount == 0 ? 0 : launchTicks / (double) launchCount; }

    /** Bridge `count` cells in (dx,dz) from the block under (fx,fy,fz); both non-zero is a diagonal. */
    public void start(int dx, int dz, int fx, int fy, int fz, int count) {
        vx = dx; vz = dz;
        sx = fx; sy = fy - 1; sz = fz;
        leftX = dx == 0 ? 0 : count; leftZ = dz == 0 ? 0 : count;
        needed = leftX + leftZ; placed = 0;
        this.dx = 0; this.dz = 0;
        tech = choose();
        corner = dx != 0 && dz != 0 && openDiagonal(count);
        half = false;
        double skill = ctx.persona.skill.overall;
        side = ctx.rng.nextBoolean() ? 1 : -1;
        setView(skill);
        // the less practised, the earlier shift goes down
        shiftAt = tech.shiftAt + (corner && tech.shiftAt != ALWAYS && tech.shiftAt != NEVER ? 0.12 : 0) - (tech.shiftAt == NEVER ? 0 : ctx.rng.nextDouble() * 0.25 * (1 - skill));
        blocksToGlance = nextGlance();
        ticks = 0; onBlock = 0; cooldown = 0; reaction = -1; rejected = 0; pause = 0; waiting = 0; swapWait = 0;
        glance = 0; shiftUntil = 0;
        retreating = false; restep = false;
        phase = Phase.AIM; still = 0;
        hurt = ctx.combat.lastHurtTick();
        active = corner || nextStep();
        CombatStats.inc("bridge.start");
        CombatStats.inc("bridge.tech." + id());
    }

    private Tech choose() {
        if (forced != null) return forced;
        if (BridgeTuning.forceTech != null) return BridgeTuning.forceTech;
        if (BridgeTuning.diagonalStance && diagonal()) return Tech.NINJA;
        Tech own = ctx.persona.bridgeTech;
        // somebody is close: let go of shift, unless it is all the bot knows
        if (own == Tech.SHIFT && ctx.persona.skill.overall > 0.3 && ctx.perception.enemiesWithin(14) > 0) return Tech.SPEED;
        return own;
    }

    private boolean diagonal() { return vx != 0 && vz != 0; }

    /** Degrees between the head and the block side it looks at: on a diagonal, straight back is already 45. */
    private float headTurn() { return diagonal() ? 45 : tech.head; }

    /** Where the head stays for the whole bridge, a staircase included; the less practised, the less exact. */
    private void setView(double skill) {
        double off = 1.3 - skill;
        if (corner) {
            // straight back is the whole aim here: a degree off it and the body leaves the line of the corners
            yaw = AIMath.wrap(AIMath.yawOf(vx, vz) + 180 + (float) (AIMath.clamp(ctx.rng.nextGaussian(), -1.5, 1.5) * 0.4 * off));
            pitch = (float) (Math.toDegrees(Math.atan(DROP / CORNER_REACH)) + AIMath.clamp(ctx.rng.nextGaussian(), -1.5, 1.5) * 0.4 * off);
            return;
        }
        yaw = AIMath.wrap(AIMath.yawOf(vx, vz) + 180 + (diagonal() ? 0 : tech.head * side)
                + (float) (AIMath.clamp(ctx.rng.nextGaussian(), -1.5, 1.5) * off));
        pitch = (float) (Math.toDegrees(Math.atan(DROP * Math.cos(Math.toRadians(headTurn())) / REACH))
                + AIMath.clamp(ctx.rng.nextGaussian(), -1.5, 1.5) * 0.35 * off);
    }

    private boolean viewSet() {
        return Math.abs(AIMath.angleDiff(ctx.c.yaw(), yaw)) < 0.01 && Math.abs(ctx.c.pitch() - pitch) < 0.01;
    }

    private boolean floor(int x, int z) { return Shape.floor(ctx.world().shape(x, sy, z)); }

    private boolean open(int x, int z) { return ctx.world().passable(x, sy + 1, z) && ctx.world().passable(x, sy + 2, z); }

    /** Room for the body to go over every corner on the way. */
    private boolean openDiagonal(int count) {
        for (int i = 0; i < count; i++) {
            int x = sx + vx * i, z = sz + vz * i;
            if (!open(x + vx, z) || !open(x, z + vz) || !open(x + vx, z + vz)) return false;
        }
        return true;
    }

    /** Count the blocks that are down and move on to the last corner that is finished. */
    private boolean cornersDone() {
        if (!half && (floor(sx + vx, sz) || floor(sx, sz + vz))) { half = true; blockDown(); }
        while (floor(sx + vx, sz + vz)) {
            sx += vx; sz += vz;
            leftX--; leftZ--;
            if (!half) placed++;
            half = false;
            blockDown();
            if (leftX <= 0) return true;
            if (floor(sx + vx, sz) || floor(sx, sz + vz)) { half = true; blockDown(); }
        }
        return false;
    }

    /** Point (dx,dz) at the next block. False when a wall is in the way on every axis that is left. */
    private boolean nextStep() {
        boolean xFirst = leftX > leftZ || (leftX == leftZ && Shape.floor(ctx.world().shape(sx + vx, sy, sz)));
        for (int i = 0; i < 2; i++, xFirst = !xFirst) {
            if ((xFirst ? leftX : leftZ) == 0) continue;
            int nx = xFirst ? vx : 0, nz = xFirst ? 0 : vz;
            WorldView wv = ctx.world();
            if (!wv.passable(sx + nx, sy + 1, sz + nz) || !wv.passable(sx + nx, sy + 2, sz + nz)) continue;
            dx = nx; dz = nz;
            return true;
        }
        return false;
    }

    public Result tick() {
        if (!active) return Result.FAILED;
        ticks++;
        ctx.motor.plannedStep(true);
        WorldView wv = ctx.world();
        Location pos = ctx.pos();
        if (pos.getY() < sy + 0.3) {
            CombatStats.inc("bridge.fell." + id());
            return end(Result.FAILED);
        }
        if (corner && cornersDone()) { CombatStats.inc("bridge.done." + id()); return end(Result.DONE); }
        while (!corner && Shape.floor(wv.shape(sx + dx, sy, sz + dz))) {
            advance();
            if (placed >= needed) { CombatStats.inc("bridge.done." + id()); return end(Result.DONE); }
            if (!nextStep()) return end(Result.FAILED);
        }
        // body relative to the support block: h past the edge, lat off the line
        double along = (pos.getX() - sx - 0.5) * dx + (pos.getZ() - sz - 0.5) * dz;
        double lat = (pos.getX() - sx - 0.5) * -dz + (pos.getZ() - sz - 0.5) * dx;
        double h = along - 0.5;
        if (corner) {
            along = ((pos.getX() - sx - 0.5) * vx + (pos.getZ() - sz - 0.5) * vz) * Math.sqrt(0.5);
            lat = ((pos.getX() - sx - 0.5) * -vz + (pos.getZ() - sz - 0.5) * vx) * Math.sqrt(0.5);
            // off the line one side reaches the lip earlier
            h = along + Math.abs(lat) - CORNER;
            over = ctx.player.isSneaking() && h > 0.15 && Math.abs(lat) < 0.07;
        }

        if (ctx.c.containerOpen() && !Inv.ownInventoryOpen(ctx.player, ctx.c)) ctx.c.closeWindow();
        if (++onBlock > GIVE_UP || rejected > 6) retreating = true;
        if (retreating || !holdBlock()) return retreat(pos, h);

        if (phase == Phase.STOP || phase == Phase.LOOK) { lookAround(); return Result.RUNNING; }
        if (phase == Phase.WALK && lookDue(h)) { phase = Phase.STOP; still = 0; lookAround(); return Result.RUNNING; }

        double line = corner ? 0 : line();
        boolean hit = ctx.combat.lastHurtTick() != hurt;
        hurt = ctx.combat.lastHurtTick();
        if (phase == Phase.WALK && (!viewSet() || !ctx.c.onGround() || hit && Math.abs(lat - line) > 0.25)) {
            phase = Phase.AIM;
            still = 0;
            CombatStats.inc("bridge.reaim." + id());
        }
        // a quick turn of the wrist, then nothing: the same request every tick keeps the view where it is
        ctx.motor.aimRotation(Motor.P_TASK, yaw, pitch,
                ctx.persona.skill.overall > 0.5 ? AimIntent.FLICK : AimIntent.COMBAT, 0);
        if (phase == Phase.AIM) {
            standStill(pos, h, lat);
            boolean lined = !corner || Math.abs(lat) < 0.12 || onBlock > 30;
            still = viewSet() && ctx.c.onGround() && h <= 0 && lined ? still + 1 : 0;
            if (still < 2) return Result.RUNNING;
            phase = Phase.WALK;
        }
        boolean clicked = click();
        if (restep && h < -0.1) restep = false;
        walk(along, lat, line);
        shift(h, clicked);
        waiting = !clicked && h > 0.2 ? waiting + 1 : 0;
        if (waiting > RESTEP) { restep = true; waiting = 0; }
        return Result.RUNNING;
    }

    /** On the block, crouched wherever a step too far would be one into the void. */
    private void standStill(Location pos, double h, double lat) {
        boolean out = h > -0.05 || Math.abs(lat) > (corner ? 0.08 : 0.45);
        ctx.motor.sneak(placed > 0 || h > -0.45 || out);
        if (out) ctx.motor.moveToward(sx + 0.5 - pos.getX(), sz + 0.5 - pos.getZ());
        else ctx.motor.move(0, 0);
    }

    /** The next block is down: it is the support now. */
    private void advance() {
        sx += dx; sz += dz;
        if (dx != 0) leftX--; else leftZ--;
        blockDown();
    }

    private void blockDown() {
        placed++;
        blocksToGlance--;
        if (placed == 1) { launchTicks += ticks; launchCount++; }
        CombatStats.inc("bridge.block." + id());
        double skill = ctx.persona.skill.overall;
        if (tech == Tech.NOOB && ctx.rng.nextDouble() < 0.3) pause = AIMath.range(ctx.rng, 4, 14);
        shiftUntil = ctx.tick + AIMath.range(ctx.rng, 0, skill > 0.6 ? 1 : 3);     // the finger comes up a moment later
        onBlock = 0; reaction = -1; rejected = 0; waiting = 0; restep = false;
    }

    /** Right-click when the crosshair is on a side that puts the block in the next cell. */
    private boolean click() {
        if (cooldown > 0) { cooldown--; return false; }
        if (!Inv.holding(ctx.player, Inv.BLOCK)) return false;
        Block b = ctx.c.targetedBlock();
        BlockFace f = ctx.c.targetedFace();
        boolean on = b != null && f != null && b.getY() + f.getModY() == sy && next(b.getX() + f.getModX(), b.getZ() + f.getModZ());
        if (!on) { reaction = -1; return false; }
        // holding shift there is time to react; in the other techniques the click is on the beat
        if (reaction < 0) reaction = tech.shiftAt == ALWAYS
                ? AIMath.range(ctx.rng, 0, ctx.persona.skill.overall > 0.6 ? 1 : 3) : 0;
        if (reaction-- > 0) return false;
        ctx.c.rightClick();
        // the finger of a corner clicks twice, not as fast as it can
        cooldown = corner ? AIMath.range(ctx.rng, 1, ctx.persona.skill.overall > 0.6 ? 2 : 4) : 1;
        rejected++;
        return true;
    }

    /** How far off the middle of the block the body has to be for the crosshair to meet the middle of its side. */
    private double line() {
        double rad = Math.toRadians(yaw), lx = -Math.sin(rad), lz = Math.cos(rad);
        double back = lx * dx + lz * dz;
        return back > -0.3 ? 0 : AIMath.clamp(REACH * (lx * -dz + lz * dx) / back, -0.3, 0.3);
    }

    /** Is this the cell the next block belongs in? At a corner either side will do for the first of the two. */
    private boolean next(int x, int z) {
        if (!corner) return x == sx + dx && z == sz + dz;
        if (x == sx + vx && z == sz + vz) return true;
        // the first one waits until both feet have come to rest at the lip: clicked on the way there, the body slides on
        // past the new block, a little further off the line at every corner
        return (!half && over || waiting > 6) && (x == sx + vx && z == sz || x == sx && z == sz + vz);
    }

    /** Keys toward the lip, on the line; back to the middle first when the last try did not get a block down. */
    private void walk(double along, double lat, double line) {
        if (pause > 0) { pause--; ctx.motor.move(0, 0); return; }
        if (corner) {
            // back is the only key, unless something has pushed the body off the line of the corners
            float side = half || Math.abs(lat) < 0.25 ? 0 : (float) -Math.signum(lat);
            ctx.motor.move(restep ? 1 : -1, side);
            return;
        }
        double fwd = restep ? -0.3 - along : 0.5 + LIP + 0.05 - along, sideways = (line - lat) * 1.5;
        ctx.motor.moveToward(dx * fwd - dz * sideways, dz * fwd + dx * sideways);
    }

    private void shift(double h, boolean clicked) {
        boolean gap = corner || !Shape.floor(ctx.world().shape(sx + dx, sy, sz + dz));
        Vector v = ctx.c.velocity();
        double next = h + (corner ? (v.getX() * vx + v.getZ() * vz) * Math.sqrt(0.5) : v.getX() * dx + v.getZ() * dz) + 0.1;
        boolean down = tech.shiftAt == ALWAYS || ctx.tick < shiftUntil || pause > 0 || restep;
        if (gap && (corner || !clicked)) down |= h > shiftAt || next > LIP;
        ctx.motor.sneak(down);
    }

    /** A look up now and then, only from well on the block: at whoever follows, or at where the bridge leads. */
    private boolean lookDue(double h) {
        if (h > -0.25) return false;
        boolean heard = ctx.perception.glanceDue();
        if (blocksToGlance > 0 && !heard) return false;
        glanceAt = heard ? ctx.perception.takeGlance() : behind();
        if (glanceAt == null) glanceAt = ctx.eye().clone().add(vx * 12, 0, vz * 12);
        glance = AIMath.range(ctx.rng, 8, 16);
        blocksToGlance = nextGlance();
        return true;
    }

    /** Crouch and stop, look, and then set the view again before the next step. */
    private void lookAround() {
        ctx.motor.move(0, 0);
        ctx.motor.sneak(true);
        onBlock = 0;
        if (phase == Phase.STOP) {
            ctx.motor.aimRotation(Motor.P_TASK, yaw, pitch, AimIntent.PRECISE, 0);
            Vector v = ctx.c.velocity();
            if (++still > 2 && Math.abs(v.getX()) + Math.abs(v.getZ()) < 0.01) phase = Phase.LOOK;
            return;
        }
        ctx.motor.aimPoint(Motor.P_TASK, glanceAt, AimIntent.GLANCE);
        if (--glance <= 0) { phase = Phase.AIM; still = 0; }
    }

    private int nextGlance() {
        return tech == Tech.NOOB ? AIMath.range(ctx.rng, 12, 20)
                : AIMath.range(ctx.rng, 12, 20) + (int) (12 * ctx.persona.skill.overall);
    }

    /** Eye level of an enemy on the bridge behind us, null if there is none. */
    private Location behind() {
        Location me = ctx.pos();
        for (Sighting s : ctx.perception.all()) {
            if (!s.known || s.ally || s.lastPos == null) continue;
            Location e = s.estimate(ctx.tick);
            if (e == null || e.getWorld() != me.getWorld() || e.distance(me) > 24) continue;
            if ((e.getX() - me.getX()) * vx + (e.getZ() - me.getZ()) * vz < 0) return e.clone().add(0, 1.2, 0);
        }
        return null;
    }

    /** False when there is nothing left to bridge with. */
    private boolean holdBlock() {
        if (Inv.holding(ctx.player, Inv.BLOCK)) return true;
        if (!Inv.has(ctx.player, Inv.BLOCK)) return false;
        // a hotbar swap lands one ping later: don't click it back and forth
        if (swapWait > 0) swapWait--;
        else if (!Inv.equip(ctx.player, ctx.c, Inv.BLOCK, 1)) swapWait = 8;
        return true;
    }

    /** Never just let go of shift over the void: back onto the block first, then give the bridge up. */
    private Result retreat(Location pos, double h) {
        if (!retreating) { retreating = true; onBlock = 0; }
        ctx.motor.sneak(true);
        ctx.motor.moveToward(sx + 0.5 - pos.getX(), sz + 0.5 - pos.getZ());
        if (h > -0.2 && onBlock < GIVE_UP + 40) return Result.RUNNING;
        CombatStats.inc("bridge.giveup." + id());
        return end(Result.FAILED);
    }

    private Result end(Result r) {
        active = false;
        return r;
    }

    private String id() { return tech.name().toLowerCase(Locale.ROOT); }
}
