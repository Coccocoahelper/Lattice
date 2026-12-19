package net.h2020.api.game;

import net.h2020.api.map.MapTemplate;
import net.minestom.server.entity.Player;

import java.util.Collection;

/** Owned by the game manager: matchmaking + lifecycle. */
public interface GameManager {
    void registerProvider(GameProvider provider);
    Game queue(Player player, GameMode type);
    Game queue(Player player, GameMode type, MapTemplate map);
    Game create(GameMode type, MapTemplate map);
    Game gameOf(Player player);
    Game createPrivate(GameMode type, MapTemplate map, String code, int maxPlayers);
    Game byCode(String code);
    Collection<Game> games();
    void sendToLobby(Player player, GameFamily family);
    void finished(Game game);
}
