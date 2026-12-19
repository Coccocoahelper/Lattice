package net.h2020.minestom.ai.api.core;

import net.h2020.minestom.ai.compat.World;

public final class Worlds {
    private static volatile String arena;
    private Worlds() {}
    public static void arena(String name) { arena = name; }
    public static String arena() { return arena; }
    public static boolean isArena(World w) { return w != null && arena != null && arena.equals(w.getName()); }
}
