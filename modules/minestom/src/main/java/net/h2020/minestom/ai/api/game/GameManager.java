package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.entity.Player;

import java.util.Collection;

public interface GameManager {
    Game gameOf(Player player);
    Collection<Game> games();
    void sendToLobby(Player player, GameFamily family);
    void finished(Game game);
}
