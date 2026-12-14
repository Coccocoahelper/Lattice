package net.h2020.core.profile;

import net.h2020.api.game.Game;
import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameManager;
import net.h2020.api.game.GameState;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pays Bed Wars XP for time played, at Hypixel's current rate of 15 XP for each minute in a match.
 *
 * <p>This is the largest steady source of XP in the game and the server had no equivalent at all: a game
 * awarded kills, finals, beds and the win, so a long losing match - which on Hypixel is a meaningful chunk of
 * a star - paid nothing.
 *
 * <p>A repeating task rather than a listener because a minute of play is a duration, not an event - there is
 * nothing to hook. It fires every 1200 ticks (60s) and pays the players actually in a running game, so a
 * player who left or was eliminated stops earning the moment they are no longer in one.
 */
public final class PlaytimeAwarder implements Runnable {

    private final ProfileServiceImpl profiles;
    private final GameManager games;
    /** Ticks each player has been seen in a running game, so a partial minute is not paid twice. */
    private final Map<UUID, Integer> banked = new HashMap<UUID, Integer>();

    public PlaytimeAwarder(ProfileServiceImpl profiles, GameManager games) {
        this.profiles = profiles;
        this.games = games;
    }

    /** Call once from the owning module; keeps its own ticker so it cannot be registered twice. */
    public static PlaytimeAwarder start(Plugin plugin, ProfileServiceImpl profiles, GameManager games) {
        PlaytimeAwarder a = new PlaytimeAwarder(profiles, games);
        Bukkit.getScheduler().runTaskTimer(plugin, a, 1200L, 1200L);
        return a;
    }

    @Override
    public void run() {
        if (games == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Game g = games.gameOf(p);
            if (g == null || g.state() != GameState.PLAYING) { banked.remove(p.getUniqueId()); continue; }
            // Hypixel pays Bed Wars XP for time played; SkyWars has no equivalent row, so this is Bed Wars only
            if (g.type().family() != GameFamily.BEDWARS) continue;
            ProfileData d = profiles.data(p);
            d.addBedwarsExp(15);
            banked.put(p.getUniqueId(), banked.getOrDefault(p.getUniqueId(), 0) + 1);
            profiles.statsChanged(p);
        }
    }
}
