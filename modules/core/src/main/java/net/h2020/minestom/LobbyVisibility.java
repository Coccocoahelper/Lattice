package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lobby player visibility (the dye in slot 7), persisted in {@link Profiles.Profile#playersHidden} like main's
 * {@code ProfileData.playersHidden}. The HIDDEN set mirrors the profile for fast lookups.
 */
public final class LobbyVisibility {

    private static final Set<UUID> HIDDEN = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Long> COOLDOWN = new ConcurrentHashMap<UUID, Long>();

    private LobbyVisibility() { }

    public static boolean isHidden(UUID player) { return HIDDEN.contains(player); }

    /** Load the persisted preference into the session set on join. */
    public static void sync(Player p) {
        if (p == null || Lobby.isBot(p)) return;
        Profiles.Profile pr = Profiles.get(p);
        if (pr.playersHidden) HIDDEN.add(p.getUuid());
        else HIDDEN.remove(p.getUuid());
    }

    /** Flip the preference, respecting the 3-second cooldown, and persist it on the profile. */
    public static boolean toggle(Player p) {
        if (p == null) return false;
        UUID id = p.getUuid();
        long now = System.currentTimeMillis();
        Long last = COOLDOWN.get(id);
        if (last != null && now - last < 3000L) return isHidden(id);
        COOLDOWN.put(id, now);
        boolean hidden;
        if (HIDDEN.contains(id)) { HIDDEN.remove(id); hidden = false; }
        else { HIDDEN.add(id); hidden = true; }
        Profiles.Profile pr = Profiles.get(p);
        pr.playersHidden = hidden;
        if (!Lobby.isBot(p)) pr.real = true;
        Profiles.save();
        return hidden;
    }

    /** Legacy session-only toggle. */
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

    private static void payerHide(Player viewer, Player other) {
        try { other.removeViewer(viewer); } catch (Throwable ignored) { }
    }

    private static void payerShow(Player viewer, Player other) {
        try { other.addViewer(viewer); } catch (Throwable ignored) { }
    }
}
