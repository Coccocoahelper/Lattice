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
}
