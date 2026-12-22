package net.h2020.minestom;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Lobby sidebars, ported from main's {@code LobbySidebars} (main / Bed Wars / SkyWars / Duels boards). */
public final class LobbySidebar {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<UUID, Sidebar> SIDEBARS = new ConcurrentHashMap<UUID, Sidebar>();
    private static final Map<UUID, List<String>> IDS = new ConcurrentHashMap<UUID, List<String>>();
    private static final Map<UUID, String> BOARD = new ConcurrentHashMap<UUID, String>();
    private static String date = new SimpleDateFormat("MM/dd/yy").format(new Date());
    private static int online;

    private LobbySidebar() { }

    /** Pick up core.date (and the sidebar layout through LatticeConfig) after boot or a config reload. */
    public static void applyConfig() {
        date = LatticeConfig.get().dateText();
    }

    /** The board's lines for the default profile and this many players (main board). */
    public static List<String> lines(int players) {
        return lines(new Profiles.Profile(new UUID(0, 0), ""), players);
    }

    public static List<String> lines(Profiles.Profile pr, int players) {
        LatticeConfig.Config cfg = LatticeConfig.get();
        int shownPlayers = MinecraftServerPlayers.fakeNetwork(players);
        LatticeConfig.Board board = cfg.board("main");
        if (board != null && board.custom) {
            if (!board.enabled) return new ArrayList<String>();
            Map<String, String> vars = mainVars(pr, shownPlayers);
            return board.render(vars, null, null);
        }
        List<String> l = new ArrayList<String>();
        l.add("\u00a77" + date + " \u00a78m1A");
        l.add("");
        l.add("Rank: " + pr.rankDisplay());
        l.add("Achievement Points: \u00a7e" + Profiles.commas(pr.achievementPoints));
        l.add("Guild: " + (pr.guild == null ? "\u00a77None" : "\u00a7b" + pr.guild));
        l.add("");
        l.add("Hypixel Level: \u00a7a" + pr.networkLevel);
        l.add("Lobby: \u00a7a#" + pr.lobbyNumber);
        l.add("Players: \u00a7a" + shownPlayers);
        l.add("");
        l.add("\u00a7ewww.hypixel.net");
        return l;
    }

    /** Lines for a family lobby board ("MAIN", "BEDWARS", "SKYWARS", "DUELS"). */
    public static List<String> lines(Profiles.Profile pr, String family, int players) {
        String key = Lobby.familyKey(family);
        if (Lobby.MAIN.equals(key)) return lines(pr, players);
        String boardName = boardName(key);
        LatticeConfig.Config cfg = LatticeConfig.get();
        LatticeConfig.Board board = boardName == null ? null : cfg.board(boardName);
        if (board != null && board.enabled && board.lines.size() > 0) {
            return board.render(varsFor(pr, key), flagsFor(key), null);
        }
        return fallback(pr, key);
    }

    private static String boardName(String key) {
        return switch (key) {
            case Lobby.BEDWARS -> "bedwars-lobby";
            case Lobby.SKYWARS -> "skywars-lobby";
            case Lobby.DUELS -> "duels-lobby";
            default -> null;
        };
    }

    private static String titleText(Profiles.Profile pr, String family, int players) {
        String key = Lobby.familyKey(family);
        LatticeConfig.Config cfg = LatticeConfig.get();
        if (Lobby.MAIN.equals(key)) {
            LatticeConfig.Board board = cfg.board("main");
            if (board != null && board.custom && board.enabled)
                return board.renderTitle(mainVars(pr, MinecraftServerPlayers.fakeNetwork(players)));
            return "\u00a7e\u00a7lHYPIXEL";
        }
        String boardName = boardName(key);
        LatticeConfig.Board board = boardName == null ? null : cfg.board(boardName);
        if (board != null && board.enabled && board.custom)
            return board.renderTitle(varsFor(pr, key));
        return switch (key) {
            case Lobby.BEDWARS -> "\u00a7e\u00a7lBED WARS";
            case Lobby.SKYWARS -> "\u00a7e\u00a7lSKYWARS";
            case Lobby.DUELS -> "\u00a7e\u00a7lDUELS";
            default -> "\u00a7e\u00a7lHYPIXEL";
        };
    }

    private static Map<String, String> mainVars(Profiles.Profile pr, int players) {
        Map<String, String> vars = new LinkedHashMap<String, String>();
        vars.put("date", "\u00a77" + date + " \u00a78m1A");
        vars.put("rank", pr.rankDisplay());
        vars.put("ap", Profiles.commas(pr.achievementPoints));
        vars.put("guild", pr.guild == null ? "\u00a77None" : "\u00a7b" + pr.guild);
        vars.put("level", String.valueOf(pr.networkLevel));
        vars.put("lobby", "#" + pr.lobbyNumber);
        vars.put("players", String.valueOf(players));
        return vars;
    }

