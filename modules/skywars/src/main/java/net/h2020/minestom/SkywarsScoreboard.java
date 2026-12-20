package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The SkyWars sidebar, the same shape as the Bed Wars one: {@link #lines(SkywarsGame)} is the whole content as
 * plain strings, testable without a client.
 */
public final class SkywarsScoreboard {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final SkywarsGame game;
    private final Sidebar sidebar;
    private final List<String> ids = new ArrayList<String>();

    public SkywarsScoreboard(SkywarsGame game) {
        this.game = game;
        this.sidebar = new Sidebar(Component.text("SKYWARS", NamedTextColor.YELLOW, TextDecoration.BOLD));
        update();
    }

    /** The sidebar's lines for a game, in order, top to bottom. */
    public static List<String> lines(SkywarsGame game) {
        boolean waiting = game.state() == SkywarsGame.State.WAITING || game.state() == SkywarsGame.State.COUNTDOWN;
        LatticeConfig.Board board = LatticeConfig.get().board(waiting ? "skywars-waiting" : "skywars-playing");
        if (board != null && board.custom) {
            if (!board.enabled) return new ArrayList<String>();
            Map<String, String> vars = new LinkedHashMap<String, String>();
            vars.put("date", LatticeConfig.get().dateText());
            vars.put("id", game.gameId());
            vars.put("map", game.arena().map().name());
            vars.put("players", String.valueOf(game.playerCount()));
            vars.put("max", String.valueOf(game.spawnCount()));
            vars.put("alive", String.valueOf(game.alive().size()));
            vars.put("teams", String.valueOf(Math.max(1, game.spawnCount() / 2)));
            vars.put("kills", "0");
            vars.put("event", "");
            vars.put("mode", game.insane() ? "Insane" : "Normal");
            vars.put("countdown", String.valueOf(Math.max(0, (int) Math.ceil(game.countdown() / 20.0))));
            Set<String> flags = new LinkedHashSet<String>();
            if (game.state() == SkywarsGame.State.COUNTDOWN) flags.add("starting");
            else if (game.state() == SkywarsGame.State.WAITING) flags.add("idle");
            flags.add("teams");
            return board.render(vars, flags, null);
        }
        List<String> out = new ArrayList<String>();
        out.add("Map: " + game.arena().map().name());
        out.add("State: " + game.state());
        out.add("");
        out.add("Alive: " + game.alive().size() + "/" + game.spawnCount());
        out.add("Refills: " + game.refills());
        return out;
    }

    public void update() {
        for (String id : ids) sidebar.removeLine(id);
        ids.clear();
        List<String> ls = lines(game);
        int score = ls.size();
        for (int i = 0; i < ls.size(); i++) {
            String id = "l" + i;
            sidebar.createLine(new Sidebar.ScoreboardLine(id, LEGACY.deserialize(ls.get(i)), score - i));
            ids.add(id);
        }
    }

    public void show(Player player) { sidebar.addViewer(player); }
    public void hide(Player player) { sidebar.removeViewer(player); }
}
