package net.h2020.minestom;

import net.minestom.server.entity.Player;

/**
 * Bots fill a waiting game to its last seat, so a real player who comes later sits down where a bot was. The games ask
 * here; the bots module supplies the {@link Keeper}. Without it a full game is full.
 */
public final class BotSeats {

    public interface Keeper {
        /** Bots sitting in this waiting game. */
        int bots(LatticeGame game);
        /** One of them leaves the game and the server. False when there is none. */
        boolean giveUp(LatticeGame game);
        /** Bots are still on their way into this game, so it should not start yet. */
        boolean coming(LatticeGame game);
    }

    private static volatile Keeper keeper;

    private BotSeats() { }

    public static void keeper(Keeper k) { keeper = k; }

    /** A free seat for this player, or for a real one also a bot's seat. */
    public static boolean room(LatticeGame game, Player player) {
        if (game.gamePlayerCount() < game.maxPlayers()) return true;
        Keeper k = keeper;
        return k != null && player != null && !Lobby.isBot(player) && k.bots(game) > 0;
    }

    /** Make sure of a free seat: in a full game a bot leaves for a real player. False when it stays full. */
    public static boolean make(LatticeGame game, Player player) {
        if (game.gamePlayerCount() < game.maxPlayers()) return true;
        Keeper k = keeper;
        return k != null && player != null && !Lobby.isBot(player) && k.giveUp(game)
                && game.gamePlayerCount() < game.maxPlayers();
    }

    /** Which waiting game to join first: the one with the most real players, then the fullest. */
    public static int rank(LatticeGame game) {
        Keeper k = keeper;
        int all = game.gamePlayerCount(), bots = k == null ? 0 : k.bots(game);
        return (all - bots) * 1000 + all;
    }

    public static boolean coming(LatticeGame game) {
        Keeper k = keeper;
        return k != null && k.coming(game);
    }
}