    /** Real profile values for a lobby board, as main's {@code LobbySidebars.varsFor}. */
    public static Map<String, String> varsFor(Profiles.Profile pr, String family) {
        String key = Lobby.familyKey(family);
        Map<String, String> v = new HashMap<String, String>();
        if (Lobby.MAIN.equals(key)) {
            v.put("date", HypixelFormat.dateLine("lobby" + pr.lobbyNumber));
            v.put("rank", pr.rankDisplay());
            v.put("ap", Profiles.commas(pr.achievementPoints));
            v.put("guild", pr.guild == null ? "\u00a77None" : "\u00a7b" + pr.guild);
            v.put("level", String.valueOf(pr.networkLevel));
            v.put("lobby", "#" + pr.lobbyNumber);
            v.put("players", HypixelFormat.commas(PlayerCounts.network()));
            return v;
        }
        if (Lobby.BEDWARS.equals(key)) {
            int need = HypixelFormat.bedwarsExpForStar(pr.bwStar);
            v.put("date", HypixelFormat.dateLine("bedwarslobby" + pr.lobbyNumber));
            v.put("bw_star", HypixelFormat.bedwarsStarColor(pr.bwStar) + pr.bwStar + "\u2735");
            v.put("bw_progress", "\u00a7b" + HypixelFormat.shortNumber(pr.bwExp) + "\u00a77/"
                    + "\u00a7a" + HypixelFormat.shortNumber(need));
            v.put("bw_bar", HypixelFormat.progressBar(pr.bwExp / (double) Math.max(1, need)));
            v.put("bw_loot", "\u00a7e" + pr.bwLootChests);
            v.put("bw_coins", "\u00a76" + Profiles.commas(pr.bwCoins));
            v.put("bw_kills", "\u00a7a" + Profiles.commas(pr.bwKills));
            v.put("bw_wins", "\u00a7a" + Profiles.commas(pr.bwWins));
            return v;
        }
        if (Lobby.DUELS.equals(key)) {
            v.put("date", HypixelFormat.dateLine("duels"));
            return v;
        }
        v.put("date", HypixelFormat.dateLine("skywarslobby" + pr.lobbyNumber));
        v.put("sw_level", HypixelFormat.skywarsLevel(pr.swLevel));
        v.put("sw_progress", "\u00a7b" + pr.swExpProgressPct + "%");
        v.put("sw_bar", HypixelFormat.progressBar(pr.swExpProgressPct / 100.0));
        v.put("sw_kills", "\u00a7a" + Profiles.commas(pr.swKills));
        v.put("sw_wins", "\u00a7a" + Profiles.commas(pr.swWins));
        v.put("sw_coins", "\u00a76" + Profiles.commas(pr.swCoins));
        v.put("sw_souls", "\u00a7b" + Profiles.commas(pr.swSouls));
        v.put("sw_tokens", "\u00a72" + Profiles.commas(pr.swTokens));
        return v;
    }

    public static String boardNameFor(String family) {
        String key = Lobby.familyKey(family);
        if (Lobby.MAIN.equals(key)) return "main";
        return boardName(key);
    }

    public static Set<String> flagsFor(String family) {
        String key = Lobby.familyKey(family);
        Set<String> flags = new HashSet<String>();
        flags.add("lobby");
        flags.add(key.equals(Lobby.MAIN) ? "main" : key.toLowerCase(Locale.ROOT));
        return flags;
    }

    private static List<String> fallback(Profiles.Profile pr, String key) {
        List<String> l = new ArrayList<String>();
        if (Lobby.BEDWARS.equals(key)) {
            int need = HypixelFormat.bedwarsExpForStar(pr.bwStar);
            l.add(HypixelFormat.dateLine("bedwarslobby" + pr.lobbyNumber));
            l.add("");
            l.add("Level: " + HypixelFormat.bedwarsStarColor(pr.bwStar) + pr.bwStar + "\u2735");
            l.add("");
            l.add("Progress: \u00a7b" + HypixelFormat.shortNumber(pr.bwExp) + "\u00a77/"
                    + "\u00a7a" + HypixelFormat.shortNumber(need));
            l.add(HypixelFormat.progressBar(pr.bwExp / (double) Math.max(1, need)));
            l.add("");
            l.add("Loot Chests: \u00a7e" + pr.bwLootChests);
            l.add("");
            l.add("Coins: \u00a76" + Profiles.commas(pr.bwCoins));
            l.add("");
            l.add("Total Kills: \u00a7a" + Profiles.commas(pr.bwKills));
            l.add("Total Wins: \u00a7a" + Profiles.commas(pr.bwWins));
            l.add("");
            l.add("\u00a7ewww.hypixel.net");
            return l;
        }
        if (Lobby.DUELS.equals(key)) {
            l.add(HypixelFormat.dateLine("duels"));
            l.add("");
            l.add("\u00a7fDuels:");
            l.add("\u00a7a  8 modes, 1v1");
            l.add("");
            l.add("\u00a7fClick an NPC");
            l.add("\u00a7a  or /duel <player>");
            l.add("");
            l.add("\u00a7ewww.hypixel.net");
            return l;
        }
        l.add(HypixelFormat.dateLine("skywarslobby" + pr.lobbyNumber));
        l.add("");
        l.add("Your Level: " + HypixelFormat.skywarsLevel(pr.swLevel));
        l.add("Progress: \u00a7b" + pr.swExpProgressPct + "%");
        l.add(HypixelFormat.progressBar(pr.swExpProgressPct / 100.0));
        l.add("");
        l.add("Total Kills: \u00a7a" + Profiles.commas(pr.swKills));
        l.add("Total Wins: \u00a7a" + Profiles.commas(pr.swWins));
        l.add("");
        l.add("Coins: \u00a76" + Profiles.commas(pr.swCoins));
        l.add("Souls: \u00a7b" + Profiles.commas(pr.swSouls));
        l.add("Tokens: \u00a72" + Profiles.commas(pr.swTokens));
        l.add("");
        l.add("\u00a7ewww.hypixel.net");
        return l;
    }

