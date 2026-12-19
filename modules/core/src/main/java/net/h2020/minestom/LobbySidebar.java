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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Main lobby sidebar, ported from the Bukkit {@code LobbySidebars} main layout, one board per viewer. */
public final class LobbySidebar {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<UUID, Sidebar> SIDEBARS = new ConcurrentHashMap<UUID, Sidebar>();
    private static final Map<UUID, List<String>> IDS = new ConcurrentHashMap<UUID, List<String>>();
    private static String date = new SimpleDateFormat("MM/dd/yy").format(new Date());
    private static int online;

    private LobbySidebar() { }

    /** The board's lines for the default profile and this many players. */
    public static List<String> lines(int players) {
        return lines(new Profiles.Profile(new UUID(0, 0), ""), players);
    }

    public static List<String> lines(Profiles.Profile pr, int players) {
        List<String> l = new ArrayList<String>();
        l.add("\u00a77" + date + " \u00a78m1A");
        l.add("");
        l.add("Rank: " + pr.rankDisplay());
        l.add("Achievement Points: \u00a7e" + Profiles.commas(pr.achievementPoints));
        l.add("Guild: " + (pr.guild == null ? "\u00a77None" : "\u00a7b" + pr.guild));
        l.add("");
        l.add("Hypixel Level: \u00a7a" + pr.networkLevel);
        l.add("Lobby: \u00a7a#" + pr.lobbyNumber);
        l.add("Players: \u00a7a" + players);
        l.add("");
        l.add("\u00a7ewww.hypixel.net");
        return l;
    }

    public static void update(int players) { online = players; }

    public static synchronized void show(Player p) {
        Sidebar sb = SIDEBARS.computeIfAbsent(p.getUuid(), k -> new Sidebar(
                Component.text("HYPIXEL", NamedTextColor.YELLOW, TextDecoration.BOLD)));
        List<String> ids = IDS.computeIfAbsent(p.getUuid(), k -> new ArrayList<String>());
        for (String id : ids) sb.removeLine(id);
        ids.clear();
        List<String> ls = lines(Profiles.get(p), online);
        int score = ls.size();
        for (int i = 0; i < ls.size(); i++) {
            String id = "lobby" + i;
            sb.createLine(new Sidebar.ScoreboardLine(id, LEGACY.deserialize(ls.get(i)), score - i));
            ids.add(id);
        }
        sb.addViewer(p);
    }

    public static synchronized void hide(Player p) {
        Sidebar sb = SIDEBARS.remove(p.getUuid());
        IDS.remove(p.getUuid());
        if (sb != null) sb.removeViewer(p);
    }

    public static Sidebar sidebar() {
        for (Sidebar sb : SIDEBARS.values()) return sb;
        return null;
    }

    public static void refreshDate() { date = new SimpleDateFormat("MM/dd/yy").format(new Date()); }

    /** Use an explicit MM/dd/yy scoreboard date (the /h2020 date command). */
    public static void setDateText(String text) {
        date = text == null || text.isBlank() ? new SimpleDateFormat("MM/dd/yy").format(new Date()) : text;
    }
}
