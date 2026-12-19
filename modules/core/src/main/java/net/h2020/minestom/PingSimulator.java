package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerPacketEvent;
import net.minestom.server.event.player.PlayerPacketOutEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.network.packet.client.ClientPacket;
import net.minestom.server.network.packet.client.common.ClientKeepAlivePacket;
import net.minestom.server.network.packet.server.ServerPacket;
import net.minestom.server.network.packet.server.common.KeepAlivePacket;
import net.minestom.server.network.player.PlayerConnection;
import net.minestom.server.timer.TaskSchedule;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Simulated latency for real client connections, ported from the Bukkit {@code PingSimulator}. Each real packet
 * (keepalives exempt) is held for half the configured latency on each direction, plus or minus the jitter chosen
 * fresh for every packet. Bots keep their own latency model and are untouched.
 *
 * <p>Minestom exposes packets through events rather than a Netty pipeline: outgoing packets are cancelled on
 * {@link PlayerPacketOutEvent} and re-sent after the delay; incoming play packets are cancelled on
 * {@link PlayerPacketEvent} and fed back through the packet listener manager after the delay.
 */
public final class PingSimulator {

    public static final int MAX_PING = 1000;
    public static final int MAX_JITTER = 500;

    private static volatile boolean enabled;
    private static final Map<UUID, Integer> DELAYS = new ConcurrentHashMap<UUID, Integer>();
    private static final Map<UUID, Integer> JITTERS = new ConcurrentHashMap<UUID, Integer>();
    private static final Set<Object> BYPASS_OUT = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()));
    private static final Set<Object> BYPASS_IN = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()));

    private PingSimulator() { }

    /** Wire the simulator's listeners and set whether it starts enabled. */
    public static void install(GlobalEventHandler events, boolean startEnabled) {
        enabled = startEnabled;
        events.addListener(PlayerSpawnEvent.class, event -> {
            if (!event.isFirstSpawn()) return;
            Player p = event.getPlayer();
            if (Lobby.isBot(p)) return;
            Profiles.Profile pr = Profiles.get(p);
            DELAYS.put(p.getUuid(), clamp(pr.simulatedPing));
            JITTERS.put(p.getUuid(), clampJitter(pr.simulatedJitter));
        });
        events.addListener(PlayerDisconnectEvent.class, event -> {
            DELAYS.remove(event.getPlayer().getUuid());
            JITTERS.remove(event.getPlayer().getUuid());
        });
        events.addListener(PlayerPacketOutEvent.class, PingSimulator::onOutgoing);
        events.addListener(PlayerPacketEvent.class, PingSimulator::onIncoming);
    }

    /** Read core.simulated-ping from config.yml; false when missing or unreadable. */
    public static boolean readEnabled(Path configFile, boolean fallback) {
        if (configFile == null || !Files.isRegularFile(configFile)) return fallback;
        try {
            Object rootObj = new Yaml().load(Files.newBufferedReader(configFile));
            if (!(rootObj instanceof Map)) return fallback;
            Map<?, ?> root = (Map<?, ?>) rootObj;
            Object core = root.get("core");
            if (core instanceof Map<?, ?> coreMap && coreMap.get("simulated-ping") instanceof Boolean b) return b;
            if (root.get("simulated-ping") instanceof Boolean b) return b;
        } catch (IOException ignored) { }
        return fallback;
    }

    public static boolean enabled() { return enabled; }

    public static void setEnabled(boolean on) { enabled = on; }

    public static int delay(UUID id) {
        Integer v = id == null ? null : DELAYS.get(id);
        return v == null ? 0 : v;
    }

    public static int jitter(UUID id) {
        Integer v = id == null ? null : JITTERS.get(id);
        return v == null ? 0 : v;
    }

    public static void set(UUID id, int ms, int jitter) {
        if (id == null) return;
        DELAYS.put(id, clamp(ms));
        JITTERS.put(id, clampJitter(jitter));
    }

    public static void clear(UUID id) {
        if (id == null) return;
        DELAYS.remove(id);
        JITTERS.remove(id);
    }

    /** Set the player's latency and variability, save them on the profile. */
    public static boolean set(Player p, int ms, int jitter) {
        if (p == null) return false;
        int value = clamp(ms), jitterValue = clampJitter(jitter);
        set(p.getUuid(), value, jitterValue);
        Profiles.Profile pr = Profiles.get(p);
        if (!Lobby.isBot(p)) pr.real = true;
        pr.simulatedPing = value;
        pr.simulatedJitter = jitterValue;
        try { Profiles.save(); } catch (Throwable ignored) { }
        return true;
    }

    public static int clamp(int ms) { return Math.max(0, Math.min(MAX_PING, ms)); }

    public static int clampJitter(int ms) { return Math.max(0, Math.min(MAX_JITTER, ms)); }

    /** One direction's delay for a packet: half the base latency plus or minus the packet's jitter. */
    public static long packetDelay(int ms, int jitter) {
        int base = clamp(ms), jit = clampJitter(jitter);
        if (base <= 0 && jit <= 0) return 0;
        int effective = jit <= 0 ? base : base + ThreadLocalRandom.current().nextInt(-jit, jit + 1);
        return Math.max(0L, effective / 2L);
    }

    private static void onOutgoing(PlayerPacketOutEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        if (p == null || Lobby.isBot(p)) return;
        ServerPacket packet = event.getPacket();
        if (packet instanceof KeepAlivePacket) return;
        if (BYPASS_OUT.remove(packet)) return;
        long ms = packetDelay(delay(p.getUuid()), jitter(p.getUuid()));
        if (ms <= 0) return;
        event.setCancelled(true);
        BYPASS_OUT.add(packet);
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            try { p.sendPacket(packet); }
            catch (Throwable ignored) { BYPASS_OUT.remove(packet); }
        }).delay(TaskSchedule.millis(ms)).schedule();
    }

    private static void onIncoming(PlayerPacketEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        if (p == null || Lobby.isBot(p)) return;
        ClientPacket packet = event.getPacket();
        if (packet instanceof ClientKeepAlivePacket) return;
        if (BYPASS_IN.remove(packet)) return;
        long ms = packetDelay(delay(p.getUuid()), jitter(p.getUuid()));
        if (ms <= 0) return;
        event.setCancelled(true);
        BYPASS_IN.add(packet);
        PlayerConnection conn = p.getPlayerConnection();
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            try { MinecraftServer.getPacketListenerManager().processClientPacket(packet, conn); }
            catch (Throwable ignored) { BYPASS_IN.remove(packet); }
        }).delay(TaskSchedule.millis(ms)).schedule();
    }
}
