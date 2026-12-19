package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

/**
 * The explosion knockback the Bed Wars gadgets use (TNT and fireballs), ported from the Bukkit
 * {@code Gadgets.explosionKnockback}: everyone within the radius is pushed away, strongest at the centre.
 *
 * <p>Radius is 4.5 for TNT and 3.5 for a fireball. The velocity is added onto a fifth of the player's own
 * velocity, like the Bukkit original.
 */
public final class ExplosionKnockback {

    private ExplosionKnockback() { }

    /**
     * The velocity an explosion at {@code center} gives a hitbox point, or null when the point is outside the radius.
     * {@code at} is the player's feet plus 0.6 (the chest), as the Bukkit code measures it.
     */
    public static Vec velocity(Vec center, Vec at, double radius) {
        double dx = at.x() - center.x(), dy = at.y() - center.y(), dz = at.z() - center.z();
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d > radius) return null;
        double f = 1.0 - d / radius;
        double nx, ny, nz;
        if (dx * dx + dy * dy + dz * dz < 1.0E-4) { nx = 0; ny = 1; nz = 0; }
        else { nx = dx / d; ny = dy / d; nz = dz / d; }
        double h = 1.35 * f;
        double v = 0.65 + 0.45 * f * Math.max(0.2, ny);
        return new Vec(nx * h, Math.min(1.1, v), nz * h);
    }

    /** Push every player within the radius of an explosion. */
    public static void apply(Instance instance, Vec center, double radius) {
        for (Entity e : instance.getNearbyEntities(center, radius)) {
            if (!(e instanceof Player p)) continue;
            Vec at = new Vec(p.getPosition().x(), p.getPosition().y() + 0.6, p.getPosition().z());
            Vec v = velocity(center, at, radius);
            if (v != null) p.setVelocity(p.getVelocity().mul(0.2).add(v));
        }
    }
}
