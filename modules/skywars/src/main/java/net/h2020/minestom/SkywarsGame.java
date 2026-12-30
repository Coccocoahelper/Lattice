package net.h2020.minestom;

import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameState;
import net.h2020.api.game.TeamColor;
import net.h2020.api.game.events.GameEvents;
import net.h2020.api.game.events.GameKillEvent;
import net.h2020.api.game.events.GameStateChangeEvent;
import net.h2020.api.core.PlayAgainFlow;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * SkyWars on Minestom: solo and teams (teams_normal / teams_insane), cages, kits, countdown, loot, kills with causes,
 * end summary, Play Again and a flying invisible spectator path.
 */
public final class SkywarsGame implements LatticeGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    public static final int MIN_PLAYERS = 2;
    public static final int COUNTDOWN_TICKS = 20 * 20;
    public static final int FULL_COUNTDOWN_TICKS = 10 * 20;
    public static final int END_TICKS = 10 * 20;

    private final Arena arena;
    private final boolean insane;
    private String modeId;
    private int teamSize = 1;
    private ChestHandler chests;
    /** Chests somebody opened since the last refill. */
    private final Set<net.minestom.server.inventory.AbstractInventory> looted = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final List<List<net.minestom.server.inventory.Inventory>> islandInvs =
            new ArrayList<List<net.minestom.server.inventory.Inventory>>();
    private final List<net.minestom.server.inventory.Inventory> midInvs =
            new ArrayList<net.minestom.server.inventory.Inventory>();
    private final List<Pos> spawns = new ArrayList<Pos>();
    private final List<UUID> players = new ArrayList<UUID>();
    private final List<List<UUID>> teams = new ArrayList<List<UUID>>();
    private final List<Cage> cages = new ArrayList<Cage>();
    private final Set<Integer> cageBuilt = new LinkedHashSet<Integer>();
    /** Where an island's cage stands, decided before its glass is there. */
    private final Map<Integer, Pos> cageOf = new LinkedHashMap<Integer, Pos>();
    private final Map<UUID, Integer> teamOf = new LinkedHashMap<UUID, Integer>();
    private final Map<UUID, Integer> cageSlot = new LinkedHashMap<UUID, Integer>();
    private final Set<UUID> alive = new LinkedHashSet<UUID>();
    private final Map<UUID, Integer> kills = new LinkedHashMap<UUID, Integer>();
    private final Map<UUID, UUID> lastAttacker = new LinkedHashMap<UUID, UUID>();
    private final Map<UUID, Integer> lastAttackerTick = new LinkedHashMap<UUID, Integer>();
    private final Map<UUID, Boolean> lastHitProjectile = new LinkedHashMap<UUID, Boolean>();
    private final Map<UUID, Long> fallProtect = new LinkedHashMap<UUID, Long>();
    private final Set<String> placedBlocks = new LinkedHashSet<String>();
    private final Random random = new Random();
    private final SkywarsEventGame eventView = new SkywarsEventGame(this);
    private Entity doomDragon;
    private int fireworkCount;
    private boolean cagesOpen;
    private UUID matchWinner;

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
    /** A bot is leaving for a player who takes its seat at once: the countdown goes on. */
    private boolean changingSeats;
    private int ticks;
    private Task task;
    /** Islands whose cage data was unusable and whose spawn came from bounds instead. */
    private int spawnsFromBounds;

    public SkywarsGame(Arena arena) { this(arena, false, null); }

    public SkywarsGame(Arena arena, boolean insane) { this(arena, insane, null); }

    public SkywarsGame(Arena arena, boolean insane, String modeId) {
        this.arena = arena;
        this.insane = insane || (modeId != null && modeId.contains("insane"));
        this.modeId = modeId;
        this.teamSize = modeId != null && modeId.contains("teams") ? 2 : 1;
        buildSpawns();
        for (Pos spawn : spawns) Cage.removeOwn(arena.instance(), spawn);
        for (int i = 0; i < spawns.size(); i++) teams.add(new ArrayList<UUID>());
        Games.register(arena.instance(), this);
        GameEvents.fire(new GameStateChangeEvent(eventView, null, GameState.WAITING));
    }

    /** Remember which queue mode launched this game, so teams and skywars.min-players.<mode> can apply. */
    public void setModeId(String id) {
        this.modeId = id;
        if (id != null && id.contains("teams") && teamSize != 2) {
            teamSize = 2;
            // team count is the number of islands; rebuild team buckets if players have not joined yet
            if (players.isEmpty()) {
                teams.clear();
                for (int i = 0; i < spawns.size(); i++) teams.add(new ArrayList<UUID>());
            }
        }
    }

    public String modeId() { return modeId; }
    public int teamSize() { return teamSize; }

    @Override public int minPlayers() { return minPlayersNeeded(); }

    /** Players needed before the countdown starts: skywars.min-players or the 2020 default of 2. */
    public int minPlayersNeeded() {
        // teammates share an island, so a team game needs one player more than a team has: else it ends as it starts
        return Math.max(teamSize > 1 ? teamSize + 1 : 1, LatticeConfig.get().skywarsMinPlayers(modeId, MIN_PLAYERS));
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
    @Override public String gameModeId() { return modeId == null ? (insane ? "solo_insane" : "solo_normal") : modeId; }
    @Override public int gamePlayerCount() { return players.size(); }
    @Override public int startsIn() { return state == State.COUNTDOWN ? countdown : -1; }
    @Override public int maxPlayers() {
        int cap = spawns.size() * teamSize;
        GameModes.Mode m = modeId == null ? null : GameModes.byId(modeId);
        if (m != null) cap = Math.min(cap, m.maxPlayers());
        return cap;
    }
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
        setState(State.ENDING);
        finished = true;
        if (doomDragon != null && !doomDragon.isRemoved()) { doomDragon.remove(); doomDragon = null; }
        for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) {
            cleanupPlayer(p);
            Lobby.send(p);
        }
    }
    public void onSecond(Runnable r) { this.secondHook = r; }
    public int ticks() { return ticks; }
    public int countdown() { return countdown; }
    public int spawnCount() { return spawns.size(); }
    public List<Pos> spawns() { return List.copyOf(spawns); }
    public int islandCount() { return spawns.size(); }
    public int spawnsFromBounds() { return spawnsFromBounds; }
    public Set<UUID> alive() { return alive; }
    public List<UUID> playerIds() { return new ArrayList<UUID>(players); }
    public boolean contains(UUID player) { return players.contains(player); }
    public boolean isAlive(UUID player) { return alive.contains(player); }
    public int kills(UUID player) { return kills.getOrDefault(player, 0); }
    public int playerCount() { return players.size(); }
    public int doomDragonCount() { return doomDragon != null && !doomDragon.isRemoved() ? 1 : 0; }
    public int fireworkCount() { return fireworkCount; }
    public boolean cagesOpen() { return cagesOpen; }

    public int teamIndex(UUID player) { return teamOf.getOrDefault(player, -1); }
    public List<UUID> teamMembers(int island) {
        return island >= 0 && island < teams.size() ? new ArrayList<UUID>(teams.get(island))
                : Collections.<UUID>emptyList();
    }
    @Override public boolean sameTeam(Player a, Player b) {
        if (teamSize <= 1 || a == null || b == null || a.equals(b)) return false;
        Integer ta = teamOf.get(a.getUuid());
        return ta != null && ta.equals(teamOf.get(b.getUuid()));
    }
    public String teamColor(UUID id) {
        int i = teamIndex(id);
        if (i < 0 || teamSize <= 1) return "\u00a7f";
        return TeamColor.values()[i % TeamColor.values().length].chat;
    }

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
    public String placeDenial(Player player, net.minestom.server.coordinate.BlockVec pos, Block block) {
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
    public void onBlockPlaced(Player player, net.minestom.server.coordinate.BlockVec pos, Block block) {
        if (state == State.PLAYING && player != null && alive.contains(player.getUuid()))
            placedBlocks.add(pos.blockX() + "," + pos.blockY() + "," + pos.blockZ());
    }

    @Override
    public boolean canBreak(Player player, net.minestom.server.coordinate.BlockVec pos, Block block) {
        return state == State.PLAYING && player != null && alive.contains(player.getUuid())
                && !isCageBlock(pos.blockX(), pos.blockY(), pos.blockZ());
    }

    @Override
    public void onBlockBroken(Player player, net.minestom.server.coordinate.BlockVec pos, Block block) {
        placedBlocks.remove(pos.blockX() + "," + pos.blockY() + "," + pos.blockZ());
        BlockDrops.drop(player, arena.instance(), pos, block);
        net.minestom.server.inventory.Inventory inv = chests == null ? null : chests.remove(pos.blockX(), pos.blockY(), pos.blockZ());
        if (inv == null) return;
        for (ItemStack st : inv.getItemStacks()) if (!st.isAir()) BlockDrops.drop(arena.instance(), pos, st);
        inv.clear();
    }

    @Override
    public boolean canPickupItem(Player player) {
        return player != null && state == State.PLAYING && alive.contains(player.getUuid());
    }

    @Override
    public String itemDropDenial(Player player, ItemStack stack) {
        if (player == null) return "";
        if (preGame() || state == State.ENDING || !alive.contains(player.getUuid())) return "";
        return null;
    }

    /** True while a player is a spectator in this game (out and not pre-game). */
    public boolean isSpectator(Player p) {
        return p != null && contains(p.getUuid()) && !alive.contains(p.getUuid())
                && state != State.WAITING && state != State.COUNTDOWN;
    }
    /** Out of the game, or only watching it: not a body in the fight (replays leave these out). */
    @Override public boolean isGhost(Player p) {
        return p != null && !alive.contains(p.getUuid()) && !(preGame() && contains(p.getUuid()));
    }
    public boolean preGame() { return state == State.WAITING || state == State.COUNTDOWN; }

    public boolean fallProtected(Player p) {
        return p != null && fallProtected(p.getUuid());
    }

    public boolean fallProtected(UUID id) {
        Long until = id == null ? null : fallProtect.get(id);
        return until != null && until > System.currentTimeMillis();
    }

    /** The end summary block built at endGame (winner + top three killers). */
    public List<String> summaryLines() { return new ArrayList<String>(lastSummary); }
    private final List<String> lastSummary = new ArrayList<String>();

    public boolean isCageBlock(int x, int y, int z) {
        for (Cage cage : cages) {
            if (!cage.isBuilt()) continue;
            Pos f = cage.feet();
            int bx = (int) Math.floor(f.x()), by = (int) Math.floor(f.y()), bz = (int) Math.floor(f.z());
            int w = cage.width();
            if (x >= bx - 1 && x <= bx + w && z >= bz - 1 && z <= bz + w && y >= by - 1 && y <= by + 3) {
                boolean wall = x == bx - 1 || z == bz - 1 || x == bx + w || z == bz + w;
                boolean floorOrRoof = y == by - 1 || y == by + 3;
                boolean corner = (x == bx - 1 || x == bx + w) && (z == bz - 1 || z == bz + w);
                if ((wall || floorOrRoof) && !(corner && floorOrRoof)) return true;
            }
        }
        return false;
    }

    private int pickTeam(int not) {
        List<Integer> partial = new ArrayList<Integer>();
        List<Integer> empty = new ArrayList<Integer>();
        for (int i = 0; i < spawns.size(); i++) {
            int n = teams.get(i).size();
            if (i == not) continue;
            if (n == 0) empty.add(i);
            else if (n < teamSize) partial.add(i);
        }
        if (!partial.isEmpty()) return partial.get(0);
        if (!empty.isEmpty()) return empty.get(random.nextInt(empty.size()));
        return -1;
    }

    private int memberSlot(int island, int want) {
        Set<Integer> used = new LinkedHashSet<Integer>();
        for (UUID m : teams.get(island)) used.add(cageSlot.getOrDefault(m, 0));
        int slot = want;
        while (used.contains(slot) && slot < 4) slot++;
        return slot;
    }

    /**
     * The corner of an island's cage. The map gives the middle of it; a team's cage is two blocks wide, so it goes to
     * the side where both players fall onto the island.
     */
    Pos cageAt(int island) {
        Pos middle = spawns.get(island);
        if (teamSize == 1) return middle;
        for (int side = 0; side < 4; side++) {
            Pos at = middle.sub(side & 1, 0, side >> 1);
            if (groundUnder(at) && groundUnder(at.add(1, 0, 1))) return at;
        }
        return middle;
    }

    private boolean groundUnder(Pos feet) {
        for (int down = 0; down <= 20 && feet.blockY() - down > 0; down++) {
            if (!arena.instance().isChunkLoaded(feet.blockX() >> 4, feet.blockZ() >> 4)) return false;
            if (arena.instance().getBlock(feet.blockX(), feet.blockY() - down, feet.blockZ()).registry().isSolid()) return down > 3;
        }
        return false;
    }

    private Pos memberSpawn(int island, int slot) {
        Pos base = cageOf.computeIfAbsent(island, this::cageAt);
        if (slot == 1) return new Pos(base.x() + 1, base.y(), base.z() + 1, base.yaw(), 0f);
        if (slot == 2) return new Pos(base.x() + 1, base.y(), base.z(), base.yaw(), 0f);
        if (slot == 3) return new Pos(base.x(), base.y(), base.z() + 1, base.yaw(), 0f);
        return base;
    }

    /** Put a player on the next free team/island. Returns their island index, or -1 when the map is full. */
    public int join(UUID player) {
        if (spawns.isEmpty() || state == State.ENDING) return -1;
        if (players.contains(player)) return teamIndex(player);
        if (players.size() >= maxPlayers()) {
            changingSeats = true;
            try { if (!preGame() || !BotSeats.make(this, online(player))) return -1; } finally { changingSeats = false; }
        }
        int index = besideSomebody(player);
        if (index < 0) index = pickTeam(-1);
        if (index < 0) return -1;
        players.add(player);
        alive.add(player);
        kills.put(player, 0);
        seat(player, index);
        broadcast(rankName(player) + "\u00a7e has joined (\u00a7b" + players.size() + "\u00a7e/\u00a7b"
                + maxPlayers() + "\u00a7e)!");
        if (state == State.WAITING && players.size() >= minPlayersNeeded()) {
            setState(State.COUNTDOWN);
            countdown = players.size() >= maxPlayers() ? FULL_COUNTDOWN_TICKS : COUNTDOWN_TICKS;
        }
        return index;
    }

    /**
     * Those who come together play together: a real player gets the place beside another one, and a bot that sits there
     * already moves to a different team. -1 when nobody waits for a team mate.
     */
    private int besideSomebody(UUID player) {
        if (teamSize < 2 || !preGame() || !real(player)) return -1;
        for (int i = 0; i < spawns.size(); i++) {
            var team = teams.get(i);
            if (team.stream().noneMatch(this::real)) continue;
            if (team.size() < teamSize) return i;
            for (UUID bot : new ArrayList<UUID>(team)) {
                if (real(bot)) continue;
                int other = pickTeam(i);
                if (other < 0) break;
                team.remove(bot);
                seat(bot, other);
                return i;
            }
        }
        return -1;
    }

    private boolean real(UUID id) {
        Player p = online(id);
        return p != null && !Lobby.isBot(p);
    }

    /** Give a player a place on a team: its island, its cage. */
    private void seat(UUID player, int index) {
        int slot = memberSlot(index, 0);
        teamOf.put(player, index);
        teams.get(index).add(player);
        cageSlot.put(player, slot);
        if (!cageBuilt.contains(index)) {
            cageBuilt.add(index);
            Pos base = memberSpawn(index, 0);
            Cage cage = new Cage(base, teamSize > 1 ? 2 : 1);
            Player online = online(player);
            cage.build(arena.instance(), online == null ? Block.GLASS : Cosmetics.cageBlock(player));
            cages.add(cage);
        }
        Player p = online(player);
        if (p != null) {
            Pos spawn = memberSpawn(index, slot);
            if (p.getInstance() == arena.instance()) p.teleport(spawn);
            else p.setInstance(arena.instance(), spawn);
            prepareWaiting(p);
        }
    }

    private Player online(UUID id) {
        return MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
    }

    private String rankName(UUID id) {
        Player p = online(id);
        if (p == null) return "\u00a77?";
        try {
            Profiles.Profile pr = Profiles.get(p);
            return pr.rank == null || pr.rank == Rank.NONE ? "\u00a77" + p.getUsername() : pr.prefix() + p.getUsername();
        } catch (Throwable t) { return "\u00a77" + p.getUsername(); }
    }

    String coloredName(UUID id) {
        Player p = online(id);
        String name = p == null ? "?" : p.getUsername();
        if (teamSize > 1) return teamColor(id) + name;
        return rankName(id);
    }

    private String coloredName(Player p) {
        return p == null ? "\u00a77?" : coloredName(p.getUuid());
    }

    public Pos spawnFor(UUID player) {
        Integer island = teamOf.get(player);
        if (island == null || island < 0 || island >= spawns.size()) return null;
        return memberSpawn(island, cageSlot.getOrDefault(player, 0));
    }

    public void prepareWaiting(Player p) {
        if (p == null) return;
        p.closeInventory();
        p.clearEffects();
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlying(false);
        p.setFlying(false);
        p.setHealth(20f);
        p.setFood(20);
        p.setLevel(0);
        p.setExp(0f);
        p.setFoodSaturation(5f);
        p.setFireTicks(0);
        p.setInvisible(false);
        p.setDisplayName(Component.text(p.getUsername()));
        try {
            p.updateViewableRule(v -> true);
            p.updateViewerRule();
        } catch (Throwable ignored) { }
        p.getInventory().clear();
        p.getInventory().setItemStack(0, ItemStack.of(Material.BOW)
                .withCustomName(Component.text("\u00a7aKit Selector \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to select a kit!")));
        p.getInventory().setItemStack(8, ItemStack.of(Material.RED_BED)
                .withCustomName(Component.text("\u00a7c\u00a7lLeave \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to leave to the lobby!")));
        if (teamSize > 1) {
            String col = teamColor(p.getUuid());
            p.setDisplayName(Component.text(col + p.getUsername()));
        }
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
    }

    /** A death: out of the game; the last team/player alive wins. Returns true when this ended the game. */
    public boolean playerDied(UUID player) {
        return eliminate(player, DeathCause.OTHER, null, false, false);
    }

    public boolean playerDied(UUID player, DeathCause cause, UUID killer) {
        return eliminate(player, cause, killer, cause != DeathCause.VOID, false);
    }

    /**
     * Eliminate an alive player. dropItems: drop inventory at the death spot (not for void). vanillaDeath: the
     * player actually died through PlayerDeathEvent, so the caller handles the respawn.
     */
    public boolean eliminate(UUID victimId, DeathCause cause, UUID killerId, boolean dropItems, boolean vanillaDeath) {
        if (state != State.PLAYING || !alive.remove(victimId)) return false;
        Player victim = online(victimId);
        if (killerId != null) {
            if (killerId.equals(victimId) || !players.contains(killerId)) killerId = null;
            else if (killerId != null && !alive.contains(killerId)) killerId = null;
        }
        Player killer = killerId == null ? null : online(killerId);
        Pos at = victim != null ? victim.getPosition() : null;

        if (dropItems && cause != DeathCause.VOID && !vanillaDeath && victim != null && at != null) {
            for (ItemStack s : victim.getInventory().getItemStacks()) {
                if (s != null && !s.isAir()) dropAt(at, s);
            }
            victim.getInventory().clear();
        }
        String msg = cause.message(coloredName(victimId), killerId == null ? null : coloredName(killerId));
        if (msg != null) broadcast(msg);

        if (killerId != null) {
            kills.put(killerId, kills(killerId) + 1);
            if (killer != null) {
                killer.sendMessage(Component.text("\u00a76\u00a7l+ " + (insane ? 15 : 10) + " Coins! \u00a7r\u00a77(Kill)"));
                killer.sendMessage(Component.text("\u00a7b+ 1 Soul!"));
                Sounds.play(killer, Sounds.SUCCESSFUL_HIT);
            }
            try {
                Profiles.Profile kp = Profiles.get(killerId);
                kp.swSouls++;
                Profiles.save();
            } catch (Throwable ignored) { }
            if (killer != null) Cosmetics.killEffect(killerId, arena.instance(), at, false);
        }
        GameEvents.fire(new GameKillEvent(eventView, victim, killer, true));
        lastAttacker.remove(victimId);
        lastAttackerTick.remove(victimId);
        lastHitProjectile.remove(victimId);
        fallProtect.remove(victimId);

        if (victim != null) {
            if (cause != DeathCause.DISCONNECT && !vanillaDeath) {
                makeSpectator(victim, cause == DeathCause.VOID || (at != null && at.y() < 0));
            }
            Titles.show(victim, "\u00a7c\u00a7lYOU DIED!", "\u00a77You are now a spectator!", 5, 50, 15);
        }
        checkWin();
        return state == State.ENDING;
    }

    private void dropAt(Pos at, ItemStack stack) {
        DroppedItemEntity item = new DroppedItemEntity(stack);
        item.setInstance(arena.instance(), at);
    }

    /** Hypixel-style spectator: adventure, flying, invisible, hidden from alive players, with the hotbar. */
    public void makeSpectator(Player p, boolean toSpawn) {
        if (p == null) return;
        p.closeInventory();
        p.getInventory().clear();
        p.clearEffects();
        p.setGameMode(GameMode.ADVENTURE);
        p.setHealth(20f);
        p.setFood(20);
        p.setFireTicks(0);
        p.setInvisible(true);
        p.setAllowFlying(true);
        p.setFlying(true);
        p.setVelocity(Vec.ZERO);
        try {
            p.updateViewableRule(viewer -> viewer != null && viewer != p
                    && (state != State.PLAYING || !alive.contains(viewer.getUuid())));
            p.updateViewerRule();
        } catch (Throwable ignored) { }
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
        if (toSpawn || p.getInstance() != arena.instance()) {
            Pos sp = spectatorSpawn();
            if (p.getInstance() == arena.instance()) p.teleport(sp);
            else p.setInstance(arena.instance(), sp);
        } else {
            p.teleport(p.getPosition().add(0, 0.5, 0));
        }
        giveSpectatorItems(p);
    }

    public void afterRespawn(Player p) {
        if (p == null || !contains(p.getUuid()) || alive.contains(p.getUuid()) || preGame()) return;
        makeSpectator(p, false);
    }

    public void giveSpectatorItems(Player p) {
        if (p == null) return;
        p.getInventory().clear();
        p.getInventory().setItemStack(0, ItemStack.of(Material.COMPASS)
                .withCustomName(Component.text("\u00a7a\u00a7lTeleporter \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to spectate players!")));
        p.getInventory().setItemStack(7, ItemStack.of(Material.PAPER)
                .withCustomName(Component.text("\u00a7b\u00a7lPlay Again \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to play another game!")));
        p.getInventory().setItemStack(8, ItemStack.of(Material.RED_BED)
                .withCustomName(Component.text("\u00a7c\u00a7lReturn to Lobby \u00a77(Right Click)"))
                .withLore(Component.text("\u00a77Right-click to leave to the lobby!")));
    }

    private void cleanupPlayer(Player p) {
        if (p == null) return;
        p.setInvisible(false);
        p.setAllowFlying(false);
        p.setFlying(false);
        p.setDisplayName(Component.text(p.getUsername()));
        try {
            p.updateViewableRule(v -> true);
            p.updateViewerRule();
        } catch (Throwable ignored) { }
        Titles.clear(p.getUuid());
    }

    /** A player left: out of the game, and the last one alive wins exactly as on a death. */
    public void leave(UUID player) {
        if (!players.contains(player)) return;
        if (preGame()) {
            players.remove(player);
            alive.remove(player);
            Integer island = teamOf.remove(player);
            if (island != null && island >= 0 && island < teams.size()) teams.get(island).remove(player);
            cageSlot.remove(player);
            kills.remove(player);
            broadcast(rankName(player) + "\u00a7e has quit!");
            Player p = online(player);
            if (p != null) cleanupPlayer(p);
            if (state == State.COUNTDOWN && players.size() < minPlayersNeeded() && !changingSeats) {
                setState(State.WAITING);
                countdown = 0;
                broadcast("\u00a7cWe don't have enough players! Start cancelled.");
            }
            return;
        }
        if (state == State.PLAYING && alive.contains(player)) {
            eliminate(player, DeathCause.DISCONNECT, recentAttacker(player), false, false);
        }
        players.remove(player);
        alive.remove(player);
        Player p = online(player);
        if (p != null) cleanupPlayer(p);
    }

    /** Remember who last hit a victim (10 s combat tag, SkyWars kill credit). */
    public void recordDamage(Player victim, Entity attacker) {
        if (victim == null || !(attacker instanceof Player a)) return;
        recordDamage(victim.getUuid(), a.getUuid(), false);
    }

    public void recordDamage(UUID victim, UUID attacker, boolean projectile) {
        if (state != State.PLAYING || !alive.contains(victim) || !alive.contains(attacker)) return;
        if (victim.equals(attacker)) return;
        lastAttacker.put(victim, attacker);
        lastAttackerTick.put(victim, ticks);
        lastHitProjectile.put(victim, projectile);
    }

    public UUID recentAttacker(UUID victim) {
        Integer at = lastAttackerTick.get(victim);
        if (at == null || ticks - at > 10 * 20) return null;
        UUID id = lastAttacker.get(victim);
        return id != null && alive.contains(id) ? id : null;
    }

    public boolean lastHitProjectile(UUID victim) {
        return Boolean.TRUE.equals(lastHitProjectile.get(victim));
    }

    /** A real player death: broadcast the kill line, credit the killer, eliminate and end if one is left. */
    public boolean handleDeath(Player victim) {
        if (victim == null) return false;
        UUID id = victim.getUuid();
        DeathCause cause = victim.getPosition().y() < 0 ? DeathCause.VOID : DeathCause.OTHER;
        UUID killerId = recentAttacker(id);
        if (killerId == null && state == State.PLAYING) {
            // preserve the old headless test path: no online killer recorded means recent attacker is null;
            // a direct handleDeath still resolves a killer if one was recorded via recordDamage above.
        }
        return eliminate(id, cause, killerId, cause != DeathCause.VOID, false);
    }

    public boolean handleDeath(Player victim, DeathCause cause, UUID killerId) {
        if (victim == null) return false;
        if (killerId == null) killerId = recentAttacker(victim.getUuid());
        return eliminate(victim.getUuid(), cause == null ? DeathCause.OTHER : cause, killerId,
                cause != DeathCause.VOID, false);
    }

    private void broadcast(String line) {
        if (line == null) return;
        for (Player p : arena.instance().getPlayers()) {
            if (Lobby.isBot(p)) continue;
            p.sendMessage(Component.text(line));
        }
    }

    private void broadcastAll(String line) {
        if (line == null) return;
        for (Player p : arena.instance().getPlayers()) {
            if (Lobby.isBot(p)) continue;
            p.sendMessage(Component.text(line));
        }
    }

    public UUID winner() {
        if (matchWinner != null) return matchWinner;
        return alive.size() == 1 ? alive.iterator().next() : null;
    }
    public int winnerTeam() {
        UUID w = winner();
        return w == null ? -1 : teamIndex(w);
    }

    private void checkWin() {
        if (state != State.PLAYING) return;
        List<Integer> left = new ArrayList<Integer>();
        for (int i = 0; i < teams.size(); i++) {
            for (UUID id : teams.get(i)) {
                if (alive.contains(id)) { left.add(i); break; }
            }
        }
        if (left.size() <= 1) endGame(left.isEmpty() ? -1 : left.get(0));
    }

    private void setState(State to) {
        State from = state;
        if (from == to) return;
        state = to;
        GameEvents.fire(new GameStateChangeEvent(eventView, apiState(from), apiState(to)));
    }

    private static GameState apiState(State s) {
        return switch (s) {
            case COUNTDOWN -> GameState.STARTING;
            case PLAYING -> GameState.PLAYING;
            case ENDING -> GameState.ENDING;
            default -> GameState.WAITING;
        };
    }

    private static GameState apiState(State s, boolean x) { return apiState(s); }

    public void forceStart() {
        if (state == State.PLAYING) return;
        startPlaying();
    }

    private void startPlaying() {
        countdown = 0;
        fillChests();
        for (Cage cage : cages) cage.remove(arena.instance());
        cages.clear();
        cageBuilt.clear();
        cagesOpen = true;
        setState(State.PLAYING);
        long protectUntil = System.currentTimeMillis() + 5000L;
        for (UUID id : players) fallProtect.put(id, protectUntil);
        String goal = teamSize > 1 ? "eliminate every other team." : "eliminate every other player.";
        String bar = "\u00a7a\u00a7l" + "\u2500".repeat(40);
        List<String> banner = new ArrayList<String>();
        banner.add(bar);
        banner.add("\u00a7f\u00a7lSkyWars");
        banner.add("");
        banner.add("\u00a7e\u00a7lGather resources and equipment on your");
        banner.add("\u00a7e\u00a7lisland in order to " + goal);
        banner.add("\u00a7e\u00a7lGo to the center island for special chests");
        banner.add("\u00a7e\u00a7lwith special items!");
        banner.add("");
        banner.add(bar);
        for (UUID id : players) {
            Player p = online(id);
            if (p == null) continue;
            p.closeInventory();
            p.getInventory().clear();
            p.setGameMode(GameMode.SURVIVAL);
            p.setHealth(20f);
            p.setFood(20);
            p.setLevel(0);
            p.setExp(0f);
            p.setFoodSaturation(5f);
            p.setFireTicks(0);
            p.setInvisible(false);
            p.setAllowFlying(false);
            p.setFlying(false);
            p.clearEffects();
            try {
                p.updateViewableRule(v -> true);
                p.updateViewerRule();
            } catch (Throwable ignored) { }
            Pos spawn = spawnFor(id);
            if (spawn != null) p.teleport(spawn);
            SkywarsKits.selected(id).apply(p.getInventory(), insane);
            Cosmetics.applySkywarsPerk(p.getInventory(), id);
            io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
            for (String line : banner) p.sendMessage(Component.text(line));
            if (teamSize <= 1) p.sendMessage(Component.text("\u00a7eTeaming is not allowed in Solo mode!"));
            Titles.show(p, "\u00a7eCages opened! \u00a7cFIGHT!", "", 5, 30, 10);
            Sounds.play(p, Sounds.ENDERDRAGON_GROWL);
        }
        checkWin();
    }

    public void start() {
        if (task != null) return;
        fillChests();
        task = MinecraftServer.getSchedulerManager().buildTask(this::tick).repeat(TaskSchedule.tick(1)).schedule();
    }

    public void tick() {
        ticks++;
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        voidCheck();
        if (ticks % 20 == 0) {
            for (UUID id : players) {
                Player p = online(id);
                if (p == null) continue;
                if (preGame() || !alive.contains(id)) {
                    if (p.getFood() != 20) p.setFood(20);
                    if (state == State.ENDING && p.getHealth() < 20f) p.setHealth(20f);
                }
            }
        }
        if (state == State.COUNTDOWN) {
            if (countdown > 0 && countdown % 20 == 0) {
                int sec = countdown / 20;
                if (sec == 20 || sec == 15 || sec == 10 || sec <= 5) {
                    String c = sec <= 5 ? "\u00a7c" : sec <= 10 ? "\u00a76" : "\u00a7e";
                    broadcast("\u00a7eThe game starts in " + c + sec + "\u00a7e second"
                            + (sec == 1 ? "" : "s") + "!");
                    if (sec <= 10) {
                        String tc = sec <= 3 ? "\u00a7c" : sec <= 5 ? "\u00a7e" : "\u00a7a";
                        for (UUID id : players) {
                            Player p = online(id);
                            if (p == null) continue;
                            Titles.show(p, tc + sec, "", 0, 25, 5);
                            Sounds.play(p, Sounds.NOTE_STICKS);
                        }
                    }
                }
            }
            if (countdown == 1 && BotSeats.coming(this)) return;
            if (--countdown <= 0) startPlaying();
        }
        if (state == State.PLAYING) {
            playingTicks++;
            int seconds = playingTicks / 20;
            for (int at : REFILL_AT) {
                if (seconds == at) {
                    refillAll();
                    for (UUID id : players) {
                        Player p = online(id);
                        if (p == null) continue;
                        p.sendMessage(Component.text("\u00a7aChests have been refilled!"));
                        Titles.show(p, "", "\u00a7eChests refilled!", 5, 40, 10);
                        Sounds.play(p, Sounds.CHEST_OPEN);
                    }
                }
            }
            if (seconds == DOOM_AT) spawnDoom();
            if (seconds >= END_AT) endGame(-1);
            if (doomDragon != null && !doomDragon.isRemoved() && ticks % 10 == 0) tickDoom();
        } else if (state == State.ENDING) {
            if (!finished && ticks % 20 == 0) {
                int endSeconds = endAt > 0 ? (int) Math.max(0, (endAt - ticks) / 20) : 0;
                if (endSeconds <= END_TICKS / 20 - 2) launchWinnerFireworks();
            }
            if (!finished && endAt > 0 && ticks >= endAt) finishOnce();
        }
    }

    private void voidCheck() {
        for (UUID id : new ArrayList<UUID>(players)) {
            Player p = online(id);
            if (p == null || p.getInstance() != arena.instance()) continue;
            double y = p.getPosition().y();
            if (preGame()) {
                Pos sp = spawnFor(id);
                if (sp != null && y < sp.y() - 3) {
                    p.teleport(sp);
                    io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
                }
            } else if (alive.contains(id) && state == State.PLAYING) {
                if (y < 0) eliminate(id, DeathCause.VOID, recentAttacker(id), false, false);
            } else if (y < 0) {
                p.teleport(spectatorSpawn());
            }
        }
    }

    private void spawnDoom() {
        if (doomDragon != null && !doomDragon.isRemoved()) return;
        Pos mid = midPoint();
        doomDragon = new Entity(EntityType.ENDER_DRAGON);
        doomDragon.setNoGravity(true);
        doomDragon.setCustomName(Component.text("Ender Dragon"));
        doomDragon.setInstance(arena.instance(), new Pos(mid.x(), mid.y() + 25, mid.z()));
        for (UUID id : players) {
            Player p = online(id);
            if (p == null) continue;
            p.sendMessage(Component.text("\u00a7c\u00a7lDOOM! \u00a7eThe Ender Dragon has spawned!"));
            Titles.show(p, "\u00a7c\u00a7lDOOM!", "\u00a7eThe Ender Dragon has spawned!", 5, 50, 10);
            Sounds.play(p, Sounds.ENDERDRAGON_GROWL);
        }
    }

    private void tickDoom() {
        Pos mid = midPoint();
        Pos cur = doomDragon.getPosition();
        Player best = null;
        double bestD = 90 * 90;
        for (UUID id : alive) {
            Player p = online(id);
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

    private void endGame(int winnerTeamIndex) {
        if (state == State.ENDING) return;
        if (winnerTeamIndex >= 0 && winnerTeamIndex < teams.size()) {
            for (UUID id : teams.get(winnerTeamIndex)) if (alive.contains(id)) { matchWinner = id; break; }
        }
        setState(State.ENDING);
        endAt = ticks + END_TICKS;
        if (doomDragon != null) { doomDragon.remove(); doomDragon = null; }
        // VICTORY / GAME OVER titles + summary
        List<String> block = new ArrayList<String>();
        String bar = "\u00a7a\u00a7l" + "\u2500".repeat(40);
        block.add(bar);
        block.add("\u00a7f\u00a7lSkyWars");
        block.add("");
        if (winnerTeamIndex < 0 || winnerTeamIndex >= teams.size()) {
            block.add("\u00a7eWinner \u00a77- \u00a77Nobody");
        } else {
            StringBuilder names = new StringBuilder();
            for (UUID m : teams.get(winnerTeamIndex)) {
                if (names.length() > 0) names.append("\u00a77, ");
                names.append(coloredName(m));
            }
            block.add("\u00a7e" + (teams.get(winnerTeamIndex).size() > 1 ? "Winners" : "Winner")
                    + " \u00a77- " + names);
        }
        block.add("");
        List<Map.Entry<UUID, Integer>> top = new ArrayList<Map.Entry<UUID, Integer>>(kills.entrySet());
        top.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        String[] labels = {"\u00a7e\u00a7l1st Killer", "\u00a76\u00a7l2nd Killer", "\u00a7c\u00a7l3rd Killer"};
        int shown = 0;
        for (Map.Entry<UUID, Integer> e : top) {
            if (shown >= 3 || e.getValue() <= 0) break;
            block.add(labels[shown] + "\u00a77 - " + coloredName(e.getKey()) + "\u00a77 - " + e.getValue());
            shown++;
        }
        if (shown > 0) block.add("");
        block.add(bar);
        lastSummary.clear();
        lastSummary.addAll(block);
        GameModes.Mode mode = modeId != null ? GameModes.byId(modeId)
                : GameModes.byId(teamSize > 1 ? "teams_normal" : "solo_normal");
        for (UUID id : players) {
            Player p = online(id);
            if (p == null) continue;
            for (String l : block) p.sendMessage(Component.text(l));
            if (mode != null) PlayAgainFlow.record(p, mode, arena.map().name());
            LastMode.record(p, mode);
            boolean isWinner = winnerTeamIndex >= 0 && teamIndex(id) == winnerTeamIndex && alive.contains(id);
            if (isWinner) {
                Titles.show(p, "\u00a76\u00a7lVICTORY!", "\u00a77" + (teamSize > 1 ? "Your team was the last one standing!"
                        : "You were the last man standing!"), 5, 80, 20);
                p.sendMessage(Component.text("\u00a76\u00a7l+ " + (insane ? 50 : 20) + " Coins! \u00a7r\u00a77(Win)"));
                Sounds.play(p, Sounds.LEVEL_UP);
                Cosmetics.victoryDance(p);
            } else {
                String winName = winnerTeamIndex < 0 ? "\u00a77Nobody"
                        : colorForTeam(winnerTeamIndex) + TeamColor.values()[winnerTeamIndex % TeamColor.values().length].displayName
                        + (teamSize > 1 ? " Team" : "");
                Titles.show(p, "\u00a7c\u00a7lGAME OVER!",
                        winnerTeamIndex < 0 ? "\u00a77Nobody won this time!" : winName + "\u00a77 won the game!",
                        5, 80, 20);
            }
            PlayAgainFlow.giveAndPrompt(p, isWinner, false);
        }
        // award winner victory dance and save profile stats: StatsListener handles wins on the ENDING event
        if (winnerTeamIndex >= 0 && winnerTeamIndex < teams.size()) {
            for (UUID id : teams.get(winnerTeamIndex)) {
                if (!alive.contains(id)) continue;
                try {
                    Profiles.Profile pr = Profiles.get(id);
                    pr.addSkywarsExp(10);
                    Profiles.save();
                } catch (Throwable ignored) { }
            }
        }
        broadcast("\u00a7c\u00a7lGAME OVER!");
    }

    private String colorForTeam(int island) {
        TeamColor[] all = TeamColor.values();
        return all[Math.floorMod(island, all.length)].chat;
    }

    private void launchWinnerFireworks() {
        if (matchWinner == null) return;
        Player p = online(matchWinner);
        if (p == null || !alive.contains(matchWinner)) return;
        Pos at = p.getPosition().add(random.nextDouble() * 4 - 2, 1, random.nextDouble() * 4 - 2);
        Entity fw = new Entity(EntityType.FIREWORK_ROCKET);
        fw.setNoGravity(true);
        fw.setInstance(arena.instance(), at);
        fw.setVelocity(new Vec(0, 0.6 * net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND, 0));
        MinecraftServer.getSchedulerManager().buildTask(() -> { if (!fw.isRemoved()) fw.remove(); })
                .delay(TaskSchedule.tick(30)).schedule();
        Sounds.play(p, Sounds.FIREWORK_LAUNCH, at.x(), at.y(), at.z());
        fireworkCount++;
    }

    private void finishOnce() {
        finished = true;
        if (doomDragon != null) { doomDragon.remove(); doomDragon = null; }
        // everybody in the world, those who only watch too
        for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) {
            cleanupPlayer(p);
            Lobby.send(p);
        }
        if (secondHook != null) { }
        stop();
    }

    public int refills() { return refills; }
    public int playingTicks() { return playingTicks; }

    /** Refill every chest from the tables - the SkyWars refill event. */
    public void refillAll() {
        refills++;
        looted.clear();
        java.util.Random r = new java.util.Random();
        for (List<net.minestom.server.inventory.Inventory> invs : islandInvs)
            ChestFiller.fillIsland(invs, SkywarsLoot.island(insane), r);
        for (net.minestom.server.inventory.Inventory inv : midInvs)
            ChestFiller.fillMid(inv, SkywarsLoot.mid(insane), r);
    }

    /**
     * Fill every island's chests and the mid chests from the loot tables and make them openable.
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
        arena.instance().setBlock(x, y, z, Block.CHEST.withHandler(chests));
        chests.put(x, y, z, inv);
    }

    public void chestOpened(net.minestom.server.inventory.AbstractInventory inv) {
        if (state == State.PLAYING && inv != null) looted.add(inv);
    }

    public boolean chestLooted(int x, int y, int z) {
        net.minestom.server.inventory.Inventory inv = chestAt(x, y, z);
        return inv != null && looted.contains(inv);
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
