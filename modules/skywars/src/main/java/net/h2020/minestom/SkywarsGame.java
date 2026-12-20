package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
    private String modeId;
    private ChestHandler chests;
    private final List<List<net.minestom.server.inventory.Inventory>> islandInvs =
            new ArrayList<List<net.minestom.server.inventory.Inventory>>();
    private final List<net.minestom.server.inventory.Inventory> midInvs =
            new ArrayList<net.minestom.server.inventory.Inventory>();
    private final List<Pos> spawns = new ArrayList<Pos>();
    private final List<UUID> players = new ArrayList<UUID>();
    private final List<Cage> cages = new ArrayList<Cage>();
    private final Set<UUID> alive = new LinkedHashSet<UUID>();
    private final java.util.Map<UUID, Integer> kills = new LinkedHashMap<UUID, Integer>();
    private final java.util.Map<UUID, UUID> lastAttacker = new LinkedHashMap<UUID, UUID>();
    private final java.util.Map<UUID, Integer> lastAttackerTick = new LinkedHashMap<UUID, Integer>();
    private final Set<String> placedBlocks = new LinkedHashSet<String>();
    private Entity doomDragon;

    /** Hypixel 2020 SkyWars event times, in seconds from the start of play. */
    private static final int[] REFILL_AT = {180, 360};
    private static final int DOOM_AT = 900;
    private static final int END_AT = 1200;
    private long endAt = -1;
    private boolean finished;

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

    /** Remember which queue mode launched this game, so skywars.min-players.<mode> can apply. */
    public void setModeId(String id) { this.modeId = id; }

    /** Players needed before the countdown starts: skywars.min-players or the 2020 default of 2. */
    public int minPlayersNeeded() {
        return LatticeConfig.get().skywarsMinPlayers(modeId, MIN_PLAYERS);
    }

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
    public boolean insane() { return insane; }
    public State state() { return state; }
    @Override public String gameId() {
        return "sw_" + Integer.toString(System.identityHashCode(this) & 0xfffff, 36);
    }
    @Override public String family() { return "SKYWARS"; }
    @Override public String gameMap() { return arena.map().name(); }
    @Override public String gameState() { return state.name(); }
    @Override public int gamePlayerCount() { return players.size(); }
    @Override public int maxPlayers() { return spawns.size(); }
    @Override public net.minestom.server.instance.Instance instance() { return arena.instance(); }
    @Override public boolean addPlayer(Player p) {
        if (p == null) return false;
        int i = join(p.getUuid());
        if (i < 0) return false;
        Pos spawn = spawnFor(p.getUuid());
        if (spawn != null) {
            if (p.getInstance() == arena.instance()) p.teleport(spawn);
            else p.setInstance(arena.instance(), spawn);
        }
        return true;
    }
    @Override public void shutdown() {
        stop();
        state = State.ENDING;
        finished = true;
        if (doomDragon != null && !doomDragon.isRemoved()) { doomDragon.remove(); doomDragon = null; }
        for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) Lobby.send(p);
    }
    public void onSecond(Runnable r) { this.secondHook = r; }
    public int ticks() { return ticks; }
    public int countdown() { return countdown; }
    public int spawnCount() { return spawns.size(); }
    public int spawnsFromBounds() { return spawnsFromBounds; }
    public Set<UUID> alive() { return alive; }
    public boolean contains(UUID player) { return players.contains(player); }
    public boolean isAlive(UUID player) { return alive.contains(player); }
    public int kills(UUID player) { return kills.getOrDefault(player, 0); }
    public int playerCount() { return players.size(); }
    public int doomDragonCount() { return doomDragon != null && !doomDragon.isRemoved() ? 1 : 0; }

    public Pos midPoint() {
        double[] m = arena.map().point("mid");
        if (m != null) return new Pos(m[0], m[1], m[2]);
        return arena.teamSpawns().isEmpty() ? new Pos(0, 64, 0) : arena.teamSpawns().get(0);
    }

    public Pos spectatorSpawn() {
        double[] s = arena.map().point("spectator");
        if (s != null) return new Pos(s[0], s[1], s[2]);
        Pos mid = midPoint();
        return new Pos(mid.x(), mid.y() + 15, mid.z());
    }

    /** Null when a living player may place this block, else the denial line. */
    @Override
    public String placeDenial(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        if (state != State.PLAYING || player == null || !alive.contains(player.getUuid()))
            return "\u00a7cYou can't place blocks right now!";
        int y = pos.blockY();
        if (arena.map().buildLimit() > 0 && y > arena.map().buildLimit())
            return "\u00a7cBuild height limit reached!";
        double[] min = arena.map().boundsMin(), max = arena.map().boundsMax();
        if (min != null && max != null
                && (pos.blockX() < Math.floor(min[0]) || pos.blockX() > Math.floor(max[0])
                || pos.blockZ() < Math.floor(min[2]) || pos.blockZ() > Math.floor(max[2])))
            return "\u00a7cYou can't place blocks there!";
        return null;
    }

    @Override
    public void onBlockPlaced(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        if (state == State.PLAYING && player != null && alive.contains(player.getUuid()))
            placedBlocks.add(pos.blockX() + "," + pos.blockY() + "," + pos.blockZ());
    }

    @Override
    public boolean canBreak(Player player, net.minestom.server.coordinate.BlockVec pos,
                            net.minestom.server.instance.block.Block block) {
        return state == State.PLAYING && player != null && alive.contains(player.getUuid())
                && placedBlocks.contains(pos.blockX() + "," + pos.blockY() + "," + pos.blockZ());
    }

    @Override
    public void onBlockBroken(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        placedBlocks.remove(pos.blockX() + "," + pos.blockY() + "," + pos.blockZ());
    }

    /** Put a player on the next free island. Returns their spawn index, or -1 when the map is full. */
    public int join(UUID player) {
        if (spawns.isEmpty()) return -1;
        int index = players.size();
        if (index >= spawns.size()) return -1;
        players.add(player);
        alive.add(player);
        Cage cage = new Cage(spawns.get(index), 1);              // solo cage; team cages are 2x2
        cage.build(arena.instance(), Cosmetics.cageBlock(player));
        cages.add(cage);
        if (state == State.WAITING && alive.size() >= minPlayersNeeded()) { state = State.COUNTDOWN; countdown = COUNTDOWN_TICKS; }
        return index;
    }

    public Pos spawnFor(UUID player) {
        int i = players.indexOf(player);
        return i >= 0 && i < spawns.size() ? spawns.get(i) : null;
    }

    /** A death: out of the game; the last one alive wins. Returns true when this ended the game. */
    public boolean playerDied(UUID player) {
        if (!alive.remove(player)) return false;
        if (state == State.PLAYING && alive.size() <= 1) {
            state = State.ENDING;
            endAt = ticks + 10 * 20L;
            awardWinner();
            UUID win = alive.isEmpty() ? null : alive.iterator().next();
            for (UUID id : players) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (p == null) continue;
                boolean won = id.equals(win);
                Titles.show(p, won ? "\u00a7a\u00a7lVICTORY!" : "\u00a7c\u00a7lGAME OVER!", "", 5, 80, 20);
            }
            return true;
        }
        return false;
    }

    private boolean awarded;

    /** Award the last player standing their SkyWars win stats. */
    private void awardWinner() {
        if (awarded || alive.size() != 1) return;
        awarded = true;
        UUID w = alive.iterator().next();
        Profiles.Profile pr = Profiles.get(w);
        pr.swWins++;
        pr.swCoins += insane ? 100 : 50;
        pr.swTokens += insane ? 60 : 30;
        pr.addSkywarsExp(10);
        pr.addNetworkExp(250);
        net.minestom.server.entity.Player wp = net.minestom.server.MinecraftServer.getConnectionManager()
                .getOnlinePlayerByUuid(w);
        if (wp != null) Cosmetics.victoryDance(wp);
        Profiles.save();
    }

    /** A player left: out of the game, and the last one alive wins exactly as on a death. */
    public void leave(UUID player) { playerDied(player); }

    /** Remember who last hit a victim (10 s combat tag, SkyWars kill credit). */
    public void recordDamage(Player victim, Entity attacker) {
        if (victim == null || !(attacker instanceof Player a)) return;
        if (state != State.PLAYING || !alive.contains(victim.getUuid()) || !alive.contains(a.getUuid())) return;
        if (victim.getUuid().equals(a.getUuid())) return;
        lastAttacker.put(victim.getUuid(), a.getUuid());
        lastAttackerTick.put(victim.getUuid(), ticks);
    }

    public UUID recentAttacker(UUID victim) {
        Integer at = lastAttackerTick.get(victim);
        if (at == null || ticks - at > 10 * 20) return null;
        UUID id = lastAttacker.get(victim);
        return id != null && alive.contains(id) ? id : null;
    }

    /** A real player death: broadcast the kill line, credit the killer, eliminate and end if one is left. */
    public boolean handleDeath(Player victim) {
        UUID id = victim.getUuid();
        if (state != State.PLAYING || !alive.contains(id)) return false;
        UUID killerId = recentAttacker(id);
        String killerName = null;
        if (killerId != null) {
            Player killer = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(killerId);
            killerName = killer == null ? "unknown" : killer.getUsername();
        }
        boolean voidDeath = victim.getPosition().y() < 0;
        String line = killerId == null ? null : Cosmetics.killMessage(killerId, victim.getUsername(), killerName,
                false, voidDeath);
        if (line == null) {
            line = victim.getUsername() + "\u00a7e ";
            if (killerId != null) {
                line += voidDeath ? "was thrown into the void by " + killerName + "\u00a7e."
                        : "was slain by " + killerName + "\u00a7e.";
            } else if (voidDeath) {
                line += "fell into the void.";
            } else {
                line += "died.";
            }
        }
        if (killerId != null) {
            kills.put(killerId, kills(killerId) + 1);
            Profiles.Profile kp = Profiles.get(killerId);
            kp.swKills++;
            kp.swCoins += insane ? 25 : 10;
            kp.swTokens += 5;
            kp.addSkywarsExp(2);
            kp.addNetworkExp(15);
            Cosmetics.killEffect(killerId, arena.instance(), victim.getPosition(), false);
            Profiles.save();
        }
        broadcast(line);
        lastAttacker.remove(id);
        lastAttackerTick.remove(id);
        return playerDied(id);
    }

    private void broadcast(String line) {
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getInstance() == arena.instance() && !Lobby.isBot(p))
                p.sendMessage(net.kyori.adventure.text.Component.text(line));
    }

    public UUID winner() {
        return alive.size() == 1 ? alive.iterator().next() : null;
    }

    public void forceStart() {
        state = State.PLAYING;
        countdown = 0;
        for (Cage cage : cages) cage.remove(arena.instance());   // the cages open when play begins
        cages.clear();
        // the chosen kit goes in when the cages open
        for (UUID id : players) {
            net.minestom.server.entity.Player p = net.minestom.server.MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(id);
            if (p == null) continue;
            p.getInventory().clear();
            p.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
            p.setHealth(20f);
            p.setFood(20);
            SkywarsKits.selected(id).apply(p.getInventory(), insane);
            Cosmetics.applySkywarsPerk(p.getInventory(), id);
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
        if (state == State.PLAYING) {
            playingTicks++;
            int seconds = playingTicks / 20;
            for (int at : REFILL_AT) {
                if (seconds == at) {
                    refillAll();
                    broadcast("\u00a7eChests refilled!");
                }
            }
            if (seconds == DOOM_AT) spawnDoom();
            if (seconds >= END_AT) endGame();
            if (doomDragon != null && !doomDragon.isRemoved() && ticks % 10 == 0) tickDoom();
        } else if (state == State.ENDING) {
            if (!finished && endAt > 0 && ticks >= endAt) finishOnce();
        }
    }

    private void spawnDoom() {
        if (doomDragon != null && !doomDragon.isRemoved()) return;
        Pos mid = midPoint();
        doomDragon = new Entity(net.minestom.server.entity.EntityType.ENDER_DRAGON);
        doomDragon.setNoGravity(true);
        doomDragon.setCustomName(net.kyori.adventure.text.Component.text("Ender Dragon"));
        doomDragon.setInstance(arena.instance(), new Pos(mid.x(), mid.y() + 25, mid.z()));
        broadcast("\u00a7c\u00a7lDOOM! \u00a7eThe Ender Dragon has spawned!");
    }

    private void tickDoom() {
        Pos mid = midPoint();
        Pos cur = doomDragon.getPosition();
        Player best = null;
        double bestD = 90 * 90;
        for (UUID id : alive) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p == null) continue;
            double d = p.getPosition().distance(cur);
            if (d < bestD) { bestD = d; best = p; }
        }
        Pos next;
        if (best != null) {
            double dx = best.getPosition().x() - cur.x();
            double dy = best.getPosition().y() + 2 - cur.y();
            double dz = best.getPosition().z() - cur.z();
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-4) return;
            next = new Pos(cur.x() + dx / len, cur.y() + dy / len, cur.z() + dz / len, cur.yaw(), cur.pitch());
        } else {
            double a = ticks / 40.0;
            next = new Pos(mid.x() + Math.cos(a) * 20, mid.y() + 20, mid.z() + Math.sin(a) * 20, cur.yaw(), cur.pitch());
        }
        doomDragon.teleport(next);
    }

    private void endGame() {
        if (state == State.ENDING) return;
        state = State.ENDING;
        endAt = ticks + 10 * 20L;
        broadcast("\u00a7cTime's up!");
    }

    private void finishOnce() {
        finished = true;
        if (doomDragon != null) { doomDragon.remove(); doomDragon = null; }
        for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) {
            Lobby.send(p);
        }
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
