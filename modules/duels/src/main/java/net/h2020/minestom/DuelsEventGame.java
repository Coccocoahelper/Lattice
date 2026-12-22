package net.h2020.minestom;

import net.h2020.api.game.ApiModes;
import net.h2020.api.game.Game;
import net.h2020.api.game.GameMode;
import net.h2020.api.game.GameState;
import net.h2020.api.game.GameTeam;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Exposes a running {@link DuelsGame} through the shared {@link Game} API for game events and bot bridges. */
public final class DuelsEventGame implements Game {

    private final DuelsGame game;

    public DuelsEventGame(DuelsGame game) { this.game = game; }
    public DuelsGame game() { return game; }

    @Override public String id() { return game.gameId(); }

    @Override public GameMode type() {
        GameModes.Mode m = GameModes.byId(game.mode().id());
        return ApiModes.of(m);
    }

    @Override public GameState state() {
        return switch (game.state()) {
            case COUNTDOWN -> GameState.STARTING;
            case PLAYING -> GameState.PLAYING;
            case ENDING -> GameState.ENDING;
            default -> GameState.WAITING;
        };
    }

    @Override public Instance world() { return game.arena().instance(); }
    @Override public String mapName() { return game.arena().map().name(); }

    @Override public List<Player> players() {
        List<Player> out = new ArrayList<Player>();
        for (int i = 0; i < 2; i++) {
            java.util.UUID id = game.slot(i);
            if (id == null) continue;
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p != null) out.add(p);
        }
        return out;
    }

    @Override public List<Player> alivePlayers() { return players(); }
    @Override public List<? extends GameTeam> teams() { return Collections.emptyList(); }
    @Override public GameTeam teamOf(Player p) { return null; }
    @Override public boolean isSpectator(Player p) { return false; }
    @Override public boolean addPlayer(Player p) {
        if (p == null) return false;
        int slot = game.join(p.getUuid());
        if (slot < 0) return false;
        Pos sp = game.spawnFor(p.getUuid());
        if (sp != null) {
            if (p.getInstance() == game.arena().instance()) p.teleport(sp);
            else p.setInstance(game.arena().instance(), sp);
        }
        return true;
    }
    @Override public void removePlayer(Player p) { if (p != null) game.leave(p.getUuid()); }
    @Override public int secondsUntilStart() {
        return game.state() == DuelsGame.State.COUNTDOWN ? Math.max(1, (int) Math.ceil(game.countdown() / 20.0)) : -1;
    }
    @Override public Pos spectatorSpawn() { return game.spawnA(); }
    @Override public void shutdown() { game.stop(); }
}
