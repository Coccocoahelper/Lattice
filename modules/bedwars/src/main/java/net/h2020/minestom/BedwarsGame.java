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
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A Bed Wars game on Minestom: an {@link Arena}, one {@link TeamForge} per team, and the phases around them.
 *
 * <p>What runs today: the phases (waiting → countdown → playing), balanced team assignment, and the forge tick.
 * What is still missing: the shop, bed destruction, respawn and win detection. Those slot into {@link #tick()}
 * without changing this shape.
 */
public final class BedwarsGame implements LatticeGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    /** Players needed before the countdown starts on its own. */
    public static final int MIN_PLAYERS = 2;
    /** Countdown length, in ticks. */
    public static final int COUNTDOWN_TICKS = 15 * 20;
    /** Respawn delay with a bed still alive, in seconds (Bukkit BedwarsSettings default 5). */
    public static final int RESPAWN_SECONDS = 5;

    /** 2020 event sequence, seconds after the game started (Bukkit BedwarsGame). */
    private static final int[] EVENT_TIMES = {6 * 60, 12 * 60, 18 * 60, 24 * 60, 30 * 60, 40 * 60, 50 * 60};
    private static final String[] EVENT_NAMES = {"Diamond II", "Emerald II", "Diamond III", "Emerald III",
            "Bed gone", "Sudden Death", "Game End"};

    private final Arena arena;
    private final GeneratorSpeed speed;
    private final List<TeamForge> forges = new ArrayList<TeamForge>();
    private final List<MidGenerator> midGenerators = new ArrayList<MidGenerator>();
    private final Dragons dragons;
    /** Team name -> the players on it. Insertion ordered so the map's own team order is kept. */
    private final Map<String, List<UUID>> teams = new LinkedHashMap<String, List<UUID>>();

    /** Team -> the block its bed sits on (map.yml's first team.X.bed point). */
    private final Map<String, Pos> beds = new LinkedHashMap<String, Pos>();
    /** Every bed block (foot and head) -> owning team. */
    private final Map<String, String> bedBlocks = new LinkedHashMap<String, String>();
    private final Map<String, List<Pos>> bedPositions = new LinkedHashMap<String, List<Pos>>();
    /** Positions players placed during this game (only these can be broken). */
    private final java.util.Set<String> placedBlocks = new java.util.LinkedHashSet<String>();
    public enum NpcKind { ITEM_SHOP, UPGRADES }
    public record NpcInfo(NpcKind kind, String team) { }
    private final Map<Entity, NpcInfo> npcs = new LinkedHashMap<Entity, NpcInfo>();
    /** Per-player match stats: kills, final kills, beds broken, deaths. */
    public static final int KILLS = 0, FINAL_KILLS = 1, BEDS_BROKEN = 2, DEATHS = 3;
    private final Map<UUID, int[]> stats = new LinkedHashMap<UUID, int[]>();
    private final Map<UUID, UUID> lastAttacker = new LinkedHashMap<UUID, UUID>();
    private final Map<UUID, Integer> lastAttackerTick = new LinkedHashMap<UUID, Integer>();
    private String modeId;
    private final java.util.Set<String> bedsAlive = new java.util.LinkedHashSet<String>();
    private final java.util.Set<String> eliminated = new java.util.LinkedHashSet<String>();
    /** Players who are out: dead with no bed to come back to. */
    private final java.util.Set<UUID> out = new java.util.LinkedHashSet<UUID>();
    /** Per-player respawn countdown: tick when they come back, and the last second shown in the title. */
    private final Map<UUID, Integer> respawnAt = new LinkedHashMap<UUID, Integer>();
    private final Map<UUID, Integer> lastRespawnSecond = new LinkedHashMap<UUID, Integer>();
    /** The body waiting out its respawn, kept so the headless path and a lost connection lookup still find it. */
    private final Map<UUID, Player> respawnBodies = new LinkedHashMap<UUID, Player>();
    /** "PUNCH TO / DEPOSIT" labels above the team chests (and any ender chests) on the islands. */
    private final List<net.h2020.api.npc.Hologram> chestHolograms = new ArrayList<net.h2020.api.npc.Hologram>();

    /** Per-team upgrade levels bought so far (absent = 0). */
    private final Map<String, java.util.EnumMap<Upgrades, Integer>> upgradeLevels =
            new LinkedHashMap<String, java.util.EnumMap<Upgrades, Integer>>();

    /** Per-team shared chests: the inventory a team's chest block opens. */
    private final Map<String, net.minestom.server.inventory.Inventory> teamChests =
            new LinkedHashMap<String, net.minestom.server.inventory.Inventory>();

    /** Per-player tool tiers: index 0 = pickaxe tier, 1 = axe tier (0 = none, 1..4 = the ToolTiers entry). */
    private final Map<UUID, int[]> toolTiers = new LinkedHashMap<UUID, int[]>();
    /** Per-player permanent armour tier: 0 leather, 1 chainmail, 2 iron, 3 diamond. */
    private final Map<UUID, Integer> armorTiers = new LinkedHashMap<UUID, Integer>();
    /** Players who own permanent shears. */
    private final java.util.Set<UUID> shearsOwned = new java.util.LinkedHashSet<UUID>();

    /** Per-team enemies currently inside that team's base, for the "fires on entry" rule. */
    private final Map<String, java.util.Set<UUID>> intruders = new LinkedHashMap<String, java.util.Set<UUID>>();
    /** Per-player tick until which traps ignore them (Magic Milk, 30 s). */
    private final Map<UUID, Integer> trapImmuneUntil = new LinkedHashMap<UUID, Integer>();
    /** Per-team tick of the last trap that fired (5 s cooldown). */
    private final Map<String, Integer> lastTrapTick = new LinkedHashMap<String, Integer>();

    /** Per-team trap queues, in the order they were bought. */
    private final Map<String, List<Traps>> trapQueues = new LinkedHashMap<String, List<Traps>>();

    private State state = State.WAITING;
    /** Optional hook run once a second, for the sidebar. */
    private Runnable secondHook;
    private int countdown;
    private Task task;
    private int ticks;
    /** Playing tick when forceStart ran, for the event timeline. */
    private long playStartTick = -1;
    private int nextEvent;
    private long endAt = -1;
    private boolean finished;
    private String champion;

    public BedwarsGame(Arena arena) {
        this.arena = arena;
        this.speed = GeneratorSpeed.parse(arena.map().generatorSpeed());
        buildTeamsAndForges();
        buildMidGenerators();
        spawnNpcs();
        labelChests();
        this.dragons = new Dragons(this);
        Games.register(arena.instance(), this);
    }

    private void buildMidGenerators() {
        boolean big = teams.size() <= 4;
        for (double[] p : arena.map().pointsOf("gen.diamond")) {
            MidGenerator g = new MidGenerator(MidGenerator.Kind.DIAMOND, new Pos(p[0], p[1], p[2]), big);
            g.attach(arena.instance());
            midGenerators.add(g);
        }
        for (double[] p : arena.map().pointsOf("gen.emerald")) {
            MidGenerator g = new MidGenerator(MidGenerator.Kind.EMERALD, new Pos(p[0], p[1], p[2]), big);
            g.attach(arena.instance());
            midGenerators.add(g);
        }
    }

    /** Two grey hologram lines over every team chest / ender chest on each island, "PUNCH TO" over "DEPOSIT". */
    private void labelChests() {
        Set<String> seen = new LinkedHashSet<String>();
        for (String team : teams.keySet()) {
            Pos c = beds.get(team);
            if (c == null) c = teamSpawn(team);
            if (c == null) continue;
            int cx = (int) Math.floor(c.x()), cy = (int) Math.floor(c.y()), cz = (int) Math.floor(c.z());
            for (int y = cy - 6; y <= cy + 6; y++) {
                for (int x = cx - 14; x <= cx + 14; x++) {
                    for (int z = cz - 14; z <= cz + 14; z++) {
                        if (!arena.instance().isChunkLoaded(x >> 4, z >> 4)) continue;
                        String name = arena.instance().getBlock(x, y, z).name();
                        if (!"minecraft:chest".equals(name) && !"minecraft:ender_chest".equals(name)) continue;
                        String key = key(x, y, z);
                        if (!seen.add(key)) continue;
                        net.h2020.api.npc.Hologram holo = new net.h2020.api.npc.Hologram(arena.instance(),
                                new Pos(x + 0.5, y + 1.55, z + 0.5),
                                List.of("\u00a77PUNCH TO", "\u00a77DEPOSIT"));
                        chestHolograms.add(holo);
                    }
                }
            }
        }
    }

    /** Show the chest labels and generator displays to a player (called on join). */
    public void showHologramsTo(Player p) {
        if (p == null) return;
        for (net.h2020.api.npc.Hologram h : chestHolograms) h.show(p);
        for (MidGenerator g : midGenerators) g.show(p);
    }

    public int chestLabelCount() { return chestHolograms.size(); }

    /** Total hologram lines standing in the arena (2 per chest label, 3 per mid generator). */
    public int hologramLineCount() {
        int n = 0;
        for (net.h2020.api.npc.Hologram h : chestHolograms) n += h.lines().size();
        for (MidGenerator g : midGenerators) n += g.holoLines().size();
        return n;
    }

    private void removeHolograms() {
        for (net.h2020.api.npc.Hologram h : chestHolograms) h.remove();
        chestHolograms.clear();
        for (MidGenerator g : midGenerators) g.removeHologram();
    }

    public List<MidGenerator> midGenerators() { return midGenerators; }
    public int dragonCount() { return dragons.count(); }
    public void clearDragons() { dragons.clear(); }

    public void setModeId(String id) { this.modeId = id; }
    public String modeId() { return modeId; }
    /** True for Solo and Duel (global chat); false for Doubles/3s/4s (team chat). */
    public boolean soloMode() {
        return modeId == null || modeId.contains("eight_one") || modeId.contains("duel");
    }

    public int[] stats(UUID player) {
        return stats.computeIfAbsent(player, k -> new int[4]);
    }

    public void creditBed(UUID player) {
        stats(player)[BEDS_BROKEN]++;
        Profiles.Profile pr = Profiles.get(player);
        pr.bwBedsBroken++;
        pr.bwCoins += 20;
        pr.addBedwarsExp(15);
        Profiles.save();
    }

    /** Remember who last hit a victim (10 s combat tag). */
    public void recordDamage(Player victim, Entity attacker) {
        if (victim == null || !(attacker instanceof Player a)) return;
        if (state != State.PLAYING) return;
        String vt = teamOf(victim.getUuid()), at = teamOf(a.getUuid());
        if (vt == null || at == null || vt.equals(at)) return;
        lastAttacker.put(victim.getUuid(), a.getUuid());
        lastAttackerTick.put(victim.getUuid(), ticks);
    }

    public UUID recentAttacker(UUID victim) {
        Integer at = lastAttackerTick.get(victim);
        if (at == null || ticks - at > 10 * 20) return null;
        UUID id = lastAttacker.get(victim);
        if (id == null) return null;
        String vt = teamOf(victim), kt = teamOf(id);
        if (vt != null && vt.equals(kt)) return null;
        return id;
    }

    /** A player died: credit the killer, count the death, broadcast the line, then apply respawn/out. */
    public boolean handleDeath(Player victim) {
        UUID id = victim.getUuid();
        String team = teamOf(id);
        if (team == null) return false;
        boolean finalKill = !bedsAlive.contains(team);
        UUID killerId = recentAttacker(id);
        String killerName = null;
        if (killerId != null) {
            Player killer = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(killerId);
            killerName = killer == null ? "unknown" : killer.getUsername();
        }
        boolean voidDeath = victim.getPosition().y() < 0;
        String line = killerId == null ? null : Cosmetics.killMessage(killerId, victim.getUsername(), killerName,
                finalKill, voidDeath);
        if (line == null) {
            line = victim.getUsername() + "\u00a77 ";
            if (killerId != null) {
                line += voidDeath ? "was knocked into the void by " + killerName + "\u00a77."
                        : "was killed by " + killerName + "\u00a77.";
            } else if (voidDeath) {
                line += "fell into the void.";
            } else {
                line += "died.";
            }
            if (finalKill) line += " \u00a7b\u00a7lFINAL KILL!";
        }
        broadcast(line);
        stats(id)[DEATHS]++;
        if (killerId != null) {
            int[] ks = stats(killerId);
            if (finalKill) ks[FINAL_KILLS]++; else ks[KILLS]++;
            Player killer = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(killerId);
            if (killer != null && !killer.getUuid().equals(id)) transferResources(victim, killer);
            Profiles.Profile kp = Profiles.get(killerId);
            if (finalKill) { kp.bwFinalKills++; kp.bwCoins += 20; kp.addBedwarsExp(10); }
            else { kp.bwKills++; kp.bwCoins += 10; kp.addBedwarsExp(5); }
            kp.addNetworkExp(finalKill ? 50 : 15);
            Cosmetics.killEffect(killerId, arena.instance(), victim.getPosition(), finalKill);
        }
        // permanent tools go down a tier on death (never below the first tier once bought), like Bukkit
        int[] tiers = toolTiers.get(id);
        if (tiers != null) {
            if (tiers[0] > 1) tiers[0]--;
            if (tiers[1] > 1) tiers[1]--;
        }
        victim.closeInventory();
        victim.getInventory().clear();
        victim.clearEffects();
        lastAttacker.remove(id);
        lastAttackerTick.remove(id);
        boolean respawn = playerDied(id);
        if (respawn) { beginRespawn(id); respawnBodies.put(id, victim); }
        else { respawnAt.remove(id); lastRespawnSecond.remove(id); respawnBodies.remove(id); }
        Profiles.save();
        return respawn;
    }

    /** Move the victim's iron/gold/diamond/emerald to the killer, with the Bukkit resource-returned line. */
    private void transferResources(Player from, Player to) {
        net.minestom.server.item.Material[] mats = {net.minestom.server.item.Material.IRON_INGOT,
                net.minestom.server.item.Material.GOLD_INGOT, net.minestom.server.item.Material.DIAMOND,
                net.minestom.server.item.Material.EMERALD};
        String[] names = {"Iron", "Gold", "Diamond", "Emerald"};
        String[] cols = {"\u00a7f", "\u00a76", "\u00a7b", "\u00a72"};
        int[] amounts = new int[4];
        for (net.minestom.server.item.ItemStack s : from.getInventory().getItemStacks()) {
            if (s == null || s.isAir()) continue;
            for (int i = 0; i < 4; i++) if (s.material() == mats[i]) amounts[i] += s.amount();
        }
        for (int i = 0; i < 4; i++) {
            if (amounts[i] <= 0) continue;
            to.getInventory().addItemStack(net.minestom.server.item.ItemStack.of(mats[i], amounts[i]));
            String n = names[i] + (i >= 2 && amounts[i] > 1 ? "s" : "");
            to.sendMessage(net.kyori.adventure.text.Component.text("\u00a77Returned " + cols[i] + "x"
                    + amounts[i] + " " + n + "\u00a77."));
        }
    }

    private void beginRespawn(UUID id) {
        respawnAt.put(id, ticks + BedwarsSettings.get().efRespawnSeconds() * 20);
        lastRespawnSecond.put(id, BedwarsSettings.get().efRespawnSeconds());
    }

    /** True while this player is waiting out their respawn delay. */
    public boolean respawning(UUID id) { return respawnAt.containsKey(id); }

    /** Whole seconds left on a player's respawn timer (0 when not respawning). */
    public int respawnSecondsLeft(UUID id) {
        Integer at = respawnAt.get(id);
        if (at == null) return 0;
        return Math.max(0, (int) Math.ceil((at - ticks) / 20.0));
    }

    public Map<UUID, Integer> respawningPlayers() { return new LinkedHashMap<UUID, Integer>(respawnAt); }

    /** Countdown titles and the actual respawn; called every playing tick. */
    private void tickRespawns() {
        for (Map.Entry<UUID, Integer> e : new ArrayList<Map.Entry<UUID, Integer>>(respawnAt.entrySet())) {
            UUID id = e.getKey();
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p == null) p = respawnBodies.get(id);
            if (p == null) continue;
            int at = e.getValue();
            int secs = Math.max(0, (int) Math.ceil((at - ticks) / 20.0));
            Integer last = lastRespawnSecond.get(id);
            if (last == null || last != secs) {
                lastRespawnSecond.put(id, secs);
                String[] title = Titles.death(secs);
                Titles.show(p, title[0], title[1], 0, 30, 0);
            }
            if (ticks >= at) respawnPlayer(p, id);
        }
    }

    /** Bring a respawning player back on their team spawn with a fresh kit and the RESPAWNED! title. */
    public boolean respawnPlayer(Player p, UUID id) {
        respawnAt.remove(id);
        lastRespawnSecond.remove(id);
        respawnBodies.remove(id);
        String team = teamOf(id);
        if (team == null || !bedsAlive.contains(team)) {
            if (team != null) {
                out.add(id);
                teams.get(team).remove(id);
                if (teams.get(team).isEmpty()) eliminated.add(team);
            }
            if (p != null) {
                p.setInvisible(false);
                p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
                p.setAllowFlying(false);
                p.setFlying(false);
                String[] title = Titles.spectator();
                Titles.show(p, title[0], title[1], 0, 60, 20);
            }
            checkWin();
            return false;
        }
        if (p == null) return true;
        p.closeInventory();
        p.getInventory().clear();
        p.setInvisible(false);
        p.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
        p.setAllowFlying(false);
        p.setFlying(false);
        p.setHealth(20f);
        p.setFood(20);
        for (net.minestom.server.potion.TimedPotion eff : new ArrayList<>(p.getActiveEffects()))
            p.removeEffect(eff.potion().effect());
        Pos spawn = teamSpawn(team);
        if (spawn != null) {
            if (p.getInstance() != arena.instance()) p.setInstance(arena.instance(), spawn);
            else p.teleport(spawn);
        }
        BedwarsKits.apply(this, team, id, p.getInventory());
        net.minestom.server.potion.Potion haste = hastePotion(upgradeLevel(team, Upgrades.HASTE));
        if (haste != null) p.addEffect(haste);
        String[] title = Titles.respawned();
        Titles.show(p, title[0], title[1], 0, 30, 10);
        p.sendMessage(net.kyori.adventure.text.Component.text("\u00a7aYou have respawned!"));
        return true;
    }

    /** The map's spectator point (or 20 blocks over mid), grounded by a small glass perch if needed. */
    public Pos spectatorSpawn() {
        double[] s = arena.map().point("spectator");
        if (s != null) return new Pos(s[0], s[1], s[2], s.length > 3 ? (float) s[3] : 0f, 0f);
        Pos mid = midPoint();
        return new Pos(mid.x(), mid.y() + 20, mid.z());
    }

    /** Respawning look: hidden, flying, no items, at the spectator point (Bukkit makeGhost). */
    public void enterGhost(Player p) {
        if (p == null) return;
        p.closeInventory();
        p.getInventory().clear();
        p.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE);
        p.setAllowFlying(true);
        p.setFlying(true);
        p.setInvisible(true);
        p.setHealth(20f);
        p.setFood(20);
        p.teleport(spectatorSpawn());
        if (respawning(p.getUuid())) {
            String[] title = Titles.death(respawnSecondsLeft(p.getUuid()));
            Titles.show(p, title[0], title[1], 0, 30, 0);
        }
    }

    /** Spawn the shopkeeper villagers at each team's shop and upgrades points. */
    private void spawnNpcs() {
        for (String team : teams.keySet()) {
            spawnNpc(team, "shop", NpcKind.ITEM_SHOP, "Item Shop");
            spawnNpc(team, "upgrades", NpcKind.UPGRADES, "Team Upgrades");
        }
    }

    private void spawnNpc(String team, String pointKey, NpcKind kind, String label) {
        double[] p = arena.map().point("team." + team + "." + pointKey);
        if (p == null) return;
        net.minestom.server.entity.EntityType type = kind == NpcKind.ITEM_SHOP
                ? Cosmetics.shopkeeperType(teams.get(team))
                : net.minestom.server.entity.EntityType.VILLAGER;
        Entity npc = new Entity(type);
        npc.setNoGravity(true);
        npc.setHasPhysics(false);
        npc.setCustomName(net.kyori.adventure.text.Component.text(label));
        npc.setCustomNameVisible(true);
        npc.setInstance(arena.instance(), new Pos(p[0], p[1], p[2], (float) p[3], 0f));
        npcs.put(npc, new NpcInfo(kind, team));
    }

    /** What a clicked entity is, or null when it is not one of this game's NPCs. */
    public NpcInfo npcInfo(Entity entity) { return entity == null ? null : npcs.get(entity); }

    public Entity npcFor(String team, NpcKind kind) {
        for (Map.Entry<Entity, NpcInfo> e : npcs.entrySet())
            if (e.getValue().team().equals(team) && e.getValue().kind() == kind) return e.getKey();
        return null;
    }

    /** Re-spawn the shopkeepers so the selected shopkeeper skins are picked up. */
    public void refreshNpcs() { removeNpcs(); spawnNpcs(); }

    public int npcCount() { return npcs.size(); }

    public void removeNpcs() {
        for (Entity e : npcs.keySet()) if (!e.isRemoved()) e.remove();
        npcs.clear();
    }
    public Pos midPoint() {
        double[] m = arena.map().point("mid");
        return m == null ? arena.defaultSpawn() : new Pos(m[0], m[1], m[2]);
    }

    /** One team per colour the map declares, and one forge per team. */
    private void buildTeamsAndForges() {
        Set<String> colours = new LinkedHashSet<String>();
        for (String key : arena.map().points().keySet()) {
            if (key.startsWith("team.") && key.indexOf('.') > 0) colours.add(key.split("\\.")[1]);
        }
        for (String team : colours) {
            teams.put(team, new ArrayList<UUID>());
            java.util.List<double[]> bedPts = arena.map().pointsOf("team." + team + ".bed");
            if (bedPts.isEmpty()) {
                double[] bed = arena.map().point("team." + team + ".bed");
                if (bed != null) bedPts = java.util.List.<double[]>of(bed);
            }
            if (!bedPts.isEmpty()) {
                double[] bed = bedPts.get(0);
                beds.put(team, new Pos(bed[0], bed[1], bed[2]));
                java.util.List<Pos> positions = new ArrayList<Pos>();
                for (double[] b : bedPts) {
                    Pos bp = new Pos(b[0], b[1], b[2]);
                    positions.add(bp);
                    bedBlocks.put(key((int) Math.floor(bp.x()), (int) Math.floor(bp.y()), (int) Math.floor(bp.z())), team);
                }
                bedPositions.put(team, positions);
                bedsAlive.add(team);
            }
            double[] g = arena.map().point("team." + team + ".generator");
            if (g == null) {
                double[] spawn = arena.map().point("team." + team + ".spawn");
                if (spawn == null) continue;
                g = new double[]{spawn[0] + 3, spawn[1], spawn[2] + 3, 0};
            }
            forges.add(new TeamForge(arena.instance(), team, new Pos(g[0], g[1], g[2]), speed, false));
        }
    }

    public Arena arena() { return arena; }
    public GeneratorSpeed speed() { return speed; }
    public List<TeamForge> forges() { return forges; }
    public Map<String, List<UUID>> teams() { return teams; }
    public State state() { return state; }
    public int countdown() { return countdown; }
    public int ticks() { return ticks; }

    private static String key(int x, int y, int z) { return x + "," + y + "," + z; }

    /** The team whose bed is at this block (foot or head), or null. */
    public String bedOwnerAt(int x, int y, int z) {
        return bedBlocks.get(key(x, y, z));
    }

    /**
     * A bed was destroyed. Returns the team that lost it, or null when that block was not a bed (or its bed was
     * already gone). A team whose bed is gone can no longer respawn: {@link #eliminated} takes the team out once its
     * last player is off the field.
     */
    public String breakBed(String team) {
        if (team == null || !bedsAlive.remove(team)) return null;
        clearBedBlocks(team);
        String[] title = Titles.bedDestroyed();
        for (UUID id : teams.getOrDefault(team, java.util.Collections.<UUID>emptyList())) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p != null) Titles.show(p, title[0], title[1], 0, 60, 20);
        }
        if (teams.getOrDefault(team, java.util.Collections.emptyList()).isEmpty()) eliminated.add(team);
        checkWin();
        return team;
    }

    /** Remove both halves of a team's bed from the world. */
    private void clearBedBlocks(String team) {
        List<Pos> positions = bedPositions.get(team);
        if (positions == null) return;
        for (Pos p : positions)
            arena.instance().setBlock((int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()),
                    net.minestom.server.instance.block.Block.AIR);
    }

    /** Teams still in the game. */
    public java.util.Set<String> aliveTeams() {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        for (String t : teams.keySet()) if (!eliminated.contains(t)) out.add(t);
        return out;
    }

    public boolean hasBed(String team) { return bedsAlive.contains(team); }
    public int bedsTotal() { return beds.size(); }
    public int bedsAlive() { return bedsAlive.size(); }
    public boolean eliminated(String team) { return eliminated.contains(team); }

    /** The team's shared chest inventory, created on first use. */
    public net.minestom.server.inventory.Inventory teamChest(String team) {
        return teamChests.computeIfAbsent(team, k -> new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW,
                net.kyori.adventure.text.Component.text(k + " Team Chest")));
    }

    /** Which team's island a block position is on, or null when it is on none. */
    public String teamAtBlock(int x, int y, int z) {
        Pos at = new Pos(x, y, z);
        for (String t : teams.keySet()) if (inBase(t, at)) return t;
        return null;
    }

    /** The team a player is on, or null. */
    public String teamOf(UUID player) {
        for (Map.Entry<String, List<UUID>> e : teams.entrySet())
            if (e.getValue().contains(player)) return e.getKey();
        return null;
    }

    /** Can this player come back after dying? Only while their team still has its bed. */
    public boolean canRespawn(UUID player) {
        String team = teamOf(player);
        return team != null && bedsAlive.contains(team);
    }

    /** A player's tool tier (0 = none, 1..4 the ToolTiers entry) for pickaxe (true) or axe. */
    public int toolTier(UUID player, boolean pickaxe) {
        int[] t = toolTiers.get(player);
        return t == null ? 0 : t[pickaxe ? 0 : 1];
    }

    /**
     * Buy the next tier of a tool for a player (the in-game pickaxe/axe upgrades).
     *
     * @return the new tier (1-based), or -1 when that tool is already at its top tier
     */
    public int buyTool(UUID player, boolean pickaxe) {
        int[] t = toolTiers.computeIfAbsent(player, k -> new int[2]);
        int i = pickaxe ? 0 : 1;
        int max = pickaxe ? ToolTiers.PICKAXES.length : ToolTiers.AXES.length;
        if (t[i] >= max) return -1;
        t[i]++;
        return t[i];
    }

    /** The tool a player's tier gives them, or null when they have none. */
    public ToolTiers.Tier tool(UUID player, boolean pickaxe) {
        int tier = toolTier(player, pickaxe);
        if (tier <= 0) return null;
        return (pickaxe ? ToolTiers.PICKAXES : ToolTiers.AXES)[Math.min(tier, pickaxe
                ? ToolTiers.PICKAXES.length : ToolTiers.AXES.length) - 1];
    }

    /** A player's permanent armour tier: 0 leather, 1 chainmail, 2 iron, 3 diamond. */
    public int armorTier(UUID player) {
        Integer t = armorTiers.get(player);
        return t == null ? 0 : t;
    }

    /** Buy the next permanent armour tier; returns the new tier, or -1 when already at diamond. */
    public int buyArmor(UUID player) {
        int cur = armorTier(player);
        if (cur >= 3) return -1;
        armorTiers.put(player, cur + 1);
        return cur + 1;
    }

    /** True when the player owns the permanent shears. */
    public boolean ownsShears(UUID player) { return shearsOwned.contains(player); }

    /** Buy permanent shears; returns false when already owned. */
    public boolean buyShears(UUID player) {
        if (shearsOwned.contains(player)) return false;
        shearsOwned.add(player);
        return true;
    }

    /** How many tiers of an upgrade a team has, 0 when none. */
    public int upgradeLevel(String team, Upgrades upgrade) {
        java.util.EnumMap<Upgrades, Integer> m = upgradeLevels.get(team);
        return m == null ? 0 : m.getOrDefault(upgrade, 0);
    }

    /** The diamond price of a team's next tier of an upgrade, or -1 when it is already at maximum. */
    public int nextUpgradeCost(String team, Upgrades upgrade, boolean big) {
        int cur = upgradeLevel(team, upgrade);
        return cur >= upgrade.maxLevel() ? -1 : upgrade.cost(cur + 1, big);
    }

    /**
     * Buy the next tier of a team upgrade.
     *
     * <p>Only the level changes here - paying, the 3s/4s price difference and what the tier does in the world are
     * the caller's; a Forge tier also raises that team's forge, which is what its multiplier reads.
     *
     * @return the new level, or -1 when the upgrade was already at its maximum
     */
    public int buyUpgrade(String team, Upgrades upgrade) {
        if (!teams.containsKey(team)) return -1;
        int cur = upgradeLevel(team, upgrade);
        if (cur >= upgrade.maxLevel()) return -1;
        int level = cur + 1;
        upgradeLevels.computeIfAbsent(team, k -> new java.util.EnumMap<Upgrades, Integer>(Upgrades.class))
                .put(upgrade, level);
        if (upgrade == Upgrades.FORGE)
            for (TeamForge f : forges) if (f.team().equals(team)) f.setLevel(level);
        return level;
    }

    /** The trap queued in a given slot (0-based), or null. */
    public Traps trapAt(String team, int index) {
        java.util.List<Traps> q = trapQueues.get(team);
        return q == null || index < 0 || index >= q.size() ? null : q.get(index);
    }

    /** Apply a purchased upgrade to the team immediately and announce it, like Bukkit BedwarsGame.onUpgrade. */
    public void onUpgrade(String team, Upgrades upgrade, Player buyer) {
        int level = upgradeLevel(team, upgrade);
        if (upgrade == Upgrades.FORGE)
            for (TeamForge f : forges) if (f.team().equals(team)) f.setLevel(level);
        for (UUID id : teams.getOrDefault(team, java.util.Collections.<UUID>emptyList())) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p == null) continue;
            normalizeInventory(p);
            applyTeamEffects(p);
        }
        if (buyer != null)
            broadcastTeam(team, "\u00a7a" + buyer.getUsername() + " purchased \u00a76"
                    + upgrade.purchaseName(level));
    }

    public void broadcastTeam(String team, String msg) {
        for (UUID id : teams.getOrDefault(team, java.util.Collections.<UUID>emptyList())) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p != null) p.sendMessage(net.kyori.adventure.text.Component.text(msg));
        }
    }

    /** Keeps the inventory Hypixel-consistent: wooden sword fallback, sharpness on swords/axes, armor. */
    public void normalizeInventory(Player p) {
        if (p == null) return;
        String team = teamOf(p.getUuid());
        if (team == null || isOut(p.getUuid())) return;
        int sharp = upgradeLevel(team, Upgrades.SHARPNESS);
        net.minestom.server.inventory.PlayerInventory inv = p.getInventory();
        boolean anySword = false, betterSword = false;
        int woodSlot = -1;
        net.minestom.server.item.ItemStack[] stacks = inv.getItemStacks();
        for (int i = 0; i < stacks.length; i++) {
            net.minestom.server.item.ItemStack s = stacks[i];
            if (s == null || s.isAir()) continue;
            net.minestom.server.item.Material m = s.material();
            boolean sword = isSword(m);
            if (sword) {
                anySword = true;
                if (m == net.minestom.server.item.Material.WOODEN_SWORD) woodSlot = i;
                else betterSword = true;
            }
            if (sharp > 0 && (sword || isAxe(m))) {
                net.minestom.server.item.component.EnchantmentList cur =
                        s.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
                int have = cur == null ? 0 : cur.level(net.minestom.server.item.enchant.Enchantment.SHARPNESS);
                if (have < sharp) {
                    int level = sharp;
                    net.minestom.server.item.ItemStack out = s.with(
                            net.minestom.server.component.DataComponents.ENCHANTMENTS,
                            (cur == null ? net.minestom.server.item.component.EnchantmentList.EMPTY : cur)
                                    .with(net.minestom.server.item.enchant.Enchantment.SHARPNESS, level));
                    inv.setItemStack(i, out);
                }
            }
        }
        if (!anySword) {
            inv.addItemStack(Shop.sword(net.minestom.server.item.Material.WOODEN_SWORD, sharp));
        } else if (betterSword && woodSlot >= 0) {
            inv.setItemStack(woodSlot, net.minestom.server.item.ItemStack.AIR);
        }
        BedwarsKits.applyArmor(this, team, p.getUuid(), inv);
    }

    /** Refresh a player's Maniac Miner Haste to the team's current tier. */
    public void applyTeamEffects(Player p) {
        if (p == null) return;
        String team = teamOf(p.getUuid());
        if (team == null || isOut(p.getUuid())) return;
        int level = upgradeLevel(team, Upgrades.HASTE);
        if (level <= 0) return;
        for (net.minestom.server.potion.TimedPotion eff : new ArrayList<>(p.getActiveEffects())) {
            if (eff.potion().effect() == net.minestom.server.potion.PotionEffect.HASTE
                    && eff.potion().amplifier() == Math.min(level, 2) - 1
                    && eff.potion().duration() == net.minestom.server.potion.Potion.INFINITE_DURATION) return;
        }
        p.addEffect(hastePotion(level));
    }

    private static boolean isSword(net.minestom.server.item.Material m) {
        return m == net.minestom.server.item.Material.WOODEN_SWORD
                || m == net.minestom.server.item.Material.STONE_SWORD
                || m == net.minestom.server.item.Material.IRON_SWORD
                || m == net.minestom.server.item.Material.DIAMOND_SWORD
                || m == net.minestom.server.item.Material.GOLDEN_SWORD;
    }

    private static boolean isAxe(net.minestom.server.item.Material m) {
        return m.name().endsWith("_axe");
    }

    /** Maniac Miner's Haste: tier 1 = Haste I, tier 2 = Haste II, permanent. Null at level 0. */
    static net.minestom.server.potion.Potion hastePotion(int level) {
        if (level <= 0) return null;
        return new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.HASTE,
                Math.min(level, 2) - 1, net.minestom.server.potion.Potion.INFINITE_DURATION);
    }

    /**
     * Traps fire on entry, not while standing inside: an enemy crossing into a base with a trap queued triggers
     * the first one, at most once every 5 seconds. Each trap applies its effect and tells the owners.
     */
    private void checkTraps() {
        for (String team : teams.keySet()) {
            java.util.Set<UUID> inside = new java.util.LinkedHashSet<UUID>();
            java.util.Set<UUID> was = intruders.getOrDefault(team, java.util.Collections.<UUID>emptySet());
            for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
                if (e.getKey().equals(team)) continue;
                for (UUID id : e.getValue()) {
                    Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                    if (p == null) continue;
                    if (!inBase(team, p.getPosition())) continue;
                    inside.add(id);
                    if (trapImmune(id)) continue;
                    if (!trapFires(was.contains(id), queuedTraps(team),
                            ticks - lastTrapTick.getOrDefault(team, -1000))) continue;
                    Traps trap = popTrap(team);
                    lastTrapTick.put(team, ticks);
                    triggerTrap(team, trap, p);
                }
            }
            intruders.put(team, inside);
        }
    }

    /** Magic Milk: traps ignore this player for the given number of ticks. */
    public void giveTrapImmunity(UUID player, int ticks) {
        trapImmuneUntil.put(player, ticks + ticks());
    }

    public boolean trapImmune(UUID player) {
        Integer until = trapImmuneUntil.get(player);
        return until != null && ticks < until;
    }

    /** The entry rule: the enemy was not already inside, a trap is queued, and the 5 s cooldown has passed. */
    static boolean trapFires(boolean wasInside, int queued, int ticksSinceLast) {
        return !wasInside && queued > 0 && ticksSinceLast >= 100;
    }

    private void triggerTrap(String team, Traps trap, Player intruder) {
        switch (trap) {
            case IT_IS_A_TRAP -> {
                intruder.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.BLINDNESS, 0, 160));
                intruder.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.SLOWNESS, 0, 160));
            }
            case MINER_FATIGUE -> intruder.addEffect(new net.minestom.server.potion.Potion(
                    net.minestom.server.potion.PotionEffect.MINING_FATIGUE, 0, 200));
            case ALARM -> intruder.removeEffect(net.minestom.server.potion.PotionEffect.INVISIBILITY);
            case COUNTER_OFFENSIVE -> {
                for (UUID id : teams.getOrDefault(team, java.util.Collections.emptyList())) {
                    Player m = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                    if (m == null || !inBase(team, m.getPosition())) continue;
                    m.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.SPEED, 0, 300));
                    m.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.JUMP_BOOST, 1, 300));
                }
            }
        }
        for (UUID id : teams.getOrDefault(team, java.util.Collections.emptyList())) {
            Player m = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (m != null) m.sendMessage(net.kyori.adventure.text.Component.text(
                    "TRAP TRIGGERED! Your " + trap.displayName + " has been triggered!"));
        }
    }

    public int queuedTraps(String team) {
        List<Traps> q = trapQueues.get(team);
        return q == null ? 0 : q.size();
    }

    /** The diamond price of the next trap for a team (1, 2, then 4 depending on how many are queued). */
    public int trapCost(String team) { return Traps.cost(queuedTraps(team)); }

    /**
     * Queue a trap for a team.
     *
     * @return false when the team does not exist or already has {@link Traps#MAX_QUEUE} queued
     */
    public boolean queueTrap(String team, Traps trap) {
        if (!teams.containsKey(team) || trap == null) return false;
        List<Traps> q = trapQueues.computeIfAbsent(team, k -> new ArrayList<Traps>());
        if (q.size() >= Traps.MAX_QUEUE) return false;
        q.add(trap);
        return true;
    }

    /** Take the next queued trap off the team's queue (the first one they bought), or null. */
    public Traps popTrap(String team) {
        List<Traps> q = trapQueues.get(team);
        return q == null || q.isEmpty() ? null : q.remove(0);
    }

    /**
     * A player died.
     *
     * <p>With a bed they respawn and nothing changes here. Without one they are out for good: taken off the team, and
     * the team is eliminated when its last player is gone - the same rule {@link #leave(UUID)} applies.
     *
     * @return true when the player can respawn, false when they are out
     */
    public boolean playerDied(UUID player) {
        String team = teamOf(player);
        if (team == null) return false;
        if (bedsAlive.contains(team)) return true;
        out.add(player);
        teams.get(team).remove(player);
        if (teams.get(team).isEmpty()) eliminated.add(team);
        checkWin();
        return false;
    }

    public boolean isOut(UUID player) { return out.contains(player); }

    /** The winning team when exactly one is left, or null while the game is still on. */
    public String winner() {
        if (champion != null) return champion;
        if (state == State.ENDING) return null;
        java.util.Set<String> alive = aliveTeams();
        return alive.size() == 1 ? alive.iterator().next() : null;
    }

    /** The team with the fewest players, first in map order on a tie. */
    public String nextTeam() {
        String best = null;
        int fewest = Integer.MAX_VALUE;
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            if (e.getKey().equals("spectator")) continue;
            int n = e.getValue().size();
            if (n < fewest) { fewest = n; best = e.getKey(); }
        }
        return best;
    }

    /** Put a player on the emptiest team. Returns the team, or null when there is no team to join. */
    public String join(UUID player) {
        String team = nextTeam();
        if (team == null) return null;
        teams.get(team).add(player);
        if (state == State.WAITING && totalPlayers() >= minPlayers()) beginCountdown();
        return team;
    }

    /** Put a player on a team and stand them on its spawn, facing the map's authored yaw. */
    public String join(Player player) {
        String team = join(player.getUuid());
        if (team == null) return null;
        Pos spawn = teamSpawn(team);
        if (spawn != null) player.setInstance(arena.instance(), spawn);
        refreshNpcs();
        showHologramsTo(player);
        return team;
    }

    /** The map's spawn for a team, or the arena default. */
    /** The team's bed position, or null. */
    public Pos bedPos(String team) { return beds.get(team); }

    /** True when a point is inside a team's base: within the 12-block island radius of its bed (or spawn), 10 up/down. */
    public boolean inBase(String team, Pos l) {
        Pos c = beds.get(team);
        if (c == null) c = teamSpawn(team);
        if (c == null) return false;
        double dx = l.x() - c.x(), dz = l.z() - c.z();
        int r = BedwarsSettings.get().islandRadius;
        return dx * dx + dz * dz <= r * r && Math.abs(l.y() - c.y()) <= 10;
    }

    /** Heal Pool: a team with the upgrade regenerates while inside its base. Called once a second. */
    private void healPools() {
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            if (upgradeLevel(e.getKey(), Upgrades.HEAL_POOL) <= 0) continue;
            for (UUID id : e.getValue()) {
                Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (p != null && inBase(e.getKey(), p.getPosition()))
                    p.addEffect(new net.minestom.server.potion.Potion(
                            net.minestom.server.potion.PotionEffect.REGENERATION, 0, 60));
            }
        }
    }

    public Pos teamSpawn(String team) {
        double[] p = arena.map().point("team." + team + ".spawn");
        if (p == null) return arena.defaultSpawn();
        return new Pos(p[0], p[1], p[2], (float) p[3], 0f);
    }

    /**
     * Take a player off the field.
     *
     * <p>If that was the last player of a team whose bed is already gone, the team is out - the same rule that runs
     * when a bed breaks. Without the check here, the last player of a bedless team could leave and the team would
     * still count as alive, so a game could never reach a winner.
     */
    public void leave(UUID player) {
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            if (!e.getValue().remove(player)) continue;
            if (e.getValue().isEmpty() && !bedsAlive.contains(e.getKey())) eliminated.add(e.getKey());
        }
        checkWin();
    }

    public int totalPlayers() {
        int n = 0;
        for (List<UUID> list : teams.values()) n += list.size();
        return n;
    }

    private int eventTime(int i) { return (int) Math.round(EVENT_TIMES[i] * BedwarsSettings.get().efTimelineScale()); }

    /** True for 3v3v3v3 / 4v4v4v4 pricing (the maps with four teams or fewer). */
    public boolean bigMode() { return teams.size() <= 4; }

    /** Players needed before the countdown starts: the configured minimum or Hypixel's half-lobby rule. */
    public int minPlayers() {
        BedwarsSettings s = BedwarsSettings.get();
        int cap = maxPlayers();
        if (s.minPlayers > 0) return Math.min(s.minPlayers, cap);
        if (modeId != null) return Math.max(2, cap / 2);
        return MIN_PLAYERS;
    }

    /** The mode's player cap (or the map's team count when no mode is set). */
    public int maxPlayers() {
        if (modeId != null) {
            GameModes.Mode m = GameModes.byId(modeId);
            if (m != null) return m.maxPlayers();
        }
        return Math.max(1, teams.size());
    }

    private void beginCountdown() {
        BedwarsSettings s = BedwarsSettings.get();
        state = State.COUNTDOWN;
        int seconds = totalPlayers() >= maxPlayers() ? s.efFullCountdown() : s.efCountdown();
        countdown = Math.max(1, seconds) * 20;
        announceCountdown();
    }

    private void announceCountdown() {
        int secs = Math.max(0, (int) Math.ceil(countdown / 20.0));
        if (secs == 20 || secs == 15 || secs == 10 || secs <= 5) {
            String col = secs > 10 ? "\u00a7e" : secs > 5 ? "\u00a76" : "\u00a7c";
            broadcast("\u00a7eThe game starts in " + col + secs + "\u00a7e"
                    + (secs == 1 ? " second!" : " seconds!"));
            for (Player p : gamePlayers()) BedwarsSounds.play(p, BedwarsSounds.NOTE_STICKS);
        }
        if (secs == 10 || secs <= 5) {
            String col = secs == 10 ? "\u00a7a" : secs > 3 ? "\u00a7e" : "\u00a7c";
            for (Player p : gamePlayers()) Titles.show(p, col + secs, "", 0, 25, 5);
        }
    }

    /** Skip the countdown (used by /lattice start and by the headless test). */
    public void forceStart() {
        if (state == State.ENDING) return;
        state = State.PLAYING;
        countdown = 0;
        playStartTick = ticks;
        refreshNpcs();
        // the spawn kit goes in when the game begins
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            for (UUID id : e.getValue()) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(id);
                if (p != null) {
                    BedwarsKits.apply(this, e.getKey(), id, p.getInventory());
                    // Maniac Miner: permanent Haste, one level per tier
                    net.minestom.server.potion.Potion haste = hastePotion(upgradeLevel(e.getKey(), Upgrades.HASTE));
                    if (haste != null) p.addEffect(haste);
                }
            }
        }
    }

    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager()
                .buildTask(this::tick)
                .repeat(TaskSchedule.tick(1))
                .schedule();
    }

    public void onSecond(Runnable r) { this.secondHook = r; }

    /** One server tick: advance the phase, then the forges and generators. */
    public void tick() {
        ticks++;
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        if (state == State.COUNTDOWN) {
            if (--countdown <= 0) forceStart();
            else if (countdown % 20 == 0) announceCountdown();
        }
        if (state == State.PLAYING) {
            for (TeamForge f : forges) f.tick();
            checkTraps();
            tickRespawns();
            dragons.tick();
            if (ticks % 10 == 0) checkVoid();
            if (ticks % 20 == 0) {
                healPools();
                for (MidGenerator g : midGenerators) g.second(arena.instance());
                timeline();
            }
        } else if (state == State.ENDING) {
            dragons.tick();
            if (!finished && endAt > 0 && ticks >= endAt) finishOnce();
        }
    }

    private void checkVoid() {
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            for (UUID id : new ArrayList<UUID>(e.getValue())) {
                Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (p == null || p.getInstance() != arena.instance()) continue;
                if (p.getPosition().y() < 0) {
                    boolean respawn = handleDeath(p);
                    if (respawn) {
                        enterGhost(p);
                        String[] title = Titles.death(respawnSecondsLeft(id));
                        Titles.show(p, title[0], title[1], 0, 30, 0);
                    } else {
                        p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
                        String[] title = Titles.spectator();
                        Titles.show(p, title[0], title[1], 0, 60, 20);
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- event timeline

    /** Seconds since play started (0 until forceStart). */
    public long elapsedSeconds() {
        return playStartTick < 0 ? 0 : Math.max(0, (ticks - playStartTick) / 20);
    }

    public String nextEventName() {
        return nextEvent < EVENT_NAMES.length ? EVENT_NAMES[nextEvent] : "Game End";
    }

    public int nextEventSeconds() {
        if (state != State.PLAYING || nextEvent >= EVENT_TIMES.length) return 0;
        return (int) Math.max(0, eventTime(nextEvent) - elapsedSeconds());
    }

    public int nextEventIndex() { return nextEvent; }
    public boolean championIs(String team) { return champion != null && champion.equals(team); }

    private void timeline() {
        while (nextEvent < EVENT_TIMES.length && elapsedSeconds() >= eventTime(nextEvent)) {
            int ev = nextEvent++;
            switch (ev) {
                case 0 -> upgradeGenerators(MidGenerator.Kind.DIAMOND, 2);
                case 1 -> upgradeGenerators(MidGenerator.Kind.EMERALD, 2);
                case 2 -> upgradeGenerators(MidGenerator.Kind.DIAMOND, 3);
                case 3 -> upgradeGenerators(MidGenerator.Kind.EMERALD, 3);
                case 4 -> allBedsGone();
                case 5 -> suddenDeath();
                case 6 -> endGame(null);
                default -> { }
            }
        }
    }

    private static String roman(int n) {
        return n <= 1 ? "I" : n == 2 ? "II" : n == 3 ? "III" : String.valueOf(n);
    }

    private void upgradeGenerators(MidGenerator.Kind kind, int tier) {
        for (MidGenerator g : midGenerators) if (g.kind() == kind) g.setTier(tier);
        broadcast((kind == MidGenerator.Kind.DIAMOND ? "\u00a7bDiamond Generators" : "\u00a72Emerald Generators")
                + "\u00a7e have been upgraded to Tier \u00a7c" + roman(tier));
    }

    private void allBedsGone() {
        for (String team : teams.keySet()) {
            if (!bedsAlive.remove(team)) continue;
            clearBedBlocks(team);
        }
        broadcast("");
        broadcast("\u00a7c\u00a7lAll beds have been destroyed!");
        broadcast("");
    }

    private void suddenDeath() {
        broadcast("");
        broadcast("\u00a7c\u00a7lSUDDEN DEATH \u00a77- \u00a7fThe Ender Dragons have been unleashed!");
        for (String team : aliveTeams()) {
            int n = upgradeLevel(team, Upgrades.DRAGON_BUFF) > 0 ? 2 : 1;
            broadcast("\u00a7e" + team + " \u00a77- \u00a76+" + n + (n == 1 ? " Dragon" : " Dragons"));
        }
        broadcast("");
        dragons.spawnAll();
        for (Player p : gamePlayers()) p.sendMessage(net.kyori.adventure.text.Component.text(
                "\u00a7cSudden Death! The Ender Dragons have been unleashed!"));
    }

    private List<Player> gamePlayers() {
        List<Player> out = new ArrayList<Player>();
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getInstance() == arena.instance()) out.add(p);
        return out;
    }

    private void broadcast(String line) {
        for (Player p : gamePlayers())
            if (!Lobby.isBot(p)) p.sendMessage(net.kyori.adventure.text.Component.text(line));
    }

    private void checkWin() {
        if (state != State.PLAYING) return;
        java.util.Set<String> alive = aliveTeams();
        if (alive.size() <= 1) endGame(alive.isEmpty() ? null : alive.iterator().next());
    }

    private void endGame(String winnerTeam) {
        if (state == State.ENDING) return;
        champion = winnerTeam;
        state = State.ENDING;
        endAt = ticks + BedwarsSettings.get().efEndSeconds() * 20L;
        dragons.clear();
        GameModes.Mode mode = GameModes.byId(teams.size() <= 4 ? "bedwars_four_four" : "bedwars_eight_one");
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            boolean won = winnerTeam != null && winnerTeam.equals(teamOf(p.getUuid()));
            p.sendMessage(net.kyori.adventure.text.Component.text(won
                    ? "\u00a7a\u00a7lVICTORY!" : "\u00a7c\u00a7lGAME OVER!"));
            Titles.show(p, won ? "\u00a7a\u00a7lVICTORY!" : "\u00a7c\u00a7lGAME OVER!", "", 5, 80, 20);
            if (mode != null) LastMode.record(p, mode);
            if (won) {
                Profiles.Profile pr = Profiles.get(p);
                pr.bwWins++;
                pr.bwCoins += 100;
                pr.addBedwarsExp(Profiles.bedwarsWinExp(teams.size() > 4));
                pr.addNetworkExp(250);
                if (Math.random() < 0.15) pr.bwLootChests++;
                Cosmetics.victoryDance(p);
            }
        }
        Profiles.save();
    }

    /** Ten seconds after the end screen, send everyone back to the lobby. */
    private void finishOnce() {
        finished = true;
        removeNpcs();
        removeHolograms();
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            Lobby.send(p);
        }
    }

    // ---------------------------------------------------------------- build rules

    @Override
    public String placeDenial(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        if (state != State.PLAYING) return "\u00a7cYou can't place blocks right now!";
        String team = player == null ? null : teamOf(player.getUuid());
        if (team == null || isOut(player.getUuid())) return "\u00a7cSpectators can't place blocks!";
        int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
        if (arena.map().buildLimit() > 0 && y > arena.map().buildLimit())
            return "\u00a7cBuild height limit reached!";
        int floor = arena.map().buildFloor() >= 0 ? arena.map().buildFloor() : 0;
        if (y < floor) return "\u00a7cToo low to build here!";
        double[] min = arena.map().boundsMin(), max = arena.map().boundsMax();
        if (min != null && max != null) {
            if (x < Math.floor(min[0]) || x > Math.floor(max[0]) || z < Math.floor(min[2])
                    || z > Math.floor(max[2]) || y < Math.max(0, (int) Math.floor(min[1])))
                return "\u00a7cYou can't place blocks there!";
        }
        double cx = x + 0.5, cz = z + 0.5;
        for (double[] p : arena.map().pointsOf("gen.diamond"))
            if (inBox(p, cx, y, cz, 2.5, -1, 4)) return "\u00a7cYou can't place blocks there!";
        for (double[] p : arena.map().pointsOf("gen.emerald"))
            if (inBox(p, cx, y, cz, 2.5, -1, 4)) return "\u00a7cYou can't place blocks there!";
        for (String t : teams.keySet()) {
            double[] spawn = arena.map().point("team." + t + ".spawn");
            if (spawn != null && inBox(spawn, cx, y, cz, 1.6, -1, 3)) return "\u00a7cYou can't place blocks there!";
            double[] gen = arena.map().point("team." + t + ".generator");
            if (gen != null && inBox(gen, cx, y, cz, 1.6, -1, 2)) return "\u00a7cYou can't place blocks there!";
            double[] shop = arena.map().point("team." + t + ".shop");
            if (shop != null && inBox(shop, cx, y, cz, 1.1, -1, 3)) return "\u00a7cYou can't place blocks there!";
            double[] up = arena.map().point("team." + t + ".upgrades");
            if (up != null && inBox(up, cx, y, cz, 1.1, -1, 3)) return "\u00a7cYou can't place blocks there!";
        }
        return null;
    }

    private static boolean inBox(double[] c, double x, int y, double z, double r, double dyMin, double dyMax) {
        return x >= c[0] - r && x <= c[0] + r && z >= c[2] - r && z <= c[2] + r
                && y >= c[1] + dyMin && y <= c[1] + dyMax;
    }

    @Override
    public void onBlockPlaced(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        if (state == State.PLAYING && player != null && teamOf(player.getUuid()) != null)
            placedBlocks.add(key(pos.blockX(), pos.blockY(), pos.blockZ()));
    }

    @Override
    public boolean canBreak(Player player, net.minestom.server.coordinate.BlockVec pos,
                            net.minestom.server.instance.block.Block block) {
        return state == State.PLAYING && player != null && teamOf(player.getUuid()) != null
                && !isOut(player.getUuid()) && placedBlocks.contains(key(pos.blockX(), pos.blockY(), pos.blockZ()));
    }

    @Override
    public void onBlockBroken(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        placedBlocks.remove(key(pos.blockX(), pos.blockY(), pos.blockZ()));
    }

    public boolean isPlaced(int x, int y, int z) { return placedBlocks.contains(key(x, y, z)); }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
        removeHolograms();
    }

    /** A single line for /lattice games and the log. */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(arena.map().name()).append(" [").append(speed == null ? "default" : speed.label())
          .append("] ").append(state).append(" ticks=").append(ticks)
          .append(" players=").append(totalPlayers()).append(" forges=").append(forges.size())
          .append(" beds=").append(bedsAlive.size()).append("/").append(beds.size())
          .append(" gens=").append(midGenerators.size()).append(" next=").append(nextEventName());
        for (TeamForge f : forges) sb.append("  ").append(f.team()).append("=").append(f.ironProduced());
        return sb.toString();
    }
}
