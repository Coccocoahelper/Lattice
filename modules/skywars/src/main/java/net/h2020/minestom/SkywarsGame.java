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
public final class SkywarsGame implements LatticeGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    public static final int MIN_PLAYERS = 2;
    public static final int COUNTDOWN_TICKS = 15 * 20;

    private final Arena arena;
    private final boolean insane;
    private ChestHandler chests;
    private final List<List<net.minestom.server.inventory.Inventory>> islandInvs =
            new ArrayList<List<net.minestom.server.inventory.Inventory>>();
    private final List<net.minestom.server.inventory.Inventory> midInvs =
            new ArrayList<net.minestom.server.inventory.Inventory>();
    private final List<Pos> spawns = new ArrayList<Pos>();
    private final List<UUID> players = new ArrayList<UUID>();
    private final List<Cage> cages = new ArrayList<Cage>();
    private final Set<UUID> alive = new LinkedHashSet<UUID>();

    /** Hypixel 2020 SkyWars event times, in seconds from the start of play. */
    private static final int[] REFILL_AT = {180, 360};
    private static final int END_AT = 1200;

    private Runnable secondHook;
    private State state = State.WAITING;
    /** Ticks elapsed since the game started playing (the countdown does not count). */
    private int playingTicks;
    /** Refills performed so far - also the diagnostic that they happened. */
    private int refills;
    private int countdown;
    private int ticks;
    private Task task;
    /** Islands whose cage data was unusable and whose spawn came from bounds instead. */
    private int spawnsFromBounds;

    public SkywarsGame(Arena arena) { this(arena, false); }

    public SkywarsGame(Arena arena, boolean insane) {
        this.arena = arena;
        this.insane = insane;
        buildSpawns();
        Games.register(arena.instance(), this);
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
    public void onSecond(Runnable r) { this.secondHook = r; }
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
        Cage cage = new Cage(spawns.get(index), 1);              // solo cage; team cages are 2x2
        cage.build(arena.instance(), net.minestom.server.instance.block.Block.GLASS);
        cages.add(cage);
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

    /** A player left: out of the game, and the last one alive wins exactly as on a death. */
    public void leave(UUID player) { playerDied(player); }

    public UUID winner() {
        return alive.size() == 1 ? alive.iterator().next() : null;
    }

    public void forceStart() {
        state = State.PLAYING;
        countdown = 0;
        for (Cage cage : cages) cage.remove(arena.instance());   // the cages open when play begins
        cages.clear();
        // the starter kit goes in when the cages open
        for (UUID id : players) {
            net.minestom.server.entity.Player p = net.minestom.server.MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(id);
            if (p != null) SkywarsKits.DEFAULT.apply(p.getInventory(), insane);
        }
    }

    public void start() {
        if (task != null) return;
        fillChests();
        task = MinecraftServer.getSchedulerManager().buildTask(this::tick).repeat(TaskSchedule.tick(1)).schedule();
    }

    public void tick() {
        ticks++;
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        if (state == State.COUNTDOWN && --countdown <= 0) forceStart();
        if (state != State.PLAYING) return;

        playingTicks++;
        int seconds = playingTicks / 20;
        for (int at : REFILL_AT) if (seconds == at) refillAll();
        if (seconds >= END_AT) state = State.ENDING;
    }

    public int refills() { return refills; }
    public int playingTicks() { return playingTicks; }

    /** Refill every chest from the tables - the SkyWars refill event. */
    public void refillAll() {
        refills++;
        java.util.Random r = new java.util.Random();
        for (List<net.minestom.server.inventory.Inventory> invs : islandInvs)
            ChestFiller.fillIsland(invs, SkywarsLoot.island(insane), r);
        for (net.minestom.server.inventory.Inventory inv : midInvs)
            ChestFiller.fillMid(inv, SkywarsLoot.mid(insane), r);
    }

    /**
     * Fill every island's chests and the mid chests from the loot tables and make them openable.
     *
     * <p>Chest positions come from the map's own {@code island.N.chests} and {@code mid.chests} points. Each island's
     * chests are filled together so the guarantees (armour in one, sword and blocks in another, projectiles in the
     * third) can be spread across them exactly as the Bukkit filler does.
     */
    private void fillChests() {
        if (chests != null) return;
        chests = new ChestHandler();
        java.util.Random r = new java.util.Random();
        LootTable islandTable = SkywarsLoot.island(insane);
        LootTable midTable = SkywarsLoot.mid(insane);

        for (int n = 0; ; n++) {
            List<double[]> pts = arena.map().pointsOf("island." + n + ".chests");
            if (pts.isEmpty()) break;
            List<net.minestom.server.inventory.Inventory> invs =
                    new ArrayList<net.minestom.server.inventory.Inventory>();
            for (double[] p : pts) {
                net.minestom.server.inventory.Inventory inv = new net.minestom.server.inventory.Inventory(
                        net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "Chest");
                invs.add(inv);
                placeChest(p, inv);
            }
            ChestFiller.fillIsland(invs, islandTable, r);
            islandInvs.add(invs);
        }
        for (double[] p : arena.map().pointsOf("mid.chests")) {
            net.minestom.server.inventory.Inventory inv = new net.minestom.server.inventory.Inventory(
                    net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "Mid Chest");
            ChestFiller.fillMid(inv, midTable, r);
            placeChest(p, inv);
            midInvs.add(inv);
        }
    }

    private void placeChest(double[] p, net.minestom.server.inventory.Inventory inv) {
        int x = (int) Math.floor(p[0]), y = (int) Math.floor(p[1]), z = (int) Math.floor(p[2]);
        arena.instance().setBlock(x, y, z,
                net.minestom.server.instance.block.Block.CHEST.withHandler(chests));
        chests.put(x, y, z, inv);
    }

    /** How many chests this game filled, for a diagnostic. */
    public int chestCount() { return chests == null ? 0 : chests.count(); }

    /** The chest inventory at a block position, or null. */
    public net.minestom.server.inventory.Inventory chestAt(int x, int y, int z) {
        return chests == null ? null : chests.getAt(x, y, z);
    }

    public int cageCount() { return cages.size(); }

    public void stop() { if (task != null) { task.cancel(); task = null; } }

    public String report() {
        return arena.map().name() + " [skywars] " + state + " ticks=" + ticks
                + " players=" + players.size() + " alive=" + alive.size()
                + " spawns=" + spawns.size() + " (from bounds: " + spawnsFromBounds + ")";
    }
}
