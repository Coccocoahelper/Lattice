package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Starting a game for a player: by a specific map, or by picking a random arena that fits a mode.
 *
 * <p>Shared by the console command and the NPC mode menu so both take the same path into {@link Games}.
 */
public final class GameStart {

    private GameStart() { }

    /** Start the game for a mode on a random arena of its family that seats that team count. */
    public static String byMode(Games games, MapCatalog catalog, Player player, GameModes.Mode mode) {
        if (mode.family().equalsIgnoreCase("PRACTICE")) {
            PracticeGame g = games.playPractice(mode);
            g.join(player);
            return "Practice: " + mode.displayName() + " - the arena and timer are in, the drill itself is not yet.";
        }
        List<MapInfo> fitting = new ArrayList<MapInfo>();
        for (MapInfo m : catalog.arenas(mode.family()))
            if (m.teams().contains(mode.teams())) fitting.add(m);
        if (fitting.isEmpty()) return "No " + mode.family().toLowerCase() + " map for " + mode.id() + ".";
        MapInfo map = fitting.get(ThreadLocalRandom.current().nextInt(fitting.size()));
        boolean insane = mode.family().equalsIgnoreCase("SKYWARS") && mode.id().contains("insane");
        return byMap(games, player, map, insane);
    }

    public static String byMap(Games games, Player player, MapInfo map) { return byMap(games, player, map, false); }

    /** Start the game a map belongs to and put the player on it. Returns the message to show them. */
    public static String byMap(Games games, Player player, MapInfo map, boolean insane) {
        switch (map.family().toUpperCase(java.util.Locale.ROOT)) {
            case "BEDWARS": {
                BedwarsGame g = games.playBedwars(map);
                String team = g.join(player);
                if (g.state() == BedwarsGame.State.WAITING) g.forceStart();
                BedwarsScoreboard board = new BedwarsScoreboard(g);
                board.show(player);
                g.onSecond(board::update);
                return "Playing " + map.family() + "/" + map.name() + " ("
                        + (g.speed() == null ? "default" : g.speed().label()) + ") as " + team
                        + ". " + g.forges().size() + " forge(s) running.";
            }
            case "SKYWARS": {
                SkywarsGame g = games.playSkywars(map, insane);
                int i = g.join(player.getUuid());
                if (i < 0) return map.name() + " has no free island spawn.";
                player.setInstance(g.arena().instance(), g.spawnFor(player.getUuid()));
                g.forceStart();
                SkywarsScoreboard board = new SkywarsScoreboard(g);
                board.show(player);
                g.onSecond(board::update);
                return "Playing " + map.family() + "/" + map.name() + " on island " + i + ".";
            }
            case "DUELS": {
                DuelsGame g = games.playDuels(map);
                int slot = g.join(player.getUuid());
                if (slot < 0) return map.name() + " is full.";
                player.setInstance(g.arena().instance(), g.spawnFor(player.getUuid()));
                DuelsScoreboard dboard = new DuelsScoreboard(g);
                dboard.show(player);
                g.onSecond(dboard::update);
                return "Playing " + map.family() + "/" + map.name() + " in slot " + slot + ".";
            }
            default:
                return "No game for family " + map.family() + ".";
        }
    }
}
