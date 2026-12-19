package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.Weather;
import net.minestom.server.timer.TaskSchedule;

/**
 * The main lobby: hotbar, join message, sidebar, void guard and the return-to-lobby path shared by every module.
 * Mirrors the Bukkit {@code LobbyManager} pieces the Minestom port supports.
 */
public final class Lobby {

    private static InstanceContainer lobby;
    private static Pos spawn;
    private static Games games;
    private static boolean started;
    private static long lastJoinMessage;

    private Lobby() { }

    /** Bind the lobby instance and start its once-a-second board and void-guard tasks. */
    public static void init(InstanceContainer instance, Pos spawnPos, Games running) {
        lobby = instance;
        spawn = spawnPos;
        games = running;
        try {
            lobby.setTime(6000);
            lobby.setWeather(Weather.CLEAR);
        } catch (Throwable ignored) { }
        if (started) return;
        started = true;
        MinecraftServer.getSchedulerManager().buildTask(Lobby::tickLobby)
                .repeat(TaskSchedule.tick(20)).schedule();
        MinecraftServer.getSchedulerManager().buildTask(Lobby::tickVoidGuard)
                .repeat(TaskSchedule.tick(4)).schedule();
        MinecraftServer.getSchedulerManager().buildTask(Cosmetics::tickAll)
                .repeat(TaskSchedule.tick(5)).schedule();
    }

    public static InstanceContainer instance() { return lobby; }
    public static Pos spawn() { return spawn; }
    public static void setSpawn(Pos pos) { if (pos != null) spawn = pos; }

    public static boolean isBot(Player p) {
        return p == null || p.getPlayerConnection() instanceof FakeConnection;
    }

    public static boolean isInLobby(Player p) {
        return p != null && lobby != null && p.getInstance() == lobby
                && (games == null || games.gameAt(p.getInstance()) == null);
    }

    /** Send a player to the main lobby, leaving any running game first. */
    public static void send(Player p) {
        if (p == null || lobby == null) return;
        Object g = games == null || p.getInstance() == null ? null : games.gameAt(p.getInstance());
        if (g instanceof LatticeGame game) game.leave(p.getUuid());
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        p.setInstance(lobby, spawn);
        enter(p);
    }

    /** Put the lobby hotbar on a player and show them the lobby board. */
    public static void enter(Player p) {
        LobbyItems.give(p);
        LobbySidebar.show(p);
    }

    /** Called when a player starts a game: the lobby board and hotbar give way to the game's own. */
    public static void enterGame(Player p) {
        LobbySidebar.hide(p);
        Cosmetics.leaveLobby(p);
        p.getInventory().clear();
    }

    public static void hideSidebar(Player p) { LobbySidebar.hide(p); }

    private static void tickLobby() {
        if (lobby == null) return;
        int online = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (isInLobby(p)) {
                if (!isBot(p)) {
                    online++;
                    if (p.getInventory().getItemStack(0).isAir()) LobbyItems.give(p);
                    if (LobbyVisibility.isHidden(p.getUuid())) LobbyVisibility.apply(p);
                    LobbySidebar.show(p);
                }
            } else {
                LobbySidebar.hide(p);
            }
        }
        LobbySidebar.update(online);
    }

    private static void tickVoidGuard() {
        if (lobby == null || spawn == null) return;
        double floor = Math.max(1, spawn.y() - 25);
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (!isInLobby(p) || isBot(p)) continue;
            GameMode mode = p.getGameMode();
            if (mode == GameMode.SPECTATOR || mode == GameMode.CREATIVE) continue;
            if (p.getPosition().y() > floor) continue;
            double from = p.getPosition().y();
            p.teleport(spawn);
            FallDamage.reset(p.getUuid());
            p.setVelocity(net.minestom.server.coordinate.Vec.ZERO);
            System.out.println("[void] " + p.getUsername() + " fell out of the lobby from y="
                    + Math.round(from) + ", returned to the hub spawn");
        }
    }

    /** Broadcast a ranked join line to the lobby (rank prefix + name, Bukkit LobbyManager.joinMessage). */
    public static void broadcastJoin(Player p) {
        if (p == null || !isInLobby(p) || isBot(p)) return;
        String msg = Profiles.get(p).prefix() + p.getUsername() + "\u00a76 joined the lobby!";
        for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (isInLobby(o) && !isBot(o)) o.sendMessage(Component.text(msg));
    }
}
