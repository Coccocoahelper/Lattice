package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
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

    private final Arena arena;
    private final GeneratorSpeed speed;
    private final List<TeamForge> forges = new ArrayList<TeamForge>();
    /** Team name -> the players on it. Insertion ordered so the map's own team order is kept. */
    private final Map<String, List<UUID>> teams = new LinkedHashMap<String, List<UUID>>();

    /** Team -> the block its bed sits on (map.yml's first team.X.bed point). */
    private final Map<String, Pos> beds = new LinkedHashMap<String, Pos>();
    private final java.util.Set<String> bedsAlive = new java.util.LinkedHashSet<String>();
    private final java.util.Set<String> eliminated = new java.util.LinkedHashSet<String>();
    /** Players who are out: dead with no bed to come back to. */
    private final java.util.Set<UUID> out = new java.util.LinkedHashSet<UUID>();

    /** Per-team upgrade levels bought so far (absent = 0). */
    private final Map<String, java.util.EnumMap<Upgrades, Integer>> upgradeLevels =
            new LinkedHashMap<String, java.util.EnumMap<Upgrades, Integer>>();

    /** Per-team shared chests: the inventory a team's chest block opens. */
    private final Map<String, net.minestom.server.inventory.Inventory> teamChests =
            new LinkedHashMap<String, net.minestom.server.inventory.Inventory>();

    /** Per-player tool tiers: index 0 = pickaxe tier, 1 = axe tier (0 = none, 1..4 = the ToolTiers entry). */
    private final Map<UUID, int[]> toolTiers = new LinkedHashMap<UUID, int[]>();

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

    public BedwarsGame(Arena arena) {
        this.arena = arena;
        this.speed = GeneratorSpeed.parse(arena.map().generatorSpeed());
        buildTeamsAndForges();
        Games.register(arena.instance(), this);
    }

    /** One team per colour the map declares, and one forge per team. */
    private void buildTeamsAndForges() {
        Set<String> colours = new LinkedHashSet<String>();
        for (String key : arena.map().points().keySet()) {
            if (key.startsWith("team.") && key.indexOf('.') > 0) colours.add(key.split("\\.")[1]);
        }
        for (String team : colours) {
            teams.put(team, new ArrayList<UUID>());
            double[] bed = arena.map().point("team." + team + ".bed");
            if (bed != null) {
                beds.put(team, new Pos(bed[0], bed[1], bed[2]));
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

    /** The team whose bed is at this block, or null. */
    public String bedOwnerAt(int x, int y, int z) {
        for (Map.Entry<String, Pos> e : beds.entrySet()) {
            Pos p = e.getValue();
            if ((int) Math.floor(p.x()) == x && (int) Math.floor(p.y()) == y && (int) Math.floor(p.z()) == z)
                return e.getKey();
        }
        return null;
    }

    /**
     * A bed was destroyed. Returns the team that lost it, or null when that block was not a bed (or its bed was
     * already gone). A team whose bed is gone can no longer respawn: {@link #eliminated} takes the team out once its
     * last player is off the field.
     */
    public String breakBed(String team) {
        if (team == null || !bedsAlive.remove(team)) return null;
        if (teams.getOrDefault(team, java.util.Collections.emptyList()).isEmpty()) eliminated.add(team);
        return team;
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
        return false;
    }

    public boolean isOut(UUID player) { return out.contains(player); }

    /** The winning team when exactly one is left, or null while the game is still on. */
    public String winner() {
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
        if (state == State.WAITING && totalPlayers() >= MIN_PLAYERS) beginCountdown();
        return team;
    }

    /** Put a player on a team and stand them on its spawn, facing the map's authored yaw. */
    public String join(Player player) {
        String team = join(player.getUuid());
        if (team == null) return null;
        Pos spawn = teamSpawn(team);
        if (spawn != null) player.setInstance(arena.instance(), spawn);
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
        return dx * dx + dz * dz <= 12 * 12 && Math.abs(l.y() - c.y()) <= 10;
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
    }

    public int totalPlayers() {
        int n = 0;
        for (List<UUID> list : teams.values()) n += list.size();
        return n;
    }

    private void beginCountdown() {
        state = State.COUNTDOWN;
        countdown = COUNTDOWN_TICKS;
    }

    /** Skip the countdown (used by /lattice start and by the headless test). */
    public void forceStart() {
        state = State.PLAYING;
        countdown = 0;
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

    /** One server tick: advance the phase, then the forges. */
    public void tick() {
        ticks++;
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        if (state == State.COUNTDOWN) {
            if (--countdown <= 0) forceStart();
        }
        if (state == State.PLAYING) for (TeamForge f : forges) f.tick();
        if (state == State.PLAYING && ticks % 20 == 0) healPools();
        if (state == State.PLAYING) checkTraps();
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }

    /** A single line for /lattice games and the log. */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(arena.map().name()).append(" [").append(speed == null ? "default" : speed.label())
          .append("] ").append(state).append(" ticks=").append(ticks)
          .append(" players=").append(totalPlayers()).append(" forges=").append(forges.size())
          .append(" beds=").append(bedsAlive.size()).append("/").append(beds.size());
        for (TeamForge f : forges) sb.append("  ").append(f.team()).append("=").append(f.ironProduced());
        return sb.toString();
    }
}
