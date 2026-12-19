package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.ArrayList;
import java.util.List;

/**
 * The SkyWars sidebar, the same shape as the Bed Wars one: {@link #lines(SkywarsGame)} is the whole content as
 * plain strings, testable without a client.
 */
public final class SkywarsScoreboard {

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
            sidebar.createLine(new Sidebar.ScoreboardLine(id, Component.text(ls.get(i)), score - i));
            ids.add(id);
        }
    }

    public void show(Player player) { sidebar.addViewer(player); }
    public void hide(Player player) { sidebar.removeViewer(player); }
}
