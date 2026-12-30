package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;

/**
 * Bows. Minestom does not spawn the arrow when a draw finishes, so the server does: an ARROW projectile from the
 * eyes along the look direction, its speed scaled the vanilla 1.8 way by the draw length (a full 20-tick draw is
 * 3.0 blocks/tick; a shorter draw is weaker, never below 0.15 of it).
 */
public final class Bows {

    private Bows() { }

    /** The draw's power: useTicks / 20 capped to 1, floored at 0.15. */
    public static double power(long useTicks) {
        return Math.min(1.0, Math.max(0.15, useTicks / 20.0));
    }

    /** Arrow speed in blocks per tick for a draw: a full draw is 3.0. */
    public static double speed(long useTicks) { return power(useTicks) * 3.0; }

    /** Fire an arrow from the player's eyes along their look direction at the draw's speed. */
    public static EntityProjectile shoot(Player p, long useTicks) {
        Pos at = p.getPosition();
        Vec dir = at.direction();
        Pos eye = new Pos(at.x(), at.y() + p.getEyeHeight(), at.z(), at.yaw(), at.pitch());
        EntityProjectile arrow = new EntityProjectile(p, EntityType.ARROW);
        arrow.setInstance(p.getInstance(), eye);
        arrow.setVelocity(dir.mul(speed(useTicks) * net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND));
        Cosmetics.trailArrow(arrow, p.getUuid());
        return arrow;
    }
}
