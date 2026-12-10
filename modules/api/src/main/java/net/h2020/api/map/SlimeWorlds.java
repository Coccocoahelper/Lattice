package net.h2020.api.map;

import net.h2020.api.game.GameFamily;
import org.bukkit.World;

/**
 * Slime-backed world spawning, so a game or a replay can get its own copy of a map instead of sharing one.
 *
 * <p>{@code net.h2020.maps.SlimeWorlds} in the core plugin installs itself here when Continued Slime World Manager is
 * present. Everything that wants a private world goes through this type, which keeps the replay and game modules free
 * of the world manager's own classes.
 *
 * <p>The {@code family} overloads exist because a map NAME is not unique: the archive holds a Bedwars and a Skywars
 * {@code Frost} (and Glacier, Temple, Sanctuary, Courtyard...). Those worlds are stored nested as
 * {@code <family>/<id>} so each has its own file; the flat overloads remain for the lobbies and for any install whose
 * worlds still sit at the top level.
 */
public final class SlimeWorlds {

    /** Supplies worlds. Names are slime world names (the map's folder, lower case). */
    public interface Spawner {
        /** True when the world manager is loaded and this map has a slime file. */
        boolean has(String mapName);
        /** True when a copy of this map is already built, so {@link #spawn} will answer immediately. */
        boolean ready(String mapName);
        /**
         * A fresh, private, already generated world for this map, or null when one is not ready right now. The caller
         * owns it and must hand it back with {@link #release(World)}.
         */
        World spawn(String mapName, String purpose);
        /** Unload a world handed out by {@link #spawn(String, String)}; nothing is saved. */
        void release(World world);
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

    public static World spawn(String mapName, String purpose) {
        Spawner s = spawner;
        return s == null ? null : s.spawn(mapName, purpose);
    }

    /**
     * Family-aware lookups. These fall back to the flat name, so a caller may always pass its family and still reach a
     * world that an older install left at the top level.
     */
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

    public static World spawn(String mapName, GameFamily family, String purpose) {
        Spawner s = spawner;
        if (s == null) return null;
        return s instanceof FamilySpawner
                ? ((FamilySpawner) s).spawn(mapName, family, purpose) : s.spawn(mapName, purpose);
    }

    public static void release(World world) {
        Spawner s = spawner;
        if (s != null && world != null) s.release(world);
    }

    /** A spawner that can resolve a map within its family, not just by name. */
    public interface FamilySpawner extends Spawner {
        boolean has(String mapName, GameFamily family);
        boolean ready(String mapName, GameFamily family);
        World spawn(String mapName, GameFamily family, String purpose);
    }
}
