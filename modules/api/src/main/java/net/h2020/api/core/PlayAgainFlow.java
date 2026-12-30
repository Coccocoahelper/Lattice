package net.h2020.api.core;

import net.h2020.api.game.ApiModes;
import net.h2020.minestom.GameModes;
import net.h2020.minestom.GameStart;
import net.h2020.minestom.Games;
import net.h2020.minestom.LastMode;
import net.h2020.minestom.LatticeGame;
import net.h2020.minestom.Lobby;
import net.h2020.minestom.LobbyCommands;
import net.h2020.minestom.MapCatalog;
import net.minestom.server.entity.Player;

/**
 * Shared end-of-game record + Play Again flow across Bed Wars, SkyWars, Duels and Practice.
 *
 * <p>Records both the core {@link LastMode} (needed by GameStart) and the api {@link LastGame} entry used by the
 * cooldown-checked requeue. {@code /playagain} and the end-screen paper route here.
 */
public final class PlayAgainFlow {

    private PlayAgainFlow() { }

    /** Record that a player finished a game of this mode on this map. */
    public static void record(Player p, GameModes.Mode mode, String map) {
        if (p == null || mode == null) return;
        LastMode.record(p, mode);
        LastGame.record(p, ApiModes.of(mode), map);
    }

    /**
     * Requeue a player for the mode they last finished, enforcing LastGame's cooldown and avoiding double-queueing.
     * Returns the message to display.
     */
    public static String requeue(Player p, MapCatalog catalog, Games games) {
        if (p == null) return "";
        LastGame.Entry e = LastGame.of(p);
        GameModes.Mode mode = null;
        if (e != null && e.mode != null) mode = GameModes.byId(e.mode.id());
        if (mode == null) mode = LastMode.of(p);
        if (mode == null) return "\u00a7cYou have not finished a game yet.";
        int cd = LastGame.cooldown(p);
        if (cd > 0) {
            return "\u00a7cYou must wait \u00a7e" + cd + "\u00a7c seconds before using /playagain again!";
        }
        LatticeGame cur = Lobby.gameOf(p);
        if (cur != null && !"PRACTICE".equalsIgnoreCase(cur.family()) && !"ENDING".equalsIgnoreCase(cur.gameState())) {
            if (!cur.isGhost(p)) return "\u00a7cYou are already in a game!";
            // out of a game that still runs: the same mode again
            GameModes.Mode same = GameModes.byId(cur.gameModeId());
            if (same != null) mode = same;
        }
        LastGame.stamp(p);
        String reply = GameStart.byMode(games, catalog, p, mode);
        return reply == null ? "" : reply;
    }

    /** Give the end-screen paper and the clickable prompt for a finished game. */
    public static void giveAndPrompt(Player p, boolean win, boolean bedWars) {
        if (p == null) return;
        PlayAgain.giveItem(p);
        PlayAgain.sendPrompt(p, win, bedWars);
    }

    /** Install the core /playagain hook once the api module has a catalog and games registry. */
    public static void install(MapCatalog catalog, Games games) {
        ApiModes.install();
        LobbyCommands.setPlayAgainHandler(p -> requeue(p, catalog, games));
    }
}
