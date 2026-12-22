package net.h2020.minestom;

import net.h2020.api.game.ApiModes;
import net.h2020.api.game.Game;
import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameMode;
import net.h2020.api.game.GameState;
import net.h2020.api.game.GameTeam;
import net.h2020.api.game.TeamColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.List;

/** Exposes a running {@link SkywarsGame} through the shared {@link Game} API for game events. */
public final class SkywarsEventGame implements Game {

    private final SkywarsGame game;
    private final List<SwTeam> teams = new ArrayList<SwTeam>();

    public SkywarsEventGame(SkywarsGame game) { this.game = game; }

    public SkywarsGame game() { return game; }

    @Override public String id() { return game.gameId(); }

    @Override public GameMode type() {
        GameModes.Mode m = game.modeId() == null ? null : GameModes.byId(game.modeId());
        if (m == null) m = GameModes.byId(game.insane() ? "solo_insane" : "solo_normal");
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
        for (java.util.UUID id : game.playerIds()) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p != null) out.add(p);
        }
        return out;
    }

    @Override public List<Player> alivePlayers() {
        List<Player> out = new ArrayList<Player>();
        for (Player p : players()) if (game.isAlive(p.getUuid())) out.add(p);
        return out;
    }

    @Override public List<? extends GameTeam> teams() {
        teams.clear();
        for (int i = 0; i < game.islandCount(); i++) teams.add(new SwTeam(i));
        return new ArrayList<GameTeam>(teams);
    }

    @Override public GameTeam teamOf(Player p) {
        if (p == null) return null;
        int i = game.teamIndex(p.getUuid());
        return i < 0 ? null : new SwTeam(i);
    }

    @Override public boolean isSpectator(Player p) {
        if (p == null) return true;
        return game.contains(p.getUuid()) && !game.isAlive(p.getUuid())
                && game.state() != SkywarsGame.State.WAITING && game.state() != SkywarsGame.State.COUNTDOWN;
    }

    @Override public boolean addPlayer(Player p) {
        if (p == null) return false;
        int i = game.join(p.getUuid());
        if (i < 0) return false;
        Pos sp = game.spawnFor(p.getUuid());
        if (sp != null) {
            if (p.getInstance() == game.arena().instance()) p.teleport(sp);
            else p.setInstance(game.arena().instance(), sp);
        }
        return true;
    }

    @Override public void removePlayer(Player p) { if (p != null) game.leave(p.getUuid()); }
    @Override public int secondsUntilStart() {
        return game.state() == SkywarsGame.State.COUNTDOWN ? Math.max(1, (int) Math.ceil(game.countdown() / 20.0)) : -1;
    }
    @Override public Pos spectatorSpawn() { return game.spectatorSpawn(); }
    @Override public void shutdown() { game.stop(); }

    private final class SwTeam implements GameTeam {
        private final int index;
        SwTeam(int index) { this.index = index; }

        @Override public TeamColor color() {
            TeamColor[] all = TeamColor.values();
            return all[Math.floorMod(index, all.length)];
        }

        @Override public List<Player> members() {
            List<Player> out = new ArrayList<Player>();
            for (java.util.UUID id : game.teamMembers(index)) {
                Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (p != null) out.add(p);
            }
            return out;
        }

        @Override public boolean alive() {
            for (java.util.UUID id : game.teamMembers(index)) if (game.isAlive(id)) return true;
            return false;
        }
    }
}
