package net.h2020.minestom;

import net.h2020.api.game.ApiModes;
import net.h2020.api.game.Game;
import net.h2020.api.game.GameMode;
import net.h2020.api.game.GameState;
import net.h2020.api.game.GameTeam;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Exposes a running practice session through the shared {@link Game} API (state events drive bot cleanup). */
public final class PracticeEventGame implements Game {

    private final PracticeGame game;

    public PracticeEventGame(PracticeGame game) { this.game = game; }

    @Override public String id() { return game.gameId(); }
    @Override public GameMode type() { return ApiModes.of(game.mode()); }
    @Override public GameState state() {
        return switch (game.state()) {
            case PLAYING -> GameState.PLAYING;
            case ENDING -> GameState.ENDING;
            default -> GameState.WAITING;
        };
    }
    @Override public Instance world() { return game.instance(); }
    @Override public String mapName() { return game.mode().displayName(); }
    @Override public List<Player> players() { return new ArrayList<Player>(game.instance().getPlayers()); }
    @Override public List<Player> alivePlayers() { return players(); }
    @Override public List<? extends GameTeam> teams() { return Collections.emptyList(); }
    @Override public GameTeam teamOf(Player p) { return null; }
    @Override public boolean isSpectator(Player p) { return false; }
    @Override public boolean addPlayer(Player p) { if (p == null) return false; game.join(p); return true; }
    @Override public void removePlayer(Player p) { if (p != null) game.leave(p.getUuid()); }
    @Override public int secondsUntilStart() { return -1; }
    @Override public Pos spectatorSpawn() { return game.spawn(); }
    @Override public void shutdown() { game.stop(); }
}
