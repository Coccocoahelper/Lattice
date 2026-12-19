package net.h2020.minestom;

import net.minestom.server.entity.PlayerSkin;

/**
 * Skins for the player-type NPCs: one profile fetched once from Mojang's session server (cached), so the hub
 * portals are a player skin rather than the default Steve. Falls back to no skin when the lookup fails.
 */
public final class NpcSkins {

    /** A stable, well-known profile (Notch) to pull a human-looking skin from. */
    private static final String SAMPLE_UUID = "069a79f444e94726a5befca90e38aaf5";

    private static PlayerSkin cached;
    private static boolean tried;
    /** One fetched skin per configured username. */
    private static final java.util.Map<String, PlayerSkin> BY_NAME =
            new java.util.concurrent.ConcurrentHashMap<String, PlayerSkin>();

    private NpcSkins() { }

    public static synchronized PlayerSkin defaultSkin() {
        if (tried) return cached;
        tried = true;
        try {
            cached = PlayerSkin.fromUuid(SAMPLE_UUID);
        } catch (Throwable ignored) {
            cached = null;
        }
        return cached;
    }

    /**
     * The skin for a configured username (the Bukkit npc-skins values are player names), fetched once per name
     * from the session server; blank or failed falls back to the default skin.
     */
    public static PlayerSkin skinFor(String username) {
        if (username == null || username.trim().isEmpty()) return defaultSkin();
        String u = username.trim();
        PlayerSkin s = BY_NAME.get(u);
        if (s != null) return s;
        try {
            s = PlayerSkin.fromUsername(u);
        } catch (Throwable ignored) {
            s = null;
        }
        if (s != null) BY_NAME.put(u, s);
        return s != null ? s : defaultSkin();
    }
}
