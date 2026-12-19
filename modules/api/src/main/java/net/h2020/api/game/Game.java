package net.h2020.api.game;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.List;

/** One running match in its own world instance. */
public interface Game {
    String id();
    GameMode type();
    GameState state();
    Instance world();
    String mapName();
    List<Player> players();
    List<Player> alivePlayers();
    List<? extends GameTeam> teams();
    GameTeam teamOf(Player p);
    boolean isSpectator(Player p);
    boolean addPlayer(Player p);
    void removePlayer(Player p);
    int secondsUntilStart();
    Pos spectatorSpawn();
    void shutdown();

    default String privateCode() { return null; }
    default void makePrivate(String code, int maxPlayers) { }
    default int playerCap() { return type().maxPlayers(); }
}
