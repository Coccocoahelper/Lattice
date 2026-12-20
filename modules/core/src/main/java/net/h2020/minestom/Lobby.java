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
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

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

    /** The server config file (same property as the admin command and module settings). */
    public static Path configPath() {
        return Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
    }

    /** The hub key under {@code core.lobby-spawns}, matching main's configuredHubKey for the main lobby. */
    public static String spawnKey() {
        Map<String, Object> root = readConfig(configPath());
        Object maps = root.get("maps");
        if (maps instanceof Map<?, ?> mm) {
            Object v = mm.get("main-lobby-world");
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v);
        }
        return "swofty_lobby_main";
    }

    /** The saved lobby spawn from config, or null when none has been set via /h2020 setspawn. */
    public static Pos savedSpawn() {
        return readSavedSpawn(configPath(), spawnKey());
    }

    /** Read {@code core.lobby-spawns.<key>} from a config file; null when absent or incomplete. */
    public static Pos readSavedSpawn(Path file, String key) {
        if (file == null || key == null) return null;
        Object cur = readConfig(file);
        for (String part : new String[]{"core", "lobby-spawns", key}) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            cur = m.get(part);
        }
        if (!(cur instanceof Map<?, ?> c)) return null;
        Object x = c.get("x"), y = c.get("y"), z = c.get("z");
        if (!(x instanceof Number) || !(y instanceof Number) || !(z instanceof Number)) return null;
        double yaw = c.get("yaw") instanceof Number yn ? yn.doubleValue() : 0;
        double pitch = c.get("pitch") instanceof Number pn ? pn.doubleValue() : 0;
        return new Pos(((Number) x).doubleValue(), ((Number) y).doubleValue(), ((Number) z).doubleValue(),
                (float) yaw, (float) pitch);
    }

    /** Set the live lobby spawn and persist it under {@code core.lobby-spawns.<hubKey>} (main's setSpawn). */
    public static boolean persistSpawn(Pos pos) {
        if (pos == null) return false;
        spawn = pos;
        Path file = configPath();
        String key = spawnKey();
        Map<String, Object> root = readConfig(file);
        Map<String, Object> core = child(root, "core");
        Map<String, Object> spawns = child(core, "lobby-spawns");
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("x", round2(pos.x()));
        entry.put("y", round2(pos.y()));
        entry.put("z", round2(pos.z()));
        entry.put("yaw", Math.round(pos.yaw()));
        entry.put("pitch", 0);
        spawns.put(key, entry);
        return writeConfig(file, root);
    }

    private static double round2(double v) { return Math.round(v * 100) / 100.0; }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> parent, String key) {
        Object cur = parent.get(key);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (cur instanceof Map<?, ?> m)
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        parent.put(key, out);
        return out;
    }

    private static Map<String, Object> readConfig(Path file) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        try {
            if (file == null || !Files.isRegularFile(file)) return out;
            Object root = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            if (root instanceof Map<?, ?> m)
                for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        } catch (Throwable ignored) { }
        return out;
    }

    private static boolean writeConfig(Path file, Map<String, Object> root) {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(file, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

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
            io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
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
