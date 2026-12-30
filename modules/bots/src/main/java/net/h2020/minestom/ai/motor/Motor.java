package net.h2020.minestom.ai.motor;

import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.api.bot.BotController;
import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.world.WorldView;

import java.util.function.Supplier;

/**
 * Per-tick input arbitration between AI components. Components write desired keys and prioritised aim requests
 * during the brain's tick; flush() applies them once to the BotController. Keys are "held" only while someone keeps
 * asking for them, so no component can leave a stale key pressed. Aim requests are de-duplicated so the controller's
 * human aim model is not restarted every tick by an almost identical target.
 */
public final class Motor {
    public static final int P_IDLE = 10, P_GLANCE = 20, P_NAV = 30, P_LOOK = 35, P_TASK = 40, P_COMBAT = 50, P_FLICK = 60;

    private final BotController c;

    // desired this tick
    private float forward, strafe;
    private boolean jump, sneak, sprint, left, right;
    private double cps;

    // applied state
    private float aForward = Float.NaN, aStrafe = Float.NaN;
    private Boolean aJump, aSneak, aSprint, aLeft, aRight;
    private double aCps = -1;

    // aim request this tick
    private int prio = -1;
    private int kind; // 1 entity, 2 point, 3 rotation
    private Entity ent;
    private double px, py, pz;
    private float ry, rp;
    private AimIntent intent;
    private double tolerance;

    // last applied aim
    private int lKind;
    private Entity lEnt;
    private double lx, ly, lz;
    private float lYaw, lPitch;
    private AimIntent lIntent;
    private int ticksSinceAim;
    private int lastPrio = -1;

    private int sector = 0;

    private final Supplier<WorldView> world;

    public Motor(BotController c, Supplier<WorldView> world) { this.c = c; this.world = world; }

    public BotController controller() { return c; }

    public void beginTick() {
        forward = 0; strafe = 0; jump = false; sneak = false; sprint = false; left = false; right = false; cps = 0;
        prio = -1;
        plannedStep = false;
        grounded = false;
        ticksSinceAim++;
    }

    // ---------------------------------------------------------------- keys
    public void move(float f, float s) { forward = f; strafe = s; }

    /** This tick's step belongs to a bridge or pillar: the void ahead is where the next block goes. */
    private boolean plannedStep;
    public void plannedStep(boolean v) { plannedStep = v; }
    public float forward() { return forward; }
    public float strafe() { return strafe; }
    /** No jumps for the rest of this tick: the combo this bot is in needs both feet on the block. */
    private boolean grounded;
    public void stayGrounded(boolean v) { grounded = v; if (v) jump = false; }
    public boolean staysGrounded() { return grounded; }

