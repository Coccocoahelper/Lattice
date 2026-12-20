package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Sidebar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Bed Wars sidebar.
 *
 * <p>{@link #lines(BedwarsGame)} is the whole content as plain strings, which is what makes it testable without a
 * client; the sidebar itself is just those lines rendered by Minestom. Each viewer gets their own board because
 * the team YOU marker and the per-player Kills/Final Kills/Beds lines differ per player, like Bukkit.
 */
public final class BedwarsScoreboard {

    private final BedwarsGame game;
    private final Sidebar sidebar;
    private final List<String> ids = new ArrayList<String>();
    private final Map<UUID, Sidebar> viewers = new LinkedHashMap<UUID, Sidebar>();
    private final Map<UUID, List<String>> viewerIds = new LinkedHashMap<UUID, List<String>>();

    public BedwarsScoreboard(BedwarsGame game) {
        this.game = game;
        this.sidebar = new Sidebar(Component.text("BED WARS", NamedTextColor.YELLOW, TextDecoration.BOLD));
        render();
    }

    /** The sidebar's lines for a game (no viewer: no YOU marker, zero stats), in order, top to bottom. */
    public static List<String> lines(BedwarsGame game) {
        return lines(game, null);
    }

    /** The Bukkit sidebar for one viewer, including the YOU marker, event timer and per-player stats. */
    public static List<String> lines(BedwarsGame game, UUID viewer) {
        List<String> out = new ArrayList<String>();
        if (game.state() == BedwarsGame.State.WAITING || game.state() == BedwarsGame.State.COUNTDOWN) {
            out.add("\u00a77" + game.date() + "  \u00a78" + game.id());
            out.add(" ");
            out.add("\u00a7fMap: \u00a7a" + game.arena().map().name());
            out.add("\u00a7fPlayers: \u00a7a" + game.totalPlayers() + "/" + game.maxPlayers());
            out.add("  ");
            out.add(game.state() == BedwarsGame.State.COUNTDOWN
                    ? "\u00a7fStarting in \u00a7a" + Math.max(0, (int) Math.ceil(game.countdown() / 20.0)) + "s"
                    : "\u00a7fWaiting...");
            out.add("   ");
            String modeName = "Solo";
            if (game.modeId() != null) {
                GameModes.Mode m = GameModes.byId(game.modeId());
                if (m != null) modeName = m.displayName();
            }
            out.add("\u00a7fMode: \u00a7a" + modeName);
            out.add("\u00a7fVersion: \u00a77v1.6");
            out.add("    ");
            out.add("\u00a7ewww.hypixel.net");
            return out;
        }
        out.add("\u00a77" + game.date() + "  \u00a78" + game.id());
        out.add(" ");
        String event;
        if (game.state() == BedwarsGame.State.PLAYING && game.nextEventIndex() < 7)
            event = "\u00a7f" + game.nextEventName() + " in \u00a7a" + clock(game.nextEventSeconds());
        else event = "\u00a7fGame End in \u00a7a" + clock(0);
        out.add(event);
        out.add("  ");
        boolean stats = game.teams().size() <= 4;
        for (String team : game.teams().keySet()) {
            int players = game.teams().get(team).size();
            String status;
            if (game.hasBed(team)) status = "\u00a7a\u2714";
            else if (players > 0) status = "\u00a7a" + players;
            else status = "\u00a7c\u2718";
            String line = TeamColors.letterTag(team) + " \u00a7f" + TeamColors.displayName(team) + ": " + status;
            if (viewer != null && team.equals(game.teamOf(viewer))) line += "\u00a77 YOU";
            out.add(line);
        }
        out.add("   ");
        if (stats) {
            int[] st = viewer == null ? null : game.stats(viewer);
            out.add("\u00a7fKills: \u00a7a" + (st == null ? 0 : st[BedwarsGame.KILLS]));
            out.add("\u00a7fFinal Kills: \u00a7a" + (st == null ? 0 : st[BedwarsGame.FINAL_KILLS]));
            out.add("\u00a7fBeds Broken: \u00a7a" + (st == null ? 0 : st[BedwarsGame.BEDS_BROKEN]));
            out.add("    ");
        }
        out.add("\u00a7ewww.hypixel.net");
        return out;
    }

    /** Rebuild the sidebar from the game's current state. */
    public void update() {
        updateSidebar(sidebar, ids, lines(game));
        boolean playing = game.state() == BedwarsGame.State.PLAYING || game.state() == BedwarsGame.State.ENDING;
        for (Map.Entry<UUID, Sidebar> e : new ArrayList<Map.Entry<UUID, Sidebar>>(viewers.entrySet())) {
            List<String> idsFor = viewerIds.computeIfAbsent(e.getKey(), k -> new ArrayList<String>());
            updateSidebar(e.getValue(), idsFor, lines(game, e.getKey()));
            Player viewer = net.minestom.server.MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(e.getKey());
            if (viewer != null && playing) updateTab(viewer);
        }
    }

    private void updateTab(Player p) {
        int[] st = game.stats(p.getUuid());
        try {
            int star = Profiles.get(p).bwStar;
            int exp = Profiles.get(p).bwExp;
            p.sendPlayerListHeaderAndFooter(
                    net.kyori.adventure.text.Component.text(
                            "\u00a7bYou are playing on \u00a7e\u00a7lMC.HYPIXEL.NET\n"),
                    net.kyori.adventure.text.Component.text(
                            "\n\u00a7bStar: \u00a7e" + star + "\u2735 \u00a77(" + exp + "/"
                                    + BedwarsLevels.expForLevel(star) + ")"
                                    + "\n\u00a7bKills: \u00a7e" + st[BedwarsGame.KILLS]
                                    + "\u00a7b Final Kills: \u00a7e" + st[BedwarsGame.FINAL_KILLS]
                                    + "\u00a7b Beds Broken: \u00a7e" + st[BedwarsGame.BEDS_BROKEN]
                                    + "\n\n\u00a7aRanks, Boosters & MORE! \u00a7c\u00a7lSTORE.HYPIXEL.NET"));
        } catch (Throwable ignored) { }
    }

    private static void updateSidebar(Sidebar sb, List<String> ids, List<String> ls) {
        for (String id : ids) sb.removeLine(id);
        ids.clear();
        int score = ls.size();
        for (int i = 0; i < ls.size(); i++) {
            String id = "l" + i;
            sb.createLine(new Sidebar.ScoreboardLine(id, Component.text(ls.get(i)), score - i));
            ids.add(id);
        }
    }

    private void render() { update(); }

    private static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    public void show(Player player) {
        if (player == null) return;
        Sidebar sb = new Sidebar(Component.text("BED WARS", NamedTextColor.YELLOW, TextDecoration.BOLD));
        viewers.put(player.getUuid(), sb);
        List<String> idsFor = viewerIds.computeIfAbsent(player.getUuid(), k -> new ArrayList<String>());
        updateSidebar(sb, idsFor, lines(game, player.getUuid()));
        sb.addViewer(player);
        // Bukkit leaves the tab list alone during the waiting lobby; it sets the playing header/footer on start
        if (game.state() == BedwarsGame.State.PLAYING || game.state() == BedwarsGame.State.ENDING) updateTab(player);
    }

    public void hide(Player player) {
        if (player == null) return;
        Sidebar sb = viewers.remove(player.getUuid());
        if (sb != null) sb.removeViewer(player);
        viewerIds.remove(player.getUuid());
    }

    public Sidebar sidebar() { return sidebar; }
}
