package net.h2020.replay;

import net.h2020.minestom.FakeConnection;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;

/** Adapts the core game objects (BedwarsGame, SkywarsGame, DuelsGame, PracticeGame) for the replay files. */
final class ReplayGames {

    private static final Map<Object, String> IDS = new IdentityHashMap<>();
    private static final java.util.Set<String> USED = new java.util.HashSet<>();

    private ReplayGames() {}

    static String idOf(Object game, Instance instance) {
        synchronized (IDS) {
            String known = IDS.get(game);
            if (known != null) return known;
            String base;
            if (game instanceof net.h2020.minestom.BedwarsGame bw) base = "bw-" + slug(bw.arena().map().name());
            else if (game instanceof net.h2020.minestom.SkywarsGame sw) base = "sw-" + slug(sw.arena().map().name());
            else if (game instanceof net.h2020.minestom.DuelsGame dg) base = "duel-" + slug(dg.arena().map().name());
            else if (game instanceof net.h2020.minestom.PracticeGame pg) base = pg.mode().id();
            else base = "game";
            String id = base;
            int n = 2;
            // a file left by an earlier run keeps its name
            while (USED.contains(id) || new java.io.File(Recorder.dir(), id + ".jsonl").exists()) id = base + "-" + (n++);
            USED.add(id);
            IDS.put(game, id);
            return id;
        }
    }

    static void forget(Object game) { synchronized (IDS) { IDS.remove(game); } }

    static String mapName(Object game) {
        if (game instanceof net.h2020.minestom.BedwarsGame bw) return bw.arena().map().name();
        if (game instanceof net.h2020.minestom.SkywarsGame sw) return sw.arena().map().name();
        if (game instanceof net.h2020.minestom.DuelsGame dg) return dg.arena().map().name();
        if (game instanceof net.h2020.minestom.PracticeGame pg) return pg.mode().displayName();
        return "?";
    }

    static String typeId(Object game) {
        if (game instanceof net.h2020.minestom.BedwarsGame bw) {
            return bw.modeId() == null ? "bedwars_eight_one" : bw.modeId();
        }
        if (game instanceof net.h2020.minestom.SkywarsGame sw) return sw.gameModeId();
        if (game instanceof net.h2020.minestom.DuelsGame dg) return dg.mode().id();
        if (game instanceof net.h2020.minestom.PracticeGame pg) return pg.mode().id();
        return "?";
    }

    static String family(Object game) {
        if (game instanceof net.h2020.minestom.BedwarsGame) return "BEDWARS";
        if (game instanceof net.h2020.minestom.SkywarsGame) return "SKYWARS";
        if (game instanceof net.h2020.minestom.DuelsGame) return "DUELS";
        if (game instanceof net.h2020.minestom.PracticeGame) return "PRACTICE";
        return "?";
    }

    static String teamOf(Object game, Player p) {
        if (p == null) return "-";
        if (game instanceof net.h2020.minestom.BedwarsGame bw) {
            String t = bw.teamOf(p.getUuid());
            return t == null ? "-" : t.toUpperCase(Locale.ROOT);
        }
        if (game instanceof net.h2020.minestom.SkywarsGame sw && sw.teamSize() > 1) {
            net.h2020.api.game.TeamColor[] colors = net.h2020.api.game.TeamColor.values();
            int i = sw.teamIndex(p.getUuid());
            return i < 0 ? "-" : colors[i % colors.length].name();
        }
        if (game instanceof net.h2020.minestom.DuelsGame dg) {
            int slot = dg.slotOf(p.getUuid());
            return slot == 0 ? "RED" : slot == 1 ? "AQUA" : "-";
        }
        return "-";
    }

    static boolean isEnding(Object game) {
        if (game instanceof net.h2020.minestom.BedwarsGame bw) return bw.state() == net.h2020.minestom.BedwarsGame.State.ENDING;
        if (game instanceof net.h2020.minestom.SkywarsGame sw) return sw.state() == net.h2020.minestom.SkywarsGame.State.ENDING;
        if (game instanceof net.h2020.minestom.DuelsGame dg) return dg.state() == net.h2020.minestom.DuelsGame.State.ENDING;
        if (game instanceof net.h2020.minestom.PracticeGame pg) return pg.state() == net.h2020.minestom.PracticeGame.State.ENDING;
        return true;
    }

    static boolean hasBot(Instance instance) {
        if (instance == null) return false;
        for (Player p : instance.getPlayers())
            if (p.getPlayerConnection() instanceof FakeConnection) return true;
        return false;
    }

    static boolean hasAnyBot(Instance instance) { return hasBot(instance); }

    private static String slug(String s) {
        if (s == null) return "?";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
    }
}