    /** Re-render a viewer's board with the family of the instance they are in. */
    public static void refresh(Player p) {
        show(p, Lobby.familyOf(p));
    }

    public static void update(int players) { online = players; }

    public static synchronized void show(Player p) {
        show(p, p == null ? Lobby.MAIN : Lobby.familyOf(p));
    }

    public static synchronized void show(Player p, String family) {
        String key = Lobby.familyKey(family);
        LatticeConfig.Config cfg = LatticeConfig.get();
        LatticeConfig.Board main = cfg.board("main");
        if (Lobby.MAIN.equals(key) && main != null && main.custom && !main.enabled) { hide(p); return; }
        if (!Lobby.isBot(p)) {
            try {
                p.sendPlayerListHeaderAndFooter(LatticeConfig.component(cfg.tabHeader),
                        LatticeConfig.component(cfg.tabFooter));
            } catch (Throwable ignored) { }
        }
        Profiles.Profile pr = Profiles.get(p);
        String title = titleText(pr, key, online);
        Sidebar sb = SIDEBARS.computeIfAbsent(p.getUuid(), k -> new Sidebar(
                LEGACY.deserialize(title)));
        try { sb.setTitle(LEGACY.deserialize(title)); } catch (Throwable ignored) { }
        List<String> ids = IDS.computeIfAbsent(p.getUuid(), k -> new ArrayList<String>());
        for (String id : ids) sb.removeLine(id);
        ids.clear();
        List<String> ls = Lobby.MAIN.equals(key) ? lines(pr, online) : lines(pr, key, online);
        int score = ls.size();
        for (int i = 0; i < ls.size(); i++) {
            String id = "lobby" + i;
            sb.createLine(new Sidebar.ScoreboardLine(id, LEGACY.deserialize(ls.get(i)), score - i));
            ids.add(id);
        }
        sb.addViewer(p);
        BOARD.put(p.getUuid(), key);
    }

    /** Render an arbitrary configured board (practice) for one viewer, reusing the per-viewer sidebar. */
    public static synchronized void showBoard(Player p, String boardName, Map<String, String> vars,
                                              Set<String> flags, String fallbackTitle) {
        LatticeConfig.Config cfg = LatticeConfig.get();
        LatticeConfig.Board board = cfg.board(boardName);
        String title = board != null && board.enabled
                ? board.renderTitle(vars == null ? new LinkedHashMap<String, String>() : vars)
                : fallbackTitle;
        if (!Lobby.isBot(p)) {
            try {
                p.sendPlayerListHeaderAndFooter(LatticeConfig.component(cfg.tabHeader),
                        LatticeConfig.component(cfg.tabFooter));
            } catch (Throwable ignored) { }
        }
        Sidebar sb = SIDEBARS.computeIfAbsent(p.getUuid(), k -> new Sidebar(LEGACY.deserialize(title)));
        try { sb.setTitle(LEGACY.deserialize(title)); } catch (Throwable ignored) { }
        List<String> ids = IDS.computeIfAbsent(p.getUuid(), k -> new ArrayList<String>());
        for (String id : ids) sb.removeLine(id);
        ids.clear();
        List<String> ls = board != null && board.enabled && board.lines.size() > 0
                ? board.render(vars == null ? new LinkedHashMap<String, String>() : vars, flags, null)
                : new ArrayList<String>();
        int score = ls.size();
        for (int i = 0; i < ls.size(); i++) {
            String id = "lobby" + i;
            sb.createLine(new Sidebar.ScoreboardLine(id, LEGACY.deserialize(ls.get(i)), score - i));
            ids.add(id);
        }
        sb.addViewer(p);
        BOARD.put(p.getUuid(), boardName);
    }

    /** The board key last rendered for a viewer, for tests. */
    public static String boardOf(UUID id) { return BOARD.get(id); }

    public static synchronized void hide(Player p) {
        Sidebar sb = SIDEBARS.remove(p.getUuid());
        IDS.remove(p.getUuid());
        BOARD.remove(p.getUuid());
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
