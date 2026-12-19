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

    /** True when this body must never take fall damage: spectator mode, flying, or a game ghost. */
    public static boolean immune(Player p, Object runningGame) {
        if (p == null) return true;
        if (p.getGameMode() == net.minestom.server.entity.GameMode.SPECTATOR || p.isFlying()) return true;
        return runningGame instanceof LatticeGame game && game.isGhost(p);
    }

    /** Feed every move of a player; on landing, damage by the fall. */
    public static void onMove(Player p, boolean onGround, Pos to) {
        onMove(p, onGround, to, null);
    }

    /** Feed a move with the running game, so ghosts/spectators are reset and never damaged. */
    public static void onMove(Player p, boolean onGround, Pos to, Object runningGame) {
        if (immune(p, runningGame)) {
            reset(p.getUuid());
            return;
        }
        float dmg = track(p.getUuid(), onGround, to.y());
        if (dmg > 0) p.damage(DamageType.FALL, dmg);
    }

    /**
     * Track one move for a body without touching the entity: returns the damage its landing should take
     * (0 while airborne, or on a safe drop). Kept separate so the tracking can be exercised headless.
     */
    public static float track(UUID id, boolean onGround, double y) {
        if (onGround) {
            Double peak = PEAK.remove(id);
            return peak == null ? 0f : damageFor(peak - y);
        }
        Double prev = PEAK.get(id);
        if (prev == null || y > prev) PEAK.put(id, y);
        return 0f;
    }

    /** Forget a player's airborne peak (teleport, respawn, disconnect). */
    public static void reset(UUID player) { PEAK.remove(player); }
}
