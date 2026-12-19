package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.ArrayList;
import java.util.List;

/**
 * The Duels sidebar: map, mode, state, and for a Boxing duel the hit count of both slots.
 */
public final class DuelsScoreboard {

    private final DuelsGame game;
    private final Sidebar sidebar;
    private final List<String> ids = new ArrayList<String>();

    public DuelsScoreboard(DuelsGame game) {
        this.game = game;
        this.sidebar = new Sidebar(Component.text("DUELS", NamedTextColor.YELLOW, TextDecoration.BOLD));
        update();
    }

    /** The sidebar's lines for a game, in order, top to bottom. */
    public static List<String> lines(DuelsGame game) {
        List<String> out = new ArrayList<String>();
        out.add("Map: " + game.arena().map().name());
        out.add("Mode: " + game.mode().display());
        out.add("State: " + game.state());
        if (game.mode().win() == DuelsModes.Win.HITS) {
            java.util.UUID a = game.slot(0), b = game.slot(1);
            out.add("Hits: " + (a == null ? 0 : game.hits(a)) + " - " + (b == null ? 0 : game.hits(b)));
        }
        if (game.borderRadius() < 12.0) out.add("Border: " + Math.round(game.borderRadius() * 10) / 10.0);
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
