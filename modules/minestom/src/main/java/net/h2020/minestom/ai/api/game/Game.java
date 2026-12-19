package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.List;

public interface Game {
    String id();
    GameMode type();
    GameState state();
    World world();
    String mapName();
    List<Player> players();
    List<Player> alivePlayers();
    List<? extends GameTeam> teams();
    GameTeam teamOf(Player p);
    boolean isSpectator(Player p);
    boolean addPlayer(Player p);
    void removePlayer(Player p);
    int secondsUntilStart();
    Location spectatorSpawn();
    void shutdown();
    default String privateCode() { return null; }
    default void makePrivate(String code, int maxPlayers) { }
    default int playerCap() { return type().maxPlayers(); }
}
