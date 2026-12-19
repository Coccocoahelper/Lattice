package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Main lobby sidebar, ported from the Bukkit {@code LobbySidebars} main layout. */
public final class LobbySidebar {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Sidebar SIDEBAR = new Sidebar(
            Component.text("HYPIXEL", NamedTextColor.YELLOW, TextDecoration.BOLD));
    private static final List<String> IDS = new ArrayList<String>();
    private static String date = new SimpleDateFormat("MM/dd/yy").format(new Date());
    private static int online;
    private static boolean rendered;

    private LobbySidebar() { }

    /** The board's lines for a lobby with this many players, in order. */
    public static List<String> lines(int players) {
        List<String> l = new ArrayList<String>();
        l.add("\u00a77" + date + " \u00a78m1A");
        l.add("");
        l.add("Rank: \u00a77Default");
        l.add("Achievement Points: \u00a7e0");
        l.add("Guild: \u00a77None");
        l.add("");
        l.add("Hypixel Level: \u00a7a1");
        l.add("Lobby: \u00a7a#1");
        l.add("Players: \u00a7a" + players);
        l.add("");
        l.add("\u00a7ewww.hypixel.net");
        return l;
    }

    public static void update(int players) { online = players; render(); }

    private static synchronized void render() {
        for (String id : IDS) SIDEBAR.removeLine(id);
        IDS.clear();
        List<String> ls = lines(online);
        int score = ls.size();
        for (int i = 0; i < ls.size(); i++) {
            String id = "lobby" + i;
            SIDEBAR.createLine(new Sidebar.ScoreboardLine(id, LEGACY.deserialize(ls.get(i)), score - i));
            IDS.add(id);
        }
        rendered = true;
    }

    public static void show(Player p) {
        if (!rendered) render();
        SIDEBAR.addViewer(p);
    }

    public static void hide(Player p) { SIDEBAR.removeViewer(p); }

    public static Sidebar sidebar() { return SIDEBAR; }

    public static void refreshDate() { date = new SimpleDateFormat("MM/dd/yy").format(new Date()); }
}
