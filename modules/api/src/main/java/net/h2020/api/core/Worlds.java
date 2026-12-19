package net.h2020.api.core;

import net.minestom.server.instance.Instance;

/**
 * Names and instances of the worlds that are not games: the lobbies and the practice arena. Registered by whatever
 * owns them, so a module can ask "is this the arena" without linking against the arena code.
 */
public final class Worlds {
    private static volatile String arena;
    private static volatile Instance arenaInstance;

    private Worlds() {}

    public static void arena(String name) { arena = name; }
    public static void arena(String name, Instance instance) { arena = name; arenaInstance = instance; }
    public static String arena() { return arena; }
    public static Instance arenaInstance() { return arenaInstance; }

    public static boolean isArena(Instance w) {
        if (w == null) return false;
        if (arenaInstance != null && arenaInstance == w) return true;
        return arena != null && arena.equals(w.getDimensionName());
    }
}
