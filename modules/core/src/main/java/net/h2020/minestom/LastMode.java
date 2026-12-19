package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The mode a player last finished, for /playagain (the Bukkit LastGame record). */
public final class LastMode {

    private static final Map<UUID, GameModes.Mode> LAST = new ConcurrentHashMap<UUID, GameModes.Mode>();

    private LastMode() { }

    public static void record(Player p, GameModes.Mode mode) {
        if (p != null && mode != null) LAST.put(p.getUuid(), mode);
    }

    public static GameModes.Mode of(Player p) {
        return p == null ? null : LAST.get(p.getUuid());
    }
}
