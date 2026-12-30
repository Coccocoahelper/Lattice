package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;

import java.lang.reflect.Field;
import java.util.Set;

/** Small online-player counters used by the lobby menus, board and join messages. */
public final class MinecraftServerPlayers {

    private MinecraftServerPlayers() { }

    /**
     * Put a fake-connection bot into Minestom's play-player set, so the rest of the server (games, tab list,
     * {@code getOnlinePlayerByUuid}, {@code getOnlinePlayers}) resolves it like any online player. Bots never
     * answer keepalives, so they are deliberately not added to the keep-alive set.
     */
    @SuppressWarnings("unchecked")
    public static boolean trackBot(Player p) {
        if (p == null) return false;
        try {
            Field f = net.minestom.server.network.ConnectionManager.class.getDeclaredField("playPlayers");
            f.setAccessible(true);
            Set<Player> set = (Set<Player>) f.get(MinecraftServer.getConnectionManager());
            return set.add(p);
        } catch (Throwable t) {
            System.out.println("[lattice] could not track bot " + p.getUsername() + ": " + t);
            return false;
        }
    }

    /** Remove a bot from Minestom's play-player set (its connection never triggers the normal disconnect path). */
    @SuppressWarnings("unchecked")
    public static void untrackBot(Player p) {
        if (p == null) return;
        try {
            Field f = net.minestom.server.network.ConnectionManager.class.getDeclaredField("playPlayers");
            f.setAccessible(true);
            Set<Player> set = (Set<Player>) f.get(MinecraftServer.getConnectionManager());
            set.remove(p);
        } catch (Throwable ignored) { }
    }

    /** Everybody online by id, made anew every tick. */
    private static volatile java.util.Map<java.util.UUID, Player> byId;

    /**
     * The same answer as {@code getOnlinePlayerByUuid}, which goes through all players of the server each time: too slow
     * for what is asked hundreds of times a tick.
     */
    public static Player byUuid(java.util.UUID id) {
        java.util.Map<java.util.UUID, Player> map = byId;
        if (map == null) map = startIndex();
        Player p = map.get(id);
        // left since the tick began, or not there yet
        return p != null && !p.isRemoved() && p.isOnline() ? p : MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
    }

    private static synchronized java.util.Map<java.util.UUID, Player> startIndex() {
        if (byId == null) {
            index();
            MinecraftServer.getSchedulerManager().buildTask(MinecraftServerPlayers::index)
                    .repeat(net.minestom.server.timer.TaskSchedule.tick(1)).schedule();
        }
        return byId;
    }

    private static void index() {
        java.util.Map<java.util.UUID, Player> map = new java.util.HashMap<>();
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) map.put(p.getUuid(), p);
        byId = map;
    }

    public static int online() {
        return MinecraftServer.getConnectionManager().getOnlinePlayers().size();
    }

    /** Real player count, or the drifting Hypixel-sized count when core.fake-player-counts is on. */
    public static int fakeNetwork(int real) {
        LatticeConfig.Config cfg = LatticeConfig.get();
        if (cfg == null || !cfg.fakePlayerCounts) return real;
        double t = System.currentTimeMillis() / 1000.0;
        double drift = 1.0 + 0.04 * Math.sin(t / 97.0 + 42.0) + 0.015 * Math.sin(t / 13.0 + 126.0);
        return (int) (98500 * drift) + Math.max(0, real);
    }

    /** The whole-network count shown by menus and the main lobby board. */
    public static int network() {
        int real = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (!Lobby.isBot(p)) real++;
        return fakeNetwork(real);
    }

    /** Online players that are real connections (not fake-connection bots). */
    public static int realOnline() {
        int n = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (!Lobby.isBot(p)) n++;
        return n;
    }

    /** Real (non-bot) players standing in the main lobby. */
    public static int lobby() {
        int n = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (Lobby.isInLobby(p) && !Lobby.isBot(p)) n++;
        return n;
    }
}
