package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A SkyWars game on Minestom: the skeleton of the loop, using the map's island points for spawns.
 *
 * <p>Same shape as {@link BedwarsGame} but simpler - no beds, no forges: join → countdown → playing; a death takes
 * the player out and the last one alive wins.
 *
 * <p>Spawns come from each island's cage point, except that 144 of 240 skywars maps carry out-of-range cage data from
 * the import (z around 7.7e10, y = 260). For those the island's bounds - which are sane on all 238 maps that have
 * them - give the spawn instead: the centre of the box, on its top face.
 */
public final class SkywarsGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    public static final int MIN_PLAYERS = 2;
    public static final int COUNTDOWN_TICKS = 15 * 20;

    private final Arena arena;
    private final List<Pos> spawns = new ArrayList<Pos>();
    private final List<UUID> players = new ArrayList<UUID>();
    private final Set<UUID> alive = new LinkedHashSet<UUID>();

    private State state = State.WAITING;
    private int countdown;
    private int ticks;
    private Task task;
    /** Islands whose cage data was unusable and whose spawn came from bounds instead. */
    private int spawnsFromBounds;

    public SkywarsGame(Arena arena) {
        this.arena = arena;
        buildSpawns();
    }

    private void buildSpawns() {
        int n = 0;
        while (true) {
            String cageKey = "island." + n + ".cage";
            String boundsKey = "island." + n + ".bounds";
            boolean hasCage = arena.map().point(cageKey) != null;
            boolean hasBounds = !arena.map().pointsOf(boundsKey).isEmpty();
            if (!hasCage && !hasBounds) break;

            Pos spawn = hasCage ? cageSpawn(cageKey) : null;
            if (spawn == null && hasBounds) { spawn = boundsSpawn(boundsKey); spawnsFromBounds++; }
            if (spawn != null) spawns.add(spawn);
            n++;
        }
    }

    /** A cage point, or null when it is out of any sane range. */
    private Pos cageSpawn(String key) {
        double[] p = arena.map().point(key);
        if (p == null) return null;
        boolean sane = Math.abs(p[0]) <= 30000 && Math.abs(p[2]) <= 30000 && p[1] >= 0 && p[1] <= 256;
        return sane ? new Pos(p[0], p[1], p[2], (float) p[3], 0f) : null;
    }

    /** Centre of an island box, on its top face. */
    private Pos boundsSpawn(String key) {
        List<double[]> corners = arena.map().pointsOf(key);
        if (corners.size() < 2) return null;
        double[] a = corners.get(0), b = corners.get(1);
        return new Pos((a[0] + b[0]) / 2.0, Math.max(a[1], b[1]) + 1, (a[2] + b[2]) / 2.0, 0f, 0f);
    }

    public Arena arena() { return arena; }
    public State state() { return state; }
    public int ticks() { return ticks; }
    public int countdown() { return countdown; }
    public int spawnCount() { return spawns.size(); }
    public int spawnsFromBounds() { return spawnsFromBounds; }
    public Set<UUID> alive() { return alive; }

    /** Put a player on the next free island. Returns their spawn index, or -1 when the map is full. */
    public int join(UUID player) {
        if (spawns.isEmpty()) return -1;
        int index = players.size();
        if (index >= spawns.size()) return -1;
        players.add(player);
        alive.add(player);
        if (state == State.WAITING && alive.size() >= MIN_PLAYERS) { state = State.COUNTDOWN; countdown = COUNTDOWN_TICKS; }
        return index;
    }

    public Pos spawnFor(UUID player) {
        int i = players.indexOf(player);
        return i >= 0 && i < spawns.size() ? spawns.get(i) : null;
    }

    /** A death: out of the game; the last one alive wins. Returns true when this ended the game. */
    public boolean playerDied(UUID player) {
        if (!alive.remove(player)) return false;
        if (state == State.PLAYING && alive.size() <= 1) { state = State.ENDING; return true; }
        return false;
    }

    public UUID winner() {
        return alive.size() == 1 ? alive.iterator().next() : null;
    }

    public void forceStart() { state = State.PLAYING; countdown = 0; }

    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager().buildTask(this::tick).repeat(TaskSchedule.tick(1)).schedule();
    }

    public void tick() {
        ticks++;
        if (state == State.COUNTDOWN && --countdown <= 0) forceStart();
    }

    public void stop() { if (task != null) { task.cancel(); task = null; } }

    public String report() {
        return arena.map().name() + " [skywars] " + state + " ticks=" + ticks
                + " players=" + players.size() + " alive=" + alive.size()
                + " spawns=" + spawns.size() + " (from bounds: " + spawnsFromBounds + ")";
    }
}
