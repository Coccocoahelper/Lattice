package net.h2020.api.map;

import net.h2020.api.game.GameFamily;
import net.minestom.server.instance.Instance;

/**
 * Slime-backed world spawning, so a game or a replay can get its own copy of a map instead of sharing one.
 * On Minestom the spawner is backed by the core SlimeReader / SlimeWorldBuilder.
 */
public final class SlimeWorlds {

    /** Supplies worlds. Names are map names, optionally qualified by family. */
    public interface Spawner {
        boolean has(String mapName);
        boolean ready(String mapName);
        Instance spawn(String mapName, String purpose);
        void release(Instance instance);
    }

    private static volatile Spawner spawner;

    private SlimeWorlds() {}

    public static void spawner(Spawner s) { spawner = s; }

    public static boolean available() { return spawner != null; }

    public static boolean has(String mapName) {
        Spawner s = spawner;
        return s != null && mapName != null && s.has(mapName);
    }

    public static boolean ready(String mapName) {
        Spawner s = spawner;
        return s != null && mapName != null && s.ready(mapName);
    }

    public static Instance spawn(String mapName, String purpose) {
        Spawner s = spawner;
        return s == null ? null : s.spawn(mapName, purpose);
    }

    public static boolean has(String mapName, GameFamily family) {
        Spawner s = spawner;
        return s != null && mapName != null && (s instanceof FamilySpawner
                ? ((FamilySpawner) s).has(mapName, family) : s.has(mapName));
    }

    public static boolean ready(String mapName, GameFamily family) {
        Spawner s = spawner;
        return s != null && mapName != null && (s instanceof FamilySpawner
                ? ((FamilySpawner) s).ready(mapName, family) : s.ready(mapName));
    }

    public static Instance spawn(String mapName, GameFamily family, String purpose) {
        Spawner s = spawner;
        if (s == null) return null;
        return s instanceof FamilySpawner
                ? ((FamilySpawner) s).spawn(mapName, family, purpose) : s.spawn(mapName, purpose);
    }

    public static void release(Instance instance) {
        Spawner s = spawner;
        if (s != null && instance != null) s.release(instance);
    }

    /** A spawner that can resolve a map within its family, not just by name. */
    public interface FamilySpawner extends Spawner {
        boolean has(String mapName, GameFamily family);
        boolean ready(String mapName, GameFamily family);
        Instance spawn(String mapName, GameFamily family, String purpose);
    }
}
