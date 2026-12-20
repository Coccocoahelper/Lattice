package net.h2020.minestom;

import net.h2020.api.game.Game;
import net.h2020.api.game.GameMode;
import net.h2020.api.game.GameState;
import net.h2020.api.game.GameTeam;
import net.h2020.api.game.GameType;
import net.h2020.api.game.TeamColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Exposes a running {@link BedwarsGame} through the shared {@link Game} API for game events and listeners. */
public final class BedwarsEventGame implements Game {

    private final BedwarsGame game;
    private final Map<String, GameTeam> teamViews = new LinkedHashMap<String, GameTeam>();

    BedwarsEventGame(BedwarsGame game) { this.game = game; }

    /** The running BedwarsGame behind this shared event-view (used by the bot AI event bridge). */
    public BedwarsGame game() { return game; }

    @Override public String id() { return game.id(); }

    @Override public GameMode type() {
        String modeId = game.modeId();
        GameType t = modeId == null ? null : GameType.byId(modeId);
        if (t != null) return t;
        return game.bigMode() ? GameType.BEDWARS_4V4V4V4 : GameType.BEDWARS_SOLO;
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
    @Override public List<Player> players() { return new ArrayList<Player>(game.arena().instance().getPlayers()); }

    @Override public List<Player> alivePlayers() {
        List<Player> out = new ArrayList<Player>();
        boolean waiting = game.state() == BedwarsGame.State.WAITING || game.state() == BedwarsGame.State.COUNTDOWN;
        for (Player p : game.arena().instance().getPlayers()) {
            if (waiting || (game.teamOf(p.getUuid()) != null && !game.isOut(p.getUuid()))) out.add(p);
        }
        return out;
    }

    @Override public List<? extends GameTeam> teams() { return new ArrayList<GameTeam>(teamViews().values()); }

    @Override public GameTeam teamOf(Player p) {
        if (p == null) return null;
        String t = game.teamOf(p.getUuid());
        return t == null ? null : teamViews().get(t);
    }

    private Map<String, GameTeam> teamViews() {
        for (String team : game.teams().keySet()) teamViews.computeIfAbsent(team, BwTeam::new);
        return teamViews;
    }

    @Override public boolean isSpectator(Player p) {
        if (p == null) return true;
        return game.isOut(p.getUuid())
                || (game.state() == BedwarsGame.State.PLAYING && game.teamOf(p.getUuid()) == null);
    }

    @Override public boolean addPlayer(Player p) { return p != null && game.join(p) != null; }
    @Override public void removePlayer(Player p) { if (p != null) game.leave(p.getUuid()); }
    @Override public int secondsUntilStart() { return game.state() == BedwarsGame.State.COUNTDOWN ? game.countdown() / 20 : -1; }
    @Override public Pos spectatorSpawn() { return game.spectatorSpawn(); }
    @Override public void shutdown() { game.stop(); }

    private final class BwTeam implements GameTeam {
        private final String name;
        BwTeam(String name) { this.name = name; }

        @Override public TeamColor color() {
            try { return TeamColor.valueOf(name.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException e) { return TeamColor.WHITE; }
        }

        @Override public List<Player> members() {
            List<Player> out = new ArrayList<Player>();
            for (java.util.UUID id : game.teamIds(name)) {
                Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (p != null) out.add(p);
            }
            return out;
        }

        @Override public boolean alive() {
            if (game.eliminated(name)) return false;
            if (game.hasBed(name)) return true;
            for (java.util.UUID id : game.teamIds(name)) if (!game.isOut(id)) return true;
            return false;
        }
    }
}
