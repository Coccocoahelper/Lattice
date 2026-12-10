package net.h2020.core.game;

import net.h2020.api.game.GameFamily;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Callbacks from GameManager into the lobby layer (implemented by LobbyManager). */
public interface LobbyHooks {
    /** Lobby world for a family (null = main lobby), never null. */
    World lobbyWorld(GameFamily family);

    /**
     * Lobby world for a family, honouring the hub this player picked in /settings.
     *
     * <p>A lobby is not an arena: it is the hub a queue waits in, and different players want
     * different ones (newest, classic, a seasonal build). Defaults to {@link #lobbyWorld} so an
     * implementation that does not track a choice still answers correctly.
     */
    default World lobbyWorld(Player p, GameFamily family) { return lobbyWorld(family); }
    /** Where players appear in a lobby world. */
    Location spawn(World lobby);
    /** Player has been reset and teleported into a lobby: give items, sidebar, nametag, join message. */
    void entered(Player p, GameFamily family);
    /** Player is about to leave the lobby for a game (restore visibility etc). */
    void leaving(Player p);
}
