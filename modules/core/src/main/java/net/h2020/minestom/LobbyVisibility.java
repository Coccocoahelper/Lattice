package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lobby player visibility (the dye in slot 7). Minestom's entity tracker decides who sees whom, so this keeps the
 * preference and the lobby board honours it by moving hidden players out of each other's viewer set where possible;
 * the toggle itself is always remembered for the session.
 */
public final class LobbyVisibility {

    private static final Set<UUID> HIDDEN = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Long> COOLDOWN = new ConcurrentHashMap<UUID, Long>();

    private LobbyVisibility() { }

    public static boolean isHidden(UUID player) { return HIDDEN.contains(player); }

    /** Flip the preference, respecting the Bukkit 3-second cooldown. Returns the new state. */
    public static boolean toggle(UUID player) {
        long now = System.currentTimeMillis();
        Long last = COOLDOWN.get(player);
        if (last != null && now - last < 3000L) return isHidden(player);
        COOLDOWN.put(player, now);
        if (!HIDDEN.add(player)) HIDDEN.remove(player);
        return isHidden(player);
    }

    public static void apply(Player viewer) {
        if (viewer.getInstance() == null) return;
        boolean hide = isHidden(viewer.getUuid());
        for (Player other : viewer.getInstance().getPlayers()) {
            if (other == viewer) continue;
            if (hide) payerHide(viewer, other);
            else payerShow(viewer, other);
        }
    }

    /** Best-effort viewer-set update: Minestom exposes entity viewer sets, not a per-viewer hide call. */
    private static void payerHide(Player viewer, Player other) {
        try { other.removeViewer(viewer); } catch (Throwable ignored) { }
    }

    private static void payerShow(Player viewer, Player other) {
        try { other.addViewer(viewer); } catch (Throwable ignored) { }
    }
}