    public void jump(boolean j) {
        // zest tapping is a grounded combo: the W-tap and the burst only work with both feet on the block, so while
        // one is engaged the jump key is refused no matter which system asked for it
        if (j && grounded) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("zest.nojump");
            return;
        }
        jump = j;
    }
    public void sneak(boolean s) { sneak = s; }
    public void sprint(boolean s) { sprint = s; }
    public boolean sneaking() { return sneak; }
    public boolean jumping() { return jump; }
    public void holdLeft(double clicksPerSecond) { left = true; cps = clicksPerSecond; }
    public void holdRight() { right = true; }

    /** Keys for walking in a world direction given the current crosshair yaw (8 key combos, with hysteresis). */
    public void moveToward(double dx, double dz) {
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-4) { move(0, 0); return; }
        float yaw = c.yaw();
        double rad = Math.toRadians(yaw);
        double sin = Math.sin(rad), cos = Math.cos(rad);
        double f = (dx * -sin + dz * cos) / len;
        double s = (dx * cos + dz * sin) / len;
        double ang = Math.toDegrees(Math.atan2(s, f));
        double cur = sector * 45.0;
        if (Math.abs(AIMath.wrap(ang - cur)) > 30.0) {
            int sec = (int) Math.round(ang / 45.0);
            if (sec == -4) sec = 4;
            sector = sec;
        }
        switch (sector) {
            case 0: move(1, 0); break;
            case 1: move(1, 1); break;
            case 2: move(0, 1); break;
            case 3: move(-1, 1); break;
            case 4: case -4: move(-1, 0); break;
            case -1: move(1, -1); break;
            case -2: move(0, -1); break;
            case -3: move(-1, -1); break;
            default: move(1, 0);
        }
    }

    // ---------------------------------------------------------------- aim
    public boolean aimEntity(int p, Entity e, AimIntent i) {
        if (p <= prio || e == null) return false;
        prio = p; kind = 1; ent = e; intent = i;
        return true;
    }

    public boolean aimPoint(int p, Location l, AimIntent i, double tol) {
        if (p <= prio || l == null) return false;
        prio = p; kind = 2; px = l.getX(); py = l.getY(); pz = l.getZ(); intent = i; tolerance = tol;
        return true;
    }

    public boolean aimPoint(int p, Location l, AimIntent i) {
        return aimPoint(p, l, i, i == AimIntent.PRECISE ? 0.12 : 0.6);
    }

    public boolean aimRotation(int p, float yaw, float pitch, AimIntent i, double tolDeg) {
        if (p <= prio) return false;
        prio = p; kind = 3; ry = yaw; rp = AIMath.clamp(pitch, -90f, 90f); intent = i; tolerance = tolDeg;
        return true;
    }

    public int claimedPriority() { return prio; }

    /** Abandon the controller's current aim target (used when idle so the head stops tracking a stale target). */
    public void clearAim() {
        c.clearAim();
        lKind = 0; lEnt = null; lIntent = null; lastPrio = -1;
    }

    public int ticksSinceAim() { return ticksSinceAim; }


    // ---------------------------------------------------------------- footing
    private static final int HELD = 99;
    private final Footing footing = new Footing();
    private final Footing.Body body = new Footing.Body();
    /** World direction of the keys that are down, length 1 or 0. */
    private double dirX, dirZ;
    /** Ticks held at a lip in a row, and ticks left of the way back from it. */
    private int held, inward;

    private void readBody() {
        Location p = c.position();
        net.h2020.minestom.ai.compat.util.Vector v = c.velocity();
        body.set(p.getX(), p.getY(), p.getZ(), v.getX(), v.getY(), v.getZ(), c.onGround());
        double rad = Math.toRadians(c.nextYaw()), sin = Math.sin(rad), cos = Math.cos(rad);
        double dx = -sin * forward + cos * strafe, dz = cos * forward + sin * strafe, len = Math.hypot(dx, dz);
        dirX = len < 1e-4 ? 0 : dx / len;
        dirZ = len < 1e-4 ? 0 : dz / len;
    }

    /** With the keys of this tick held and a jump now: is there a floor where the jump comes down? */
    public boolean jumpLands() {
        readBody();
        return footing.lands(world.get(), body, dirX, dirZ, sprint && forward > 0, true, HELD);
    }

    /** Where the last {@link #jumpLands} came down. */
    public Footing.Body landing() { return footing.end(); }

    /**
     * The last look at the feet before the keys go out, for steps nobody planned over a gap: a jump that comes down
     * nowhere is not jumped, the step that leaves the floor is taken crouched, which stops at the lip, and a body that
     * is already in the air steers back to whatever floor it can still reach.
     */
    private void keepFooting() {
        WorldView wv = world.get();
        readBody();
        boolean run = sprint && forward > 0 && !sneak;
        if (body.ground && Footing.supported(wv, body.x(), body.y(), body.z())) {
            if (jump && !footing.lands(wv, body, dirX, dirZ, run, true, HELD) && !footing.lands(wv, body, dirX, dirZ, run, true, 5)
                    && !footing.lands(wv, body, dirX, dirZ, run, true, 2)) {
                jump = false;
                CombatStats.inc("move.nojump");
            }
            if (!jump && !sneak && !footing.stays(wv, body, dirX, dirZ, run)
                    && !footing.lands(wv, body, dirX, dirZ, run, false, HELD) && !footing.lands(wv, body, dirX, dirZ, run, false, 2)) {
                sneak = true;
                CombatStats.inc("move.edgeguard");
                if (++held > 10) { held = 0; inward = 12; }
            } else if (inward == 0) held = 0;
            // pressed against the same lip for half a second: whatever wants to go that way gets there from the middle
            // of the block, or not at all
            double[] mid = inward > 0 ? Footing.middle(wv, body) : null;
            if (inward > 0) inward--;
            if (mid != null) {
                double mx = mid[0] - body.x(), mz = mid[1] - body.z();
                if (Math.abs(mx) + Math.abs(mz) < 0.15) inward = 0;
                else { moveToward(mx, mz); jump = false; CombatStats.inc("move.inward"); }
            }
            return;
        }
        if (footing.lands(wv, body, dirX, dirZ, run, false, HELD)) return;
        for (int turn = 0; turn <= 8; turn++) {
            // the nearest direction to the one that was asked for, alternating sides; the last try is hands off
            double a = Math.atan2(dirZ, dirX) + Math.toRadians(45) * ((turn + 1) / 2) * (turn % 2 == 0 ? 1 : -1);
            double x = turn == 8 ? 0 : Math.cos(a), z = turn == 8 ? 0 : Math.sin(a);
            if (!footing.lands(wv, body, x, z, false, false, HELD) && !footing.lands(wv, body, x, z, false, false, 3)) continue;
            moveToward(x, z);
            CombatStats.inc("move.airbrake");
            return;
        }
    }

    // ---------------------------------------------------------------- apply
    public void flush() {
        applyAim();
        if (!plannedStep) keepFooting();
        if (aForward != forward || aStrafe != strafe) { c.setMovement(forward, strafe); aForward = forward; aStrafe = strafe; }
        if (aJump == null || aJump != jump) { c.setJumping(jump); aJump = jump; }
        if (aSneak == null || aSneak != sneak) { c.setSneaking(sneak); aSneak = sneak; }
        boolean sp = sprint && forward > 0 && !sneak;
        if (aSprint == null || aSprint != sp) { c.setSprinting(sp); aSprint = sp; }
        if (aLeft == null || aLeft != left || (left && Math.abs(aCps - cps) > 0.25)) {
            c.setLeftHeld(left, cps); aLeft = left; aCps = cps;
        }
        if (aRight == null || aRight != right) { c.setRightHeld(right); aRight = right; }
    }

    private void applyAim() {
        if (prio < 0) return;
        boolean same = lKind == kind && lIntent == intent;
        switch (kind) {
            case 1:
                if (same && lEnt == ent) return;
                c.aimAt(ent, intent);
                lEnt = ent;
                break;
            case 2: {
                if (same) {
                    double dx = px - lx, dy = py - ly, dz = pz - lz;
                    if (dx * dx + dy * dy + dz * dz < tolerance * tolerance) return;
                }
                c.aimAt(new Location(c.position().getWorld(), px, py, pz), intent);
                lx = px; ly = py; lz = pz;
                break;
            }
            case 3:
                if (same && Math.abs(AIMath.wrap(ry - lYaw)) < tolerance && Math.abs(rp - lPitch) < tolerance) return;
                c.aimRotation(ry, rp, intent);
                lYaw = ry; lPitch = rp;
                break;
            default:
                return;
        }
        lKind = kind;
        lIntent = intent;
        lastPrio = prio;
        ticksSinceAim = 0;
    }

    /** Release everything immediately (death, spectating, brain stop). */
    public void halt() {
        beginTick();
        c.setMovement(0, 0); c.setJumping(false); c.setSneaking(false); c.setSprinting(false);
        c.setLeftHeld(false, 0); c.setRightHeld(false);
        aForward = 0; aStrafe = 0; aJump = false; aSneak = false; aSprint = false; aLeft = false; aRight = false;
        clearAim();
    }

    public int lastAppliedPriority() { return lastPrio; }
}
