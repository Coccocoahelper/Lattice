package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.ArrayList;
import java.util.List;

/**
 * The Bed Wars sidebar.
 *
 * <p>{@link #lines(BedwarsGame)} is the whole content as plain strings, which is what makes it testable without a
 * client; the sidebar itself is just those lines rendered by Minestom.
 */
public final class BedwarsScoreboard {

    private final BedwarsGame game;
    private final Sidebar sidebar;
    private final List<String> ids = new ArrayList<String>();

    public BedwarsScoreboard(BedwarsGame game) {
        this.game = game;
        this.sidebar = new Sidebar(Component.text("BED WARS", NamedTextColor.YELLOW, TextDecoration.BOLD));
        render();
    }

    /** The sidebar's lines for a game, in order, top to bottom. */
    public static List<String> lines(BedwarsGame game) {
        List<String> out = new ArrayList<String>();
        out.add("Map: " + game.arena().map().name());
        out.add("State: " + game.state());
        out.add("Next: " + game.nextEventName() + " in " + clock(game.nextEventSeconds()));
        out.add("");
        out.add("Teams:");
        for (String team : game.teams().keySet()) {
            int players = game.teams().get(team).size();
            out.add(" " + team + (game.hasBed(team) ? " [bed]" : " [no bed]")
                    + (players > 0 ? " (" + players + ")" : ""));
        }
        out.add("");
        out.add("Beds left: " + game.bedsAlive() + "/" + game.bedsTotal());
        return out;
    }

    /** Rebuild the sidebar from the game's current state. */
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

    private void render() { update(); }

    private static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    public void show(Player player) { sidebar.addViewer(player); }

    public void hide(Player player) { sidebar.removeViewer(player); }

    public Sidebar sidebar() { return sidebar; }
}
