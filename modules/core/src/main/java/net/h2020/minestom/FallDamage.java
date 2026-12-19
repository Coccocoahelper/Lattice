package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.damage.DamageType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fall damage, which Minestom does not simulate: the server keeps no fall distance.
 *
 * <p>While a player is off the ground their highest y is remembered; when the move event reports them on the
 * ground, the drop from that peak is the fall distance and the damage is the distance over three blocks - the
 * vanilla rule (3 blocks free, then one damage per block).
 */
public final class FallDamage {

    /** Highest y each airborne player has reached. */
    private static final Map<UUID, Double> PEAK = new ConcurrentHashMap<UUID, Double>();

    private FallDamage() { }

    /** Vanilla rule: no damage up to 3 blocks, then one point per block. */
    public static float damageFor(double fallDistance) {
        return fallDistance > 3.0 ? (float) (fallDistance - 3.0) : 0f;
    }

    /** Feed every move of a player; on landing, damage by the fall. */
    public static void onMove(Player p, boolean onGround, Pos to) {
        if (onGround) {
            Double peak = PEAK.remove(p.getUuid());
            if (peak != null) {
                float dmg = damageFor(peak - to.y());
                if (dmg > 0) p.damage(DamageType.FALL, dmg);
            }
        } else {
            Double prev = PEAK.get(p.getUuid());
            if (prev == null || to.y() > prev) PEAK.put(p.getUuid(), to.y());
        }
    }
}
