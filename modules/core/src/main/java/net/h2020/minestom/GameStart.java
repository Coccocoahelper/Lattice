package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Starting a game for a player: by a specific map, or by picking a random arena that fits a mode.
 *
 * <p>Shared by the console command and the NPC mode menu. Each game module registers a {@link Launcher} for its
 * family; the core only knows the family name.
 */
public final class GameStart {

    /** A family's game starter, supplied by the module that owns the game. */
    public interface Launcher {
        String start(Games games, Player player, MapInfo map, boolean insane);
        default String startWithMode(Games games, Player player, MapInfo map, boolean insane, GameModes.Mode mode) {
            return start(games, player, map, insane);
        }
        default String startMode(Games games, Player player, GameModes.Mode mode) {
            return "No game for family " + mode.family() + ".";
        }
        /** Create a waiting game on a map without assigning a player (for /h2020 create). */
        default Object createGame(Games games, MapInfo map, GameModes.Mode mode) { return null; }
        /** Join an existing waiting game of this mode, fullest first (Bukkit findJoinable); null when none. */
        default String joinWaiting(Games games, Player player, GameModes.Mode mode) { return null; }
    }

    private static final Map<String, Launcher> LAUNCHERS = new LinkedHashMap<String, Launcher>();

    private GameStart() { }

    /** Register the launcher for a family (BEDWARS, SKYWARS, DUELS, PRACTICE). */
    public static void register(String family, Launcher launcher) {
        if (family == null || launcher == null) return;
        LAUNCHERS.put(family.toUpperCase(Locale.ROOT), launcher);
    }

    /** Start the game for a mode on a random arena of its family that seats that team count. */
    public static String byMode(Games games, MapCatalog catalog, Player player, GameModes.Mode mode) {
        LatticeGame from = Lobby.gameOf(player);
        if (from != null && !from.isGhost(player) && mode.id().equalsIgnoreCase(from.gameModeId())
                && (from.gameState().equals("WAITING") || from.gameState().equals("COUNTDOWN")))
            return "\u00a7cYou are already waiting for this game.";
        String said = queue(games, catalog, player, mode);
        // no game came of it: not left behind in the world of the last one (a new world takes a moment to load)
        if (from != null) net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (player.isOnline() && Lobby.gameOf(player) == from && player.getGameMode() != net.minestom.server.entity.GameMode.SPECTATOR)
                Lobby.send(player);
        }).delay(net.minestom.server.timer.TaskSchedule.seconds(3)).schedule();
        return said;
    }

    private static String queue(Games games, MapCatalog catalog, Player player, GameModes.Mode mode) {
        Lobby.enterGame(player);
        String family = mode.family().toUpperCase(Locale.ROOT);
        if (family.startsWith("BEDWARS")) family = "BEDWARS";
        Launcher l = LAUNCHERS.get(family);
        if (l == null) return "No game for family " + mode.family() + ".";
        if (mode.family().equalsIgnoreCase("PRACTICE")) {
            LastMode.record(player, mode);
            return l.startMode(games, player, mode);
        }
        // Bukkit findJoinable: the fullest waiting game of this mode is joined before a new map is picked
        String waiting = l.joinWaiting(games, player, mode);
        if (waiting != null) {
            LastMode.record(player, mode);
            return waiting;
        }
        List<MapInfo> fitting = catalog.arenas(mode);
        if (fitting.isEmpty()) return "No " + mode.family().toLowerCase() + " map for " + mode.id() + ".";
        MapInfo map = fitting.get(ThreadLocalRandom.current().nextInt(fitting.size()));
        boolean insane = mode.family().equalsIgnoreCase("SKYWARS") && mode.id().contains("insane");
        LastMode.record(player, mode);
        return l.startWithMode(games, player, map, insane, mode);
    }

    /** Create a waiting game for a mode on a map, through the family launcher. */
    public static Object create(Games games, MapInfo map, GameModes.Mode mode) {
        if (games == null || mode == null) return null;
        String family = (map == null ? mode.family() : map.family()).toUpperCase(Locale.ROOT);
        Launcher l = LAUNCHERS.get(family);
        return l == null ? null : l.createGame(games, map, mode);
    }

    public static String byMap(Games games, Player player, MapInfo map) { return byMap(games, player, map, false); }

    /** The same for a map picked for a mode, which decides team size and seats. */
    public static String byMap(Games games, Player player, MapInfo map, GameModes.Mode mode) {
        boolean insane = mode.family().equalsIgnoreCase("SKYWARS") && mode.id().contains("insane");
        Launcher l = LAUNCHERS.get(map.family().toUpperCase(Locale.ROOT));
        if (l == null) return "No game for family " + map.family() + ".";
        Lobby.enterGame(player);
        LastMode.record(player, mode);
        return l.startWithMode(games, player, map, insane, mode);
    }

    /** Start the game a map belongs to and put the player on it. Returns the message to show them. */
    public static String byMap(Games games, Player player, MapInfo map, boolean insane) {
        Lobby.enterGame(player);
        Launcher l = LAUNCHERS.get(map.family().toUpperCase(Locale.ROOT));
        if (l == null) return "No game for family " + map.family() + ".";
        return l.start(games, player, map, insane);
    }
}
