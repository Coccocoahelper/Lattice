package net.h2020.minestom;

import net.h2020.api.game.GameState;
import net.h2020.api.game.events.GameBedBreakEvent;
import net.h2020.api.game.events.GameEvents;
import net.h2020.api.game.events.GameKillEvent;
import net.h2020.api.game.events.GameStateChangeEvent;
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
    /** Players standing in the waiting box; they are assigned to teams when the game starts (Bukkit addPlayer). */
    private final Set<UUID> waiting = new LinkedHashSet<UUID>();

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
    private final Map<Entity, Pos> npcBase = new LinkedHashMap<Entity, Pos>();
    private final List<net.h2020.api.npc.Hologram> npcHolograms = new ArrayList<net.h2020.api.npc.Hologram>();
    /** Per-player ender chests: each player has their own 27-slot ender chest like Bukkit. */
    private final Map<UUID, net.minestom.server.inventory.Inventory> enderChests = new LinkedHashMap<UUID, net.minestom.server.inventory.Inventory>();
    /** Last damage kind ("void", "fall", "bow", "explosion", "mob", "melee") for the death message. */
    private final Map<UUID, String> lastDamageKind = new LinkedHashMap<UUID, String>();
    private final Map<UUID, String> lastDamageMob = new LinkedHashMap<UUID, String>();
    private final Map<UUID, Integer> lastDamageTick = new LinkedHashMap<UUID, Integer>();
    private final String id;
    private final String date;
    private final BelowNameHealth health = new BelowNameHealth();
    /** All games constructed in this process, for the admin tools service. */
    private static final java.util.Set<BedwarsGame> LIVE =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Per-player match stats: kills, final kills, beds broken, deaths. */
    public static final int KILLS = 0, FINAL_KILLS = 1, BEDS_BROKEN = 2, DEATHS = 3;
    private final Map<UUID, int[]> stats = new LinkedHashMap<UUID, int[]>();
    private final Map<UUID, UUID> lastAttacker = new LinkedHashMap<UUID, UUID>();
    private final Map<UUID, Integer> lastAttackerTick = new LinkedHashMap<UUID, Integer>();
    private String modeId;
    private String privateCode;
    private int privateCap;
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

    /** Real per-block chest inventories: every chest block in the arena opens its own position-bound inventory. */
    private final BedwarsChestHandler chestHandler = new BedwarsChestHandler(this);
    /** Team -> the map's island chest block (cached when the arena chest blocks are bound). */
    private final Map<String, Pos> teamChestBlocks = new LinkedHashMap<String, Pos>();
    /** Fallback shared inventory only for a team whose map has no chest block at all (admin/selftest helpers). */
    private final Map<String, net.minestom.server.inventory.Inventory> teamChests =
            new LinkedHashMap<String, net.minestom.server.inventory.Inventory>();

    /** Per-player tool tiers: index 0 = pickaxe tier, 1 = axe tier (0 = none, 1..4 = the ToolTiers entry). */
    private final Map<UUID, int[]> toolTiers = new LinkedHashMap<UUID, int[]>();
    /** Per-player permanent armour tier: 0 leather, 1 chainmail, 2 iron, 3 diamond. */
    private final Map<UUID, Integer> armorTiers = new LinkedHashMap<UUID, Integer>();
    /** Players who own permanent shears. */
    private final java.util.Set<UUID> shearsOwned = new java.util.LinkedHashSet<UUID>();
    /** Players whose armour is currently hidden from other viewers because they are invisible. */
    private final java.util.Set<UUID> invisArmorHidden = new java.util.LinkedHashSet<UUID>();
    /** Per-player ghost/spectator visibility: hidden from everyone except the listed viewers. */
    private final java.util.Set<UUID> hiddenFromAll = new java.util.LinkedHashSet<UUID>();
    private final Map<UUID, java.util.Set<UUID>> visibleExceptions = new LinkedHashMap<UUID, java.util.Set<UUID>>();

    /** Per-team enemies currently inside that team's base, for the "fires on entry" rule. */
    private final Map<String, java.util.Set<UUID>> intruders = new LinkedHashMap<String, java.util.Set<UUID>>();
    /** Per-player tick until which traps ignore them (Magic Milk, 30 s). */
    private final Map<UUID, Integer> trapImmuneUntil = new LinkedHashMap<UUID, Integer>();
    /** Per-team tick of the last trap that fired (5 s cooldown). */
    private final Map<String, Integer> lastTrapTick = new LinkedHashMap<String, Integer>();

    /** Per-team trap queues, in the order they were bought. */
    private final Map<String, List<Traps>> trapQueues = new LinkedHashMap<String, List<Traps>>();
    /** Enemy tracker purchases: viewer -> enemy team being tracked until death. */
    private final Map<UUID, String> trackers = new LinkedHashMap<UUID, String>();
    /** Disconnected players who can still /rejoin this game: uuid -> team. */
    private final Map<UUID, String> rejoinTeams = new LinkedHashMap<UUID, String>();
    /** Players being removed by onDisconnect: their empty team is not eliminated while a rejoin slot is kept. */
    private final java.util.Set<UUID> disconnecting = new java.util.LinkedHashSet<UUID>();
    private BedwarsScoreboard board;
    /** Dream mode state: one-block timer/loot, swappage schedule and lucky-block drops. */
    private int luckyGiven;
    private int nextSwapSecond = -1;
    /** Teams that had players when the game began (empty teams lose their bed and count as out). */
    private final java.util.Set<String> participated = new java.util.LinkedHashSet<String>();
    /** Lightweight fire/lava/water simulation state (Minestom has no block-update/fluid ticks). */
    private final java.util.Map<net.minestom.server.coordinate.BlockVec, Integer> fireLife =
            new java.util.LinkedHashMap<>();
    private final java.util.Map<net.minestom.server.coordinate.BlockVec, Integer> lavaDepth =
            new java.util.LinkedHashMap<>();
    private final java.util.Set<net.minestom.server.coordinate.BlockVec> waterBlocks =
            new java.util.LinkedHashSet<>();

    private State state = State.WAITING;
    private final BedwarsEventGame eventView = new BedwarsEventGame(this);
    /** Optional hook run once a second, for the sidebar. */
    private Runnable secondHook;
    private int countdown = -1;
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
        this.id = "bw_" + Integer.toString(System.identityHashCode(this) & 0xfffff, 36);
        this.date = BedwarsSettings.get().dateText();
        this.speed = GeneratorSpeed.parse(arena.map().generatorSpeed());
        buildTeamsAndForges();
        buildMidGenerators();
        labelChests();
        this.dragons = new Dragons(this);
        ensureWaitingBox();
        LIVE.add(this);
        Games.register(arena.instance(), this);
        // Bed Wars never loses hunger or saturation (Hypixel keeps players full): disable Polyp exhaustion for
        // this arena only, and leave saturation at the default 5 instead of the old forced max 20.
        io.github.term4.polyp.Polyp.getInstance().profiles().setInstance(arena.instance(),
                io.github.term4.polyp.MechanicsKeys.HUNGER,
                io.github.term4.polyp.presets.vanilla18.Vanilla18.hunger().toBuilder()
                        .exhaustionScale(0f).build());
        // an egg builds a bridge here and a snowball hatches a bedbug (BedwarsModule): not Polyp's plain throws too
        io.github.term4.polyp.mechanics.projectile.ProjectileConfig throwing = io.github.term4.polyp.Polyp.getInstance()
                .profiles().resolve(null, io.github.term4.polyp.MechanicsKeys.PROJECTILES);
        io.github.term4.polyp.mechanics.projectile.ProjectileConfig.Builder own =
                io.github.term4.polyp.mechanics.projectile.ProjectileConfig.builder().defaults(throwing.defaults())
                        .shootables(throwing.shootables().toArray(new io.github.term4.polyp.mechanics.projectile.shootables.Shootable[0]));
        throwing.typeConfigs.forEach((key, config) -> {
            if (!key.equals(io.github.term4.polyp.mechanics.projectile.types.Egg.KEY)
                    && !key.equals(io.github.term4.polyp.mechanics.projectile.types.Snowball.KEY)) own.typeConfigs(config);
        });
        io.github.term4.polyp.Polyp.getInstance().profiles().setInstance(arena.instance(),
                io.github.term4.polyp.MechanicsKeys.PROJECTILES, own.build());
        GameEvents.fire(new GameStateChangeEvent(eventView, null, GameState.WAITING));
    }

    @Override public String family() { return "BEDWARS"; }

    private static GameState apiState(State s) {
        return switch (s) {
            case COUNTDOWN -> GameState.STARTING;
            case PLAYING -> GameState.PLAYING;
            case ENDING -> GameState.ENDING;
            default -> GameState.WAITING;
        };
    }

    /** Move to a new phase and tell the API event listeners (main's setState). */
    private void setState(State to) {
        State from = state;
        if (from == to) return;
        state = to;
        GameEvents.fire(new GameStateChangeEvent(eventView, apiState(from), apiState(to)));
    }

    public static BedwarsGame liveFor(Player p) {
        if (p != null) {
            for (BedwarsGame g : LIVE) if (g.arena().instance() == p.getInstance()) return g;
        }
        return anyLive();
    }

    public static BedwarsGame anyLive() {
        for (BedwarsGame g : LIVE) if (!g.finished) return g;
        return LIVE.isEmpty() ? null : LIVE.iterator().next();
    }

    public Set<UUID> teamIds(String team) {
        return new java.util.LinkedHashSet<UUID>(teams.getOrDefault(team, java.util.Collections.emptyList()));
    }

    private static boolean isChestBlock(net.minestom.server.instance.block.Block b) {
        if (b == null) return false;
        String n = b.name();
        return "minecraft:chest".equals(n) || "minecraft:trapped_chest".equals(n);
    }

    /** First chest block near a team's bed/spawn (the island's team chest), or null. */
    public Pos teamChestPos(String team) {
        Pos cached = teamChestBlocks.get(team);
        if (cached != null && isChestBlock(arena.instance().getBlock(cached.blockX(), cached.blockY(), cached.blockZ())))
            return cached;
        Pos c = beds.get(team);
        if (c == null) c = teamSpawn(team);
        if (c == null) return null;
        int cx = (int) Math.floor(c.x()), cy = (int) Math.floor(c.y()), cz = (int) Math.floor(c.z());
        for (int y = cy - 6; y <= cy + 6; y++)
            for (int x = cx - 14; x <= cx + 14; x++)
                for (int z = cz - 14; z <= cz + 14; z++) {
                    if (!arena.instance().isChunkLoaded(x >> 4, z >> 4)) continue;
                    if ("minecraft:chest".equals(arena.instance().getBlock(x, y, z).name())) {
                        Pos found = new Pos(x, y, z);
                        teamChestBlocks.put(team, found);
                        bindChestAt(x, y, z);
                        return found;
                    }
                }
        return null;
    }

    public String id() { return id; }
    public String date() { return date; }

    @Override public String gameId() { return id; }
    @Override public String gameMap() { return arena.map().name(); }
    @Override public String gameModeId() { return modeId == null ? "" : modeId; }
    @Override public String gameState() { return state.name(); }
    @Override public int gamePlayerCount() { return totalPlayers(); }
    @Override public net.minestom.server.instance.Instance instance() { return arena.instance(); }
    @Override public boolean addPlayer(Player player) { return player != null && join(player) != null; }

    @Override public void shutdown() {
        if (finished) return;
        finished = true;
        if (state != State.ENDING) setState(State.ENDING);
        if (task != null) { task.cancel(); task = null; }
        removeNpcs();
        removeHolograms();
        health.clear();
        for (Player p : new ArrayList<Player>(gamePlayers())) Lobby.send(p, Lobby.BEDWARS);
        LIVE.remove(this);
    }

    /** The waiting-lobby point from map.yml, or 40 blocks over mid when the map has none. */
    public Pos waitingLobbyPos() {
        double[] w = arena.map().point("waiting.lobby");
        if (w != null) {
            // Bukkit point(..., center=true): block coordinates sit on the block centre
            double x = w[0], z = w[2];
            if (x == Math.floor(x)) x += 0.5;
            if (z == Math.floor(z)) z += 0.5;
            return new Pos(x, w[1], z, w.length > 3 ? (float) w[3] : 0f, 0f);
        }
        Pos mid = midPoint();
        return new Pos(mid.x(), mid.y() + 40, mid.z());
    }

    private void ensureWaitingBox() {
        try {
            Pos w = waitingLobbyPos();
            net.h2020.api.map.WaitingBox.buildIfMissing(arena.instance(),
                    (int) Math.floor(w.x()), (int) Math.floor(w.y()), (int) Math.floor(w.z()));
        } catch (Throwable ignored) { }
    }

    private void hideWaitingBox() {
        try {
            Pos w = waitingLobbyPos();
            net.h2020.api.map.WaitingBox.hideAny(arena.instance(),
                    (int) Math.floor(w.x()), (int) Math.floor(w.y()), (int) Math.floor(w.z()));
        } catch (Throwable ignored) { }
    }

    public net.minestom.server.inventory.Inventory enderChest(UUID player) {
        return enderChests.computeIfAbsent(player, k -> new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW,
                net.kyori.adventure.text.Component.text("Ender Chest")));
    }

    /** True when the inventory is this player's shared ender chest. */
    public boolean isEnderChest(UUID player, net.minestom.server.inventory.Inventory inv) {
        return player != null && inv != null && enderChests.get(player) == inv;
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
                        if (!"minecraft:chest".equals(name) && !"minecraft:trapped_chest".equals(name)
                                && !"minecraft:ender_chest".equals(name)) continue;
                        String key = key(x, y, z);
                        if (!seen.add(key)) continue;
                        if (!"minecraft:ender_chest".equals(name)) {
                            if ("minecraft:chest".equals(name) && !teamChestBlocks.containsKey(team))
                                teamChestBlocks.put(team, new Pos(x, y, z));
                            bindChestAt(x, y, z);
                        }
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
    public List<net.h2020.api.npc.Hologram> chestHolograms() {
        return new ArrayList<net.h2020.api.npc.Hologram>(chestHolograms);
    }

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

    /** The game's shared sidebar instance, reused when a disconnected player rejoins. */
    public BedwarsScoreboard scoreboard() {
        if (board == null) board = new BedwarsScoreboard(this);
        return board;
    }

    /** Live game lookup by id, for /rejoin. */
    public static BedwarsGame byId(String id) {
        if (id == null) return null;
        for (BedwarsGame g : LIVE) if (g.id.equals(id)) return g;
        return null;
    }

    /** A player disconnected while alive in a running game: keep a rejoin slot, then leave normally. */
    public void onDisconnect(UUID id) {
        if (id == null) return;
        if (state == State.PLAYING) {
            String team = teamOf(id);
            if (team != null && !isOut(id)) {
                rejoinTeams.put(id, team);
                disconnecting.add(id);
                Player p = playerById(id);
                if (p != null && !Lobby.isBot(p)) Profiles.setPlayerData(id, "bedwars.rejoin", this.id);
            }
        }
        leave(id);
    }

    public boolean canRejoin(UUID id) {
        if (id == null || state != State.PLAYING) return false;
        String team = rejoinTeams.get(id);
        return team != null && teams.containsKey(team) && !eliminated.contains(team);
    }

    @Override public boolean awaitsReturn() {
        for (UUID id : rejoinTeams.keySet()) if (canRejoin(id)) return true;
        return false;
    }

    /** Put a disconnected player back on their old team with a fresh spawn kit. */
    public boolean rejoin(Player p) {
        if (p == null || !canRejoin(p.getUuid())) return false;
        String team = rejoinTeams.remove(p.getUuid());
        List<UUID> members = teams.get(team);
        if (members == null || eliminated.contains(team)) return false;
        if (!members.contains(p.getUuid())) members.add(p.getUuid());
        out.remove(p.getUuid());
        respawnAt.remove(p.getUuid());
        respawnBodies.remove(p.getUuid());
        lastRespawnSecond.remove(p.getUuid());
        trackers.remove(p.getUuid());
        p.closeInventory();
        p.clearEffects();
        p.setInvisible(false);
        p.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
        p.setAllowFlying(false);
        p.setFlying(false);
        p.setHealth(20f);
        keepFoodFull(p);
        Pos spawn = teamSpawn(team);
        if (spawn != null) {
            if (p.getInstance() != arena.instance()) p.setInstance(arena.instance(), spawn);
            else p.teleport(spawn);
        }
        BedwarsKits.apply(this, team, p.getUuid(), p.getInventory());
        applyTeamEffects(p);
        showToEveryone(p);
        refreshNpcs();
        showHologramsTo(p);
        for (MidGenerator g : midGenerators) g.show(p);
        Profiles.setPlayerData(p.getUuid(), "bedwars.rejoin", null);
        p.sendMessage(net.kyori.adventure.text.Component.text("\u00a7aRejoined your Bed Wars game!"));
        return true;
    }

    /** True when the current mode id contains a Dream modifier keyword (one_block, rush, swappage, voidless, lucky). */
    public boolean isDream(String key) {
        return modeId != null && key != null
                && modeId.toLowerCase(java.util.Locale.ROOT).contains(key.toLowerCase(java.util.Locale.ROOT));
    }
    public int luckyGiven() { return luckyGiven; }
    /** True for Solo and Duel (global chat); false for Doubles/3s/4s (team chat). */
    public boolean soloMode() {
        return modeId == null || modeId.contains("eight_one") || modeId.contains("duel");
    }

    public int[] stats(UUID player) {
        return stats.computeIfAbsent(player, k -> new int[4]);
    }

    public void creditBed(UUID player) {
        creditBed(player, null);
    }

    /** Credit a bed break to a player and emit the shared {@link GameBedBreakEvent}. */
    public void creditBed(UUID player, String team) {
        stats(player)[BEDS_BROKEN]++;
        Player breaker = playerById(player);
        GameEvents.fire(new GameBedBreakEvent(eventView, breaker, team));
    }

    /** Resolve an online player by UUID, including fake-connection bots present in the arena instance. */
    private Player playerById(UUID id) {
        if (id == null) return null;
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        if (p != null) return p;
        for (Player q : arena.instance().getPlayers())
            if (q.getUuid().equals(id)) return q;
        return null;
    }

    /** Record damage kind/cause and the last enemy player attacker for kill credit (10 s combat tag). */
    public void recordDamageEvent(Player victim, net.minestom.server.entity.damage.Damage damage) {
        if (victim == null || damage == null || state != State.PLAYING) return;
        UUID id = victim.getUuid();
        String type = damage.getType() == null || damage.getType().key() == null ? ""
                : damage.getType().key().value();
        net.minestom.server.entity.Entity attacker = damage.getAttacker();
        String kind;
        String mobName = null;
        switch (type) {
            case "arrow", "trident", "mob_projectile", "thrown" -> kind = "bow";
            case "explosion", "player_explosion", "fireball", "unattributed_fireball" -> kind = "explosion";
            case "fall", "fly_into_wall" -> kind = "fall";
            case "in_fire", "on_fire", "lava", "hot_floor", "fire" -> kind = "fire";
            case "out_of_world" -> kind = "void";
            case "mob_attack", "mob_attack_no_aggro", "sonic_boom", "spit", "sting" -> {
                kind = "mob";
                if (attacker != null && !(attacker instanceof Player)) {
                    String label = attacker.getTag(net.minestom.server.tag.Tag.String("bw_label"));
                    net.kyori.adventure.text.Component cn = attacker.getCustomName();
                    mobName = label != null ? label : cn == null
                            ? attacker.getEntityType().name().toLowerCase(java.util.Locale.ROOT)
                            : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                                    .plainText().serialize(cn);
                }
            }
            default -> kind = "melee";
        }
        lastDamageKind.put(id, kind);
        if (mobName != null) lastDamageMob.put(id, mobName);
        lastDamageTick.put(id, ticks);
        Player ownerPlayer = null;
        if (attacker instanceof Player a) {
            recordDamage(victim, a);
        } else if (attacker != null) {
            ownerPlayer = creditedAttacker(attacker);
            if (ownerPlayer != null) recordDamage(victim, ownerPlayer);
        }
    }

    /** Resolve the player credited for a damage source: direct player, mob owner, TNT igniter or fireball owner/deflector. */
    public Player creditedAttacker(Entity attacker) {
        if (attacker instanceof Player p) return p;
        if (attacker == null) return null;
        if (attacker instanceof io.github.term4.polyp.mechanics.projectile.entities.ProjectileEntity projectile) {
            Entity shooter = projectile.getShooter();
            if (shooter != null) {
                Player credited = creditedAttacker(shooter);
                if (credited != null) return credited;
            }
        }
        if (attacker instanceof io.github.term4.polyp.entity.PrimedTnt tnt) {
            Entity igniter = tnt.igniter();
            if (igniter instanceof Player p) return p;
            if (igniter != null) {
                Player credited = creditedAttacker(igniter);
                if (credited != null) return credited;
            }
        }
        UUID owner = FireballGadget.owner(attacker);
        if (owner == null) owner = attacker.getTag(net.minestom.server.tag.Tag.UUID("bw_owner"));
        return playerById(owner);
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

    /** Name as seen in the kill feed: team colour, no rank. */
    public String feedName(UUID id) {
        String team = teamOf(id);
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        String name = p == null ? "unknown" : p.getUsername();
        return (team == null ? "\u00a77" : TeamColors.chat(team)) + name;
    }

    /** Rank-prefixed display name, used in chat and the end summary. */
    public static String rankName(Player p) {
        if (p == null) return "\u00a77unknown";
        try {
            Profiles.Profile pr = Profiles.get(p);
            return BedwarsLevels.prefix(pr.bwStar)
                    + pr.displayName(p.getUsername());
        } catch (Throwable t) { return "\u00a77" + p.getUsername(); }
    }

    /** A player died: credit the killer, count the death, broadcast the line, then apply respawn/out. */
    public boolean handleDeath(Player victim) {
        UUID id = victim.getUuid();
        String team = teamOf(id);
        if (team == null) return false;
        boolean finalKill = !bedsAlive.contains(team);
        UUID killerId = recentAttacker(id);
        Player killer = playerById(killerId);
        String killerName = killerId == null ? null : (killer == null ? "unknown" : killer.getUsername());
        Integer kindTick = lastDamageTick.get(id);
        String kind = kindTick != null && ticks - kindTick <= 10 * 20 ? lastDamageKind.get(id) : null;
        boolean voidDeath = "void".equals(kind) || victim.getPosition().y() < 0;
        String line = killerId == null ? null : Cosmetics.killMessage(killerId, victim.getUsername(), killerName,
                finalKill, voidDeath);
        if (line == null) {
            String vn = (TeamColors.chat(team)) + victim.getUsername();
            String kn = killerId == null ? null : feedName(killerId);
            String gray = "\u00a77";
            String body;
            if (voidDeath) {
                body = killerId != null ? vn + gray + " was knocked into the void by " + kn + gray + "."
                        : vn + gray + " fell into the void.";
            } else if ("fall".equals(kind)) {
                body = killerId != null ? vn + gray + " was knocked off a cliff by " + kn + gray + "."
                        : vn + gray + " fell from a high place.";
            } else if ("mob".equals(kind)) {
                String mob = lastDamageMob.getOrDefault(id, "Mob");
                body = killerId != null ? vn + gray + " was killed by " + kn + gray + "'s " + mob + gray + "."
                        : vn + gray + " was killed by " + mob + gray + ".";
            } else if (killerId == null) {
                body = vn + gray + " died.";
            } else if ("bow".equals(kind)) {
                body = vn + gray + " was shot by " + kn + gray + ".";
            } else if ("explosion".equals(kind)) {
                body = vn + gray + " was blown up by " + kn + gray + ".";
            } else {
                body = vn + gray + " was killed by " + kn + gray + ".";
            }
            line = body;
            if (finalKill) line += " \u00a7b\u00a7lFINAL KILL!";
        }
        broadcastAlive(line);
        stats(id)[DEATHS]++;
        if (killerId != null && !isOut(killerId)) {
            int[] ks = stats(killerId);
            if (finalKill) ks[FINAL_KILLS]++; else ks[KILLS]++;
            if (killer != null && !killer.getUuid().equals(id)) transferResources(victim, killer);
            if (killer != null) BedwarsSounds.play(killer, BedwarsSounds.ORB_PICKUP);
            Cosmetics.killEffect(killerId, arena.instance(), victim.getPosition(), finalKill);
        }
        GameEvents.fire(new GameKillEvent(eventView, victim, killer, finalKill));
        // permanent tools go down a tier on death (never below the first tier once bought), like Bukkit
        int[] tiers = toolTiers.get(id);
        if (tiers != null) {
            if (tiers[0] > 1) tiers[0]--;
            if (tiers[1] > 1) tiers[1]--;
        }
        victim.closeInventory();
        victim.getInventory().clear();
        clearEquipment(victim);
        victim.clearEffects();
        victim.setHealth(20f);
        keepFoodFull(victim);
        lastAttacker.remove(id);
        lastAttackerTick.remove(id);
        lastDamageKind.remove(id);
        lastDamageMob.remove(id);
        lastDamageTick.remove(id);
        trackers.remove(id);
        boolean respawn = playerDied(id);
        if (respawn) {
            beginRespawn(id);
            respawnBodies.put(id, victim);
            enterGhost(victim);
            String[] title = Titles.death(respawnSecondsLeft(id));
            Titles.show(victim, title[0], title[1], 0, 30, 0);
            victim.sendMessage(net.kyori.adventure.text.Component.text("\u00a7eYou will respawn in \u00a7c"
                    + BedwarsSettings.get().efRespawnSeconds() + " \u00a7eseconds!"));
        } else {
            respawnAt.remove(id);
            lastRespawnSecond.remove(id);
            respawnBodies.remove(id);
            makeSpectator(victim);
            String[] title = Titles.spectator();
            Titles.show(victim, title[0], title[1], 0, 60, 20);
            checkTeamElimination(team);
            checkWin();
        }
        return respawn;
    }

    private static void clearEquipment(Player p) {
        net.minestom.server.inventory.PlayerInventory inv = p.getInventory();
        for (net.minestom.server.entity.EquipmentSlot slot : net.minestom.server.entity.EquipmentSlot.values()) {
            try { inv.setEquipment(slot, (byte) 0, net.minestom.server.item.ItemStack.AIR); }
            catch (Throwable ignored) { }
        }
    }

    /** Out-of-the-game spectator look: flying invisible adventure at the spectator spawn with the hotbar usable. */
    public void makeSpectator(Player p) {
        if (p == null) return;
        p.closeInventory();
        p.getInventory().clear();
        p.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE);
        p.setAllowFlying(true);
        p.setFlying(true);
        p.setInvisible(true);
        hideFromEveryone(p);
        keepFoodFull(p);
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
        // spectators see each other, living players do not see spectators (Bukkit makeSpectator)
        for (Player o : arena.instance().getPlayers()) {
            if (o == p) continue;
            if (isOut(o.getUuid()) || teamOf(o.getUuid()) == null) {
                visibleExceptions.computeIfAbsent(p.getUuid(), k -> new java.util.LinkedHashSet<UUID>())
                        .add(o.getUuid());
                visibleExceptions.computeIfAbsent(o.getUuid(), k -> new java.util.LinkedHashSet<UUID>())
                        .add(p.getUuid());
                applyVisibility(o);
            }
        }
        applyVisibility(p);
        Pos sp = spectatorSpawn();
        if (p.getInstance() != arena.instance()) p.setInstance(arena.instance(), sp);
        else p.teleport(sp);
        giveSpectatorItems(p);
    }

    private boolean visibleTo(UUID target, UUID viewer) {
        if (!hiddenFromAll.contains(target)) return true;
        java.util.Set<UUID> allowed = visibleExceptions.get(target);
        return allowed != null && allowed.contains(viewer);
    }

    /** Apply the per-player viewable rule and reconcile the entity's current viewers on both sides. */
    private void applyVisibility(Player target) {
        if (target == null) return;
        try {
            target.updateViewableRule(viewer -> viewer != null && viewer != target
                    && visibleTo(target.getUuid(), viewer.getUuid()));
            target.updateViewerRule();
            if (target.getInstance() == null) return;
            for (Player viewer : new ArrayList<Player>(target.getInstance().getPlayers())) {
                if (viewer == target) continue;
                boolean visible = visibleTo(target.getUuid(), viewer.getUuid());
                boolean current = target.getViewers().contains(viewer);
                if (visible && !current) target.addViewer(viewer);
                else if (!visible && current) target.removeViewer(viewer);
            }
        } catch (Throwable ignored) { }
    }

    private void hideFromEveryone(Player p) {
        hiddenFromAll.add(p.getUuid());
        visibleExceptions.remove(p.getUuid());
        for (java.util.Set<UUID> allowed : visibleExceptions.values()) allowed.remove(p.getUuid());
        applyVisibility(p);
        for (Player o : arena.instance().getPlayers()) {
            if (o == p) continue;
            if (hiddenFromAll.contains(o.getUuid())) applyVisibility(o);
        }
    }

    private void showToEveryone(Player p) {
        hiddenFromAll.remove(p.getUuid());
        visibleExceptions.remove(p.getUuid());
        for (java.util.Map.Entry<UUID, java.util.Set<UUID>> e : visibleExceptions.entrySet()) {
            if (e.getValue().remove(p.getUuid())) {
                Player target = playerById(e.getKey());
                if (target != null) applyVisibility(target);
            }
        }
        applyVisibility(p);
    }

    /** The spectator hotbar: Teleporter compass, Play Again paper and Return to Lobby bed. */
    public void giveSpectatorItems(Player p) {
        if (p == null) return;
        net.minestom.server.inventory.PlayerInventory inv = p.getInventory();
        inv.clear();
        inv.setItemStack(0, net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.COMPASS)
                .withCustomName(net.kyori.adventure.text.Component.text("\u00a7a\u00a7lTeleporter \u00a77(Right Click)"))
                .withLore(net.kyori.adventure.text.Component.text("\u00a77Right-click to spectate players!")));
        inv.setItemStack(7, net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.PAPER)
                .withCustomName(net.kyori.adventure.text.Component.text("\u00a7b\u00a7lPlay Again \u00a77(Right Click)"))
                .withLore(net.kyori.adventure.text.Component.text("\u00a77Right-click to play another game!")));
        inv.setItemStack(6, net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.BOOK)
                .withCustomName(net.kyori.adventure.text.Component.text(
                        "\u00a7e\u00a7lSpectator Settings \u00a77(Right Click)"))
                .withLore(net.kyori.adventure.text.Component.text("\u00a77Right-click to change your settings!")));
        inv.setItemStack(8, net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.RED_BED)
                .withCustomName(net.kyori.adventure.text.Component.text("\u00a7c\u00a7lReturn to Lobby \u00a77(Right Click)"))
                .withLore(net.kyori.adventure.text.Component.text("\u00a77Right-click to leave to the lobby!")));
    }

    /** Broadcast a game line to the players still on the field (spectators are done with the kill feed). */
    public void broadcastAlive(String msg) {
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p) || isOut(p.getUuid())) continue;
            p.sendMessage(net.kyori.adventure.text.Component.text(msg));
        }
    }

    /** Announce that a team has been eliminated, once. Marks it eliminated and clears its bed if still standing. */
    public void eliminateTeam(String team) {
        if (team == null || !teams.containsKey(team)) return;
        if (!eliminated.add(team)) return;
        if (bedsAlive.remove(team)) clearBedBlocks(team);
        broadcast("");
        broadcast("\u00a7f\u00a7lTEAM ELIMINATED > " + TeamColors.coloredName(team)
                + " Team \u00a7chas been eliminated!");
        broadcast("");
    }

    void checkTeamElimination(String team) {
        if (team == null || !teams.containsKey(team)) return;
        if (state != State.PLAYING) return;
        boolean any = false;
        for (UUID id : teams.getOrDefault(team, java.util.Collections.<UUID>emptyList()))
            if (!out.contains(id)) { any = true; break; }
        if (!any) eliminateTeam(team);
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
                if (teams.get(team).isEmpty()) eliminateTeam(team);
            }
            if (p != null) {
                makeSpectator(p);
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
        keepFoodFull(p);
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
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
        showToEveryone(p);
        String[] title = Titles.respawned();
        Titles.show(p, title[0], title[1], 0, 30, 10);
        p.sendMessage(net.kyori.adventure.text.Component.text("\u00a7eYou have respawned!"));
        return true;
    }

    /** The map's spectator point (or 20 blocks over mid), grounded by a small glass perch if needed. */
    public Pos spectatorSpawn() {
        double[] s = arena.map().point("spectator");
        Pos at = s != null ? new Pos(s[0], s[1], s[2], s.length > 3 ? (float) s[3] : 0f, 0f)
                : new Pos(midPoint().x(), midPoint().y() + 20, midPoint().z());
        int bx = (int) Math.floor(at.x()), by = (int) Math.floor(at.y()), bz = (int) Math.floor(at.z());
        for (int y = by; y >= by - 8; y--) {
            if (!arena.instance().getBlock(bx, y, bz).air())
                return new Pos(at.x(), y + 1, at.z(), at.yaw(), 0f);
        }
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (arena.instance().getBlock(bx + dx, by - 1, bz + dz).air())
                    arena.instance().setBlock(bx + dx, by - 1, bz + dz,
                            net.minestom.server.instance.block.Block.GLASS);
        return at;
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
        hideFromEveryone(p);
        p.setHealth(20f);
        keepFoodFull(p);
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
        Pos sp = spectatorSpawn();
        if (p.getInstance() != arena.instance()) p.setInstance(arena.instance(), sp);
        else p.teleport(sp);
        if (respawning(p.getUuid())) {
            String[] title = Titles.death(respawnSecondsLeft(p.getUuid()));
            Titles.show(p, title[0], title[1], 0, 30, 0);
        }
    }

    /** Spawn the shopkeeper villagers at each team's shop and upgrades points. */
    private void spawnNpcs() {
        for (String team : teams.keySet()) {
            spawnNpc(team, "shop", NpcKind.ITEM_SHOP, "\u00a7bITEM SHOP");
            spawnNpc(team, "upgrades", NpcKind.UPGRADES,
                    "\u00a7b" + (soloMode() ? "SOLO UPGRADES" : "TEAM UPGRADES"));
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
        Pos at = new Pos(p[0], p[1], p[2], (float) p[3], 0f);
        npc.setInstance(arena.instance(), at);
        npcs.put(npc, new NpcInfo(kind, team));
        npcBase.put(npc, at);
        net.h2020.api.npc.Hologram top = new net.h2020.api.npc.Hologram(arena.instance(),
                at.add(0, 2.55, 0), List.of(label));
        net.h2020.api.npc.Hologram click = new net.h2020.api.npc.Hologram(arena.instance(),
                at.add(0, 2.25, 0), List.of("\u00a7e\u00a7lRIGHT CLICK"));
        npcHolograms.add(top);
        npcHolograms.add(click);
        for (Player viewer : gamePlayers()) { top.show(viewer); click.show(viewer); }
    }

    /** Per-viewer head angles for an NPC at base looking at a player's eye point; base facing beyond 10 blocks. */
    public static float[] npcLookAngles(Pos base, Pos targetEye) {
        double dx = targetEye.x() - base.x();
        double dy = targetEye.y() - (base.y() + 1.62);
        double dz = targetEye.z() - base.z();
        if (dx * dx + dy * dy + dz * dz > 100.0) return new float[]{base.yaw(), 0f};
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{yaw, pitch};
    }

    /**
     * Keep each NPC looking at every nearby player at once: modern clients accept per-player entity rotation
     * packets, which is the Minestom equivalent of Bukkit's per-viewer head rotation packets.
     */
    private void updateNpcLook() {
        for (Map.Entry<Entity, Pos> e : npcBase.entrySet()) {
            Entity npc = e.getKey();
            if (npc.isRemoved()) continue;
            Pos at = e.getValue();
            for (Player p : arena.instance().getPlayers()) {
                Pos target = p.getPosition().add(0, p.getEyeHeight(), 0);
                float[] look = npcLookAngles(at, target);
                try {
                    p.sendPacket(new net.minestom.server.network.packet.server.play.EntityRotationPacket(
                            npc.getEntityId(), look[0], look[1], true));
                    p.sendPacket(new net.minestom.server.network.packet.server.play.EntityHeadLookPacket(
                            npc.getEntityId(), look[0]));
                } catch (Throwable ignored) { }
            }
        }
    }

    private void anchorNpcs() {
        for (Map.Entry<Entity, Pos> e : npcBase.entrySet()) {
            Entity npc = e.getKey();
            if (npc.isRemoved()) continue;
            Pos at = e.getValue();
            if (npc.getPosition().distance(at) > 0.01) npc.teleport(at);
        }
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
        npcBase.clear();
        for (net.h2020.api.npc.Hologram h : npcHolograms) h.remove();
        npcHolograms.clear();
    }
    public Pos midPoint() {
        double[] m = arena.map().point("mid");
        if (m == null) return arena.defaultSpawn();
        double x = m[0], z = m[2];
        if (x == Math.floor(x)) x += 0.5;
        if (z == Math.floor(z)) z += 0.5;
        return new Pos(x, m[1], z);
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
        return breakBed(team, null);
    }

    /** Break a team's bed, broadcast the Bukkit destruction lines and titles, and check eliminations. */
    public String breakBed(String team, Player breaker) {
        if (team == null || !bedsAlive.remove(team)) return null;
        clearBedBlocks(team);
        if (breaker != null) creditBed(breaker.getUuid(), team);
        else GameEvents.fire(new GameBedBreakEvent(eventView, null, team));
        String by = "\u00a77 was destroyed by " + (breaker == null ? "\u00a77Mystery" : feedName(breaker.getUuid()))
                + "\u00a77!";
        String head = "\u00a7f\u00a7lBED DESTRUCTION > ";
        String customHead = breaker == null ? null : Cosmetics.bedDestroyMessage(breaker.getUuid(),
                breaker.getUsername(), TeamColors.displayName(team));
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            p.sendMessage(net.kyori.adventure.text.Component.text(""));
            if (team.equals(teamOf(p.getUuid()))) {
                p.sendMessage(net.kyori.adventure.text.Component.text(head + "\u00a77Your Bed" + by));
                String[] title = Titles.bedDestroyed();
                Titles.show(p, title[0], title[1], 0, 60, 20);
                BedwarsSounds.play(p, BedwarsSounds.WITHER_DEATH);
            } else if (customHead != null) {
                p.sendMessage(net.kyori.adventure.text.Component.text(customHead));
                BedwarsSounds.play(p, BedwarsSounds.ENDERDRAGON_GROWL);
            } else {
                p.sendMessage(net.kyori.adventure.text.Component.text(head + TeamColors.coloredName(team)
                        + " Bed" + by));
                BedwarsSounds.play(p, BedwarsSounds.ENDERDRAGON_GROWL);
            }
            p.sendMessage(net.kyori.adventure.text.Component.text(""));
        }
        if (teams.getOrDefault(team, java.util.Collections.emptyList()).isEmpty()) eliminateTeam(team);
        else checkTeamElimination(team);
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

    /**
     * The team's chest inventory: the real inventory bound to the island's chest block position. Only when the map
     * has no chest block at all does this fall back to a shared virtual inventory so admin/selftest helpers still
     * have somewhere to deposit.
     */
    public net.minestom.server.inventory.Inventory teamChest(String team) {
        Pos p = teamChestPos(team);
        if (p != null) return chestInventory(p.blockX(), p.blockY(), p.blockZ());
        return teamChests.computeIfAbsent(team, k -> new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW,
                net.kyori.adventure.text.Component.text(k + " Team Chest")));
    }

    /** The real chest inventory at a block position, creating it on first use. */
    public net.minestom.server.inventory.Inventory chestInventory(int x, int y, int z) {
        bindChestAt(x, y, z);
        return chestHandler.getOrCreate(x, y, z);
    }

    public net.minestom.server.inventory.Inventory chestInventory(net.minestom.server.coordinate.BlockVec pos) {
        return chestInventory(pos.blockX(), pos.blockY(), pos.blockZ());
    }

    /** Bind a chest block to the shared handler and make sure it has a per-position inventory. */
    private void bindChestAt(int x, int y, int z) {
        net.minestom.server.instance.block.Block b = arena.instance().getBlock(x, y, z);
        if (!isChestBlock(b)) return;
        if (b.handler() != chestHandler)
            arena.instance().setBlock(x, y, z, b.withHandler(chestHandler));
        chestHandler.getOrCreate(x, y, z);
    }

    /** Chest ownership: the registered island chest first, then the team whose base contains the block. */
    public String chestOwnerAt(int x, int y, int z) {
        for (Map.Entry<String, Pos> e : teamChestBlocks.entrySet()) {
            Pos p = e.getValue();
            if (p.blockX() == x && p.blockY() == y && p.blockZ() == z) return e.getKey();
        }
        return teamAtBlock(x, y, z);
    }

    /** Can this player open the chest at this block position right now? (Spectators/enemies refused.) */
    public boolean canUseChest(Player p, int x, int y, int z) {
        if (p == null || state != State.PLAYING) return false;
        String team = teamOf(p.getUuid());
        if (team == null || isOut(p.getUuid())) return false;
        String owner = chestOwnerAt(x, y, z);
        return owner == null || owner.equals(team);
    }

    /** Open a position-bound chest for a player, respecting ownership (used by the block handler and listener). */
    public net.minestom.server.inventory.Inventory openChest(Player p, int x, int y, int z) {
        if (!canUseChest(p, x, y, z)) return null;
        return chestInventory(x, y, z);
    }

    /** Which team's island a block position is on, or null when it is on none. */
    public String teamAtBlock(int x, int y, int z) {
        Pos at = new Pos(x, y, z);
        for (String t : teams.keySet()) if (inBase(t, at)) return t;
        return null;
    }

    @Override public boolean sameTeam(Player a, Player b) {
        if (a == null || b == null || a.getUuid().equals(b.getUuid())) return false;
        String team = teamOf(a.getUuid());
        return team != null && team.equals(teamOf(b.getUuid()));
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

    /** Default food saturation players join and respawn with (vanilla 1.8; not the old forced max 20). */
    public static final float DEFAULT_SATURATION = 5f;

    /**
     * Bed Wars keeps full food and the default saturation: exhaustion is disabled per arena, so this only
     * restores the default floor if another system lowered it and never tops saturation up to max.
     */
    public static void keepFoodFull(Player p) {
        if (p == null) return;
        if (p.getFood() != 20) p.setFood(20);
        if (p.getFoodSaturation() < DEFAULT_SATURATION) p.setFoodSaturation(DEFAULT_SATURATION);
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

    /** Invisible players have their armour hidden from everyone else (Bukkit invisibilityArmor). */
    private void tickInvisibilityArmor() {
        java.util.List<Player> viewers = gamePlayers();
        for (Player p : viewers) {
            if (!isOut(p.getUuid()) && respawning(p.getUuid())) continue;
            boolean invis = false;
            if (!isOut(p.getUuid()) && teamOf(p.getUuid()) != null) {
                for (net.minestom.server.potion.TimedPotion eff : p.getActiveEffects())
                    if (eff.potion().effect() == net.minestom.server.potion.PotionEffect.INVISIBILITY)
                        invis = true;
            }
            if (invis) {
                invisArmorHidden.add(p.getUuid());
                java.util.Map<net.minestom.server.entity.EquipmentSlot, net.minestom.server.item.ItemStack> none =
                        new java.util.EnumMap<net.minestom.server.entity.EquipmentSlot,
                                net.minestom.server.item.ItemStack>(net.minestom.server.entity.EquipmentSlot.class);
                none.put(net.minestom.server.entity.EquipmentSlot.HELMET, net.minestom.server.item.ItemStack.AIR);
                none.put(net.minestom.server.entity.EquipmentSlot.CHESTPLATE, net.minestom.server.item.ItemStack.AIR);
                none.put(net.minestom.server.entity.EquipmentSlot.LEGGINGS, net.minestom.server.item.ItemStack.AIR);
                none.put(net.minestom.server.entity.EquipmentSlot.BOOTS, net.minestom.server.item.ItemStack.AIR);
                net.minestom.server.network.packet.server.play.EntityEquipmentPacket packet =
                        new net.minestom.server.network.packet.server.play.EntityEquipmentPacket(p.getEntityId(), none);
                for (Player v : viewers) {
                    if (v == p || Lobby.isBot(v)) continue;
                    try { v.sendPacket(packet); } catch (Throwable ignored) { }
                }
            } else if (invisArmorHidden.remove(p.getUuid())) {
                java.util.Map<net.minestom.server.entity.EquipmentSlot, net.minestom.server.item.ItemStack> armor =
                        new java.util.EnumMap<net.minestom.server.entity.EquipmentSlot,
                                net.minestom.server.item.ItemStack>(net.minestom.server.entity.EquipmentSlot.class);
                for (net.minestom.server.entity.EquipmentSlot slot : new net.minestom.server.entity.EquipmentSlot[]{
                        net.minestom.server.entity.EquipmentSlot.HELMET,
                        net.minestom.server.entity.EquipmentSlot.CHESTPLATE,
                        net.minestom.server.entity.EquipmentSlot.LEGGINGS,
                        net.minestom.server.entity.EquipmentSlot.BOOTS}) {
                    net.minestom.server.item.ItemStack s = p.getEquipment(slot);
                    armor.put(slot, s == null ? net.minestom.server.item.ItemStack.AIR : s);
                }
                net.minestom.server.network.packet.server.play.EntityEquipmentPacket packet =
                        new net.minestom.server.network.packet.server.play.EntityEquipmentPacket(p.getEntityId(), armor);
                for (Player v : viewers) {
                    if (v == p || Lobby.isBot(v)) continue;
                    try { v.sendPacket(packet); } catch (Throwable ignored) { }
                }
            }
        }
    }

    /** Ghost/spectator state: respawning dead players, eliminated players and non-team spectators. */
    @Override
    public boolean isGhost(Player p) {
        if (p == null) return false;
        UUID id = p.getUuid();
        return respawning(id) || isOut(id) || teamOf(id) == null;
    }

    /** True when this player may pick up dropped items: only playing players on the field. */
    @Override
    public boolean canPickupItem(Player p) {
        return p != null && state == State.PLAYING && teamOf(p.getUuid()) != null
                && !isOut(p.getUuid()) && !respawning(p.getUuid());
    }

    /**
     * Drops follow HypixelRecreation's Bed Wars listener: tools cannot be dropped ("You cannot drop your tools!"),
     * everything else (compass included) can; players who are not on the field (waiting lobby, ghost/spectator)
     * cannot drop at all, matching the Bukkit GameListener guard.
     */
    @Override
    public String itemDropDenial(Player p, net.minestom.server.item.ItemStack stack) {
        if (p == null) return "";
        if (state != State.PLAYING || teamOf(p.getUuid()) == null
                || isOut(p.getUuid()) || respawning(p.getUuid())) return "";
        if (stack == null) return "";
        net.minestom.server.item.Material m = stack.material();
        if (m == net.minestom.server.item.Material.WOODEN_SWORD
                || m == net.minestom.server.item.Material.WOODEN_PICKAXE
                || m == net.minestom.server.item.Material.WOODEN_AXE
                || m == net.minestom.server.item.Material.STONE_AXE
                || m == net.minestom.server.item.Material.IRON_PICKAXE
                || m == net.minestom.server.item.Material.IRON_AXE
                || m == net.minestom.server.item.Material.DIAMOND_PICKAXE
                || m == net.minestom.server.item.Material.DIAMOND_AXE) {
            return "\u00a7cYou cannot drop your tools!";
        }
        return null;
    }

    /** TNT / fireball explosion restriction: only player-placed blocks, never beds or blast-proof blocks. */
    @Override
    public boolean canExplosionBreak(net.minestom.server.coordinate.Point pos,
                                     net.minestom.server.instance.block.Block block) {
        if (state != State.PLAYING) return false;
        int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
        if (!placedBlocks.contains(key(x, y, z))) return false;
        if (bedOwnerAt(x, y, z) != null) return false;
        return !blastProof(block.name());
    }

    @Override
    public void onExplosion(net.minestom.server.instance.Instance instance,
                            java.util.List<net.minestom.server.coordinate.Point> blocks) {
        if (state != State.PLAYING || instance != arena.instance()) return;
        for (net.minestom.server.coordinate.Point pos : blocks)
            placedBlocks.remove(key(pos.blockX(), pos.blockY(), pos.blockZ()));
    }

    private static boolean blastProof(String name) {
        if (name == null) return false;
        return name.contains("stained_glass") || name.equals("minecraft:glass")
                || name.equals("glass") || name.contains("obsidian") || name.contains("end_stone");
    }

    /** Iron splitting: teammates standing on the team's forge receive a copy of an ingot picked up there. */
    @Override
    public void onForgeItemPicked(Player picker, net.minestom.server.item.ItemStack stack, String forgeTeam) {
        if (picker == null || stack == null || stack.isAir()) return;
        if (soloMode()) return;
        String team = teamOf(picker.getUuid());
        if (team == null || forgeTeam == null || !team.equalsIgnoreCase(forgeTeam)) return;
        double[] gen = arena.map().point("team." + team + ".generator");
        if (gen == null) {
            double[] spawn = arena.map().point("team." + team + ".spawn");
            if (spawn == null) return;
            gen = spawn;
        }
        int amount = stack.amount();
        if (amount <= 0) return;
        for (UUID id : new ArrayList<UUID>(teams.getOrDefault(team, java.util.Collections.<UUID>emptyList()))) {
            if (id.equals(picker.getUuid())) continue;
            Player m = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (m == null || m.getInstance() != arena.instance() || isOut(id) || respawning(id)) continue;
            Pos l = m.getPosition();
            double dx = l.x() - gen[0], dz = l.z() - gen[2], dy = l.y() - gen[1];
            if (dx * dx + dz * dz > 2.2 * 2.2 || dy <= -1 || dy >= 2.5) continue;
            net.minestom.server.item.ItemStack copy = stack.withAmount(amount);
            if (!m.getInventory().addItemStack(copy)) {
                net.minestom.server.entity.ItemEntity drop = new net.minestom.server.entity.ItemEntity(copy);
                drop.setInstance(arena.instance(), l);
            }
            BedwarsSounds.play(m, BedwarsSounds.ITEM_PICKUP);
        }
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
        String intruderTeam = teamOf(intruder.getUuid());
        for (UUID id : teams.getOrDefault(team, java.util.Collections.emptyList())) {
            Player m = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (m == null) continue;
            Titles.show(m, "\u00a7c\u00a7lTRAP TRIGGERED!", "\u00a7fYour " + trap.displayName
                    + " has been triggered!", 0, 50, 10);
            if (trap == Traps.ALARM)
                m.sendMessage(net.kyori.adventure.text.Component.text("\u00a7c\u00a7lAlarm! "
                        + feedName(intruder.getUuid()) + "\u00a77 from "
                        + TeamColors.coloredName(intruderTeam) + " Team \u00a77has entered your base!"));
            else
                m.sendMessage(net.kyori.adventure.text.Component.text("\u00a7c\u00a7lYour "
                        + trap.displayName + " \u00a77has been triggered!"));
            BedwarsSounds.play(m, BedwarsSounds.ENDERMAN_TELEPORT);
        }
        BedwarsSounds.play(intruder, BedwarsSounds.sound("minecraft:entity.enderman.teleport", 0.6f, 0.5f));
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
        if (teams.get(team).isEmpty()) eliminateTeam(team);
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
        if (modeId != null && modeId.contains("duel")) {
            String best = null;
            int fewest = Integer.MAX_VALUE;
            for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
                String k = e.getKey().toLowerCase(java.util.Locale.ROOT);
                if (!k.equals("red") && !k.equals("aqua")) continue;
                int n = e.getValue().size();
                if (n < fewest) { fewest = n; best = e.getKey(); }
            }
            if (best != null) return best;
        }
        String best = null;
        int fewest = Integer.MAX_VALUE;
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            if (e.getKey().equals("spectator")) continue;
            int n = e.getValue().size();
            if (n < fewest) { fewest = n; best = e.getKey(); }
        }
        return best;
    }

    /** Headless fixture join: put a raw UUID straight on the emptiest team. */
    public String join(UUID player) {
        String existing = teamOf(player);
        if (existing != null) return existing;
        if (waiting.contains(player)) return "";
        String team = nextTeam();
        if (team == null) return null;
        teams.get(team).add(player);
        return team;
    }

    /**
     * Real join path (Bukkit BedwarsGame.addPlayer): only while waiting/counting down and below the cap, stand the
     * player in the waiting lobby, broadcast the join line and update the board. They are not put on a team until
     * the game starts (assignWaitingTeams), exactly like Bukkit.
     *
     * @return "" while waiting, the team name if the game is already running, or null when the join was refused
     */
    public String join(Player player) {
        return joinInternal(player, false);
    }

    private String joinInternal(Player player, boolean allowPrivate) {
        if (player == null) return null;
        UUID id = player.getUuid();
        String existing = teamOf(id);
        if (existing != null) return existing;
        if (waiting.contains(id)) return "";
        if (finished) return null;
        // Bukkit addPlayer only accepts a waiting/starting game; a started game refuses new joins
        if (state != State.WAITING && state != State.COUNTDOWN) return null;
        if (privateCode != null && !allowPrivate) return null;
        if (!BotSeats.make(this, player)) return null;
        for (BedwarsGame other : new ArrayList<BedwarsGame>(LIVE)) {
            if (other == this) continue;
            if (other.waiting.contains(id) || other.teamOf(id) != null) other.leave(id);
        }
        waiting.add(id);
        player.closeInventory();
        player.getInventory().clear();
        player.clearEffects();
        player.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE);
        player.setAllowFlying(false);
        player.setFlying(false);
        player.setHealth(20f);
        player.setFireTicks(0);
        player.setLevel(0);
        player.setExp(0f);
        keepFoodFull(player);
        player.setFoodSaturation(5f);
        player.setVelocity(net.minestom.server.coordinate.Vec.ZERO);
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(player);
        Pos lobby = waitingLobbyPos();
        if (player.getInstance() != arena.instance()) player.setInstance(arena.instance(), lobby);
        else player.teleport(lobby);
        player.getInventory().setItemStack(8, net.minestom.server.item.ItemStack
                .of(net.minestom.server.item.Material.RED_BED)
                .withCustomName(net.kyori.adventure.text.Component.text(
                        "\u00a7c\u00a7lReturn to Lobby \u00a77(Right Click)"))
                .withLore(net.kyori.adventure.text.Component.text(
                        "\u00a77Right-click to leave to the lobby!")));
        broadcast(rankColor(player) + player.getUsername() + "\u00a7e has joined (\u00a7b"
                + totalPlayers() + "\u00a7e/\u00a7b" + maxPlayers() + "\u00a7e)!");
        refreshNpcs();
        showHologramsTo(player);
        showToEveryone(player);
        for (Player o : arena.instance().getPlayers()) {
            if (o != player && hiddenFromAll.contains(o.getUuid())) applyVisibility(o);
        }
        updateWaitingBoards();
        return "";
    }

    private static String rankColor(Player p) {
        try {
            Rank r = Profiles.get(p).rank;
            return r == null ? "\u00a77" : r.color;
        } catch (Throwable t) {
            return "\u00a77";
        }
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
        return onTop(new Pos(p[0], p[1], p[2], facing(p), 0f));
    }

    /** The way a team spawn looks; towards the middle of the teams on a map whose spawns all lack a direction. */
    private float facing(double[] spawn) {
        double x = 0, z = 0;
        int n = 0;
        for (String team : teams.keySet()) {
            double[] p = arena.map().point("team." + team + ".spawn");
            if (p == null) continue;
            if (p[3] != 0) return (float) spawn[3];
            x += p[0]; z += p[2]; n++;
        }
        return n < 2 ? 0f : (float) Math.toDegrees(Math.atan2(spawn[0] - x / n, z / n - spawn[2]));
    }

    /** Map spawns are whole blocks; where a slab or a stair fills that cell, stand on it instead of stuck inside it. */
    private Pos onTop(Pos at) {
        for (int i = 0; i < 2 && arena.instance().isChunkLoaded(at); i++) {
            net.minestom.server.instance.block.Block b = arena.instance().getBlock(at);
            double top = b.air() ? 0 : at.blockY() + b.collisionShape().relativeEnd().y();
            if (at.y() >= top) return at;
            at = at.withY(top);
        }
        return at;
    }

    /**
     * Take a player off the field.
     *
     * <p>If that was the last player of a team whose bed is already gone, the team is out - the same rule that runs
     * when a bed breaks. Without the check here, the last player of a bedless team could leave and the team would
     * still count as alive, so a game could never reach a winner.
     */
    public void leave(UUID player) {
        Player left = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(player);
        if (left != null) health.removeViewer(left);
        boolean waitingState = state == State.WAITING || state == State.COUNTDOWN;
        boolean wasWaiting = waiting.remove(player);
        String wasTeam = teamOf(player);
        boolean wasOut = out.contains(player) || isOut(player);
        boolean playing = state == State.PLAYING;
        boolean keepTeam = disconnecting.remove(player);
        String tag = playing && wasTeam != null ? feedName(player) : null;
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            if (!e.getValue().remove(player)) continue;
            if (playing && !wasOut) broadcastAlive(tag + "\u00a77 disconnected.");
            if (e.getValue().isEmpty()) {
                if (playing) { if (!keepTeam) eliminateTeam(e.getKey()); }
                else if (!bedsAlive.contains(e.getKey())) eliminated.add(e.getKey());
            }
        }
        if (waitingState && (wasWaiting || wasTeam != null)) {
            String name = left != null ? left.getUsername() : Profiles.get(player).name;
            String color = left != null ? rankColor(left) : "\u00a77";
            broadcast(color + name + "\u00a7e has quit!");
        }
        out.remove(player);
        respawnAt.remove(player);
        lastRespawnSecond.remove(player);
        respawnBodies.remove(player);
        trackers.remove(player);
        if (left != null && board != null) board.hide(left);
        if (waitingState) updateWaitingBoards();
        checkWin();
        // the queue does not lead into a private game, so an empty one is of no use to anybody
        if (waitingState && privateCode != null && totalPlayers() == 0) shutdown();
    }

    public int totalPlayers() {
        int n = waiting.size();
        for (List<UUID> list : teams.values()) n += list.size();
        return n;
    }

    private int eventTime(int i) { return (int) Math.round(EVENT_TIMES[i] * BedwarsSettings.get().efTimelineScale()); }

    /** True for 3v3v3v3 / 4v4v4v4 pricing (the maps with four teams or fewer). */
    public boolean bigMode() { return teams.size() <= 4; }

    @Override public int startsIn() { return state == State.COUNTDOWN ? Math.max(0, countdown) : -1; }

    /** Players needed before the countdown starts: the configured minimum or Hypixel's half-lobby rule. */
    @Override public int minPlayers() {
        BedwarsSettings s = BedwarsSettings.get();
        int cap = maxPlayers();
        if (s.minPlayers > 0) return Math.min(s.minPlayers, cap);
        if (modeId != null) return Math.max(2, cap / 2);
        return MIN_PLAYERS;
    }

    /** The mode's player cap (or the map's team count when no mode is set). */
    public int maxPlayers() {
        int base;
        if (modeId != null) {
            GameModes.Mode m = GameModes.byId(modeId);
            base = m != null ? m.maxPlayers() : Math.max(1, teams.size());
        } else base = Math.max(1, teams.size());
        return privateCap > 0 ? Math.min(base, privateCap) : base;
    }

    @Override public String privateCode() { return privateCode; }
    @Override public int playerCap() { return maxPlayers(); }
    @Override public void makePrivate(String code, int cap) {
        this.privateCode = code == null || code.isBlank() ? null : code.trim().toUpperCase(java.util.Locale.ROOT);
        this.privateCap = Math.max(0, cap);
    }

    /** Join a private game with its invite code (Bukkit /joincode). */
    public String joinWithCode(Player player, String code) {
        if (privateCode == null) return join(player);
        if (code == null || !privateCode.equalsIgnoreCase(code.trim())) return null;
        return joinInternal(player, true);
    }

    /**
     * Bukkit waitingSecond(): runs once a second while WAITING/COUNTDOWN. Starts the countdown at the minimum,
     * cancels it when the lobby drops below the minimum, snaps a full lobby to the full-countdown, and marks the
     * countdown down each second.
     */
    private void waitingSecond() {
        int n = totalPlayers(), min = minPlayers();
        BedwarsSettings s = BedwarsSettings.get();
        if (state == State.WAITING) {
            if (n >= min && n > 0) {
                setState(State.COUNTDOWN);
                int seconds = n >= maxPlayers()
                        ? Math.min(s.efCountdown(), s.efFullCountdown()) : s.efCountdown();
                countdown = Math.max(1, seconds) * 20;
                announceCountdown();
            }
        } else if (state == State.COUNTDOWN) {
            if (n < min) {
                setState(State.WAITING);
                countdown = -1;
                broadcast("\u00a7cWe don't have enough players! Start cancelled.");
                for (Player p : gamePlayers()) {
                    Titles.show(p, "\u00a7cWaiting for more players...", "", 0, 40, 10);
                    BedwarsSounds.play(p, BedwarsSounds.NOTE_STICKS);
                }
            } else {
                int remaining = Math.max(0, (int) Math.ceil(countdown / 20.0));
                if (n >= maxPlayers() && remaining > s.efFullCountdown()) {
                    countdown = Math.max(1, s.efFullCountdown()) * 20;
                } else {
                    countdown -= 20;
                }
                if (countdown <= 0 && BotSeats.coming(this)) countdown = 1;
                if (countdown <= 0) {
                    countdown = 0;
                    forceStart();
                    return;
                }
                announceCountdown();
            }
        }
        updateWaitingBoards();
    }

    /**
     * Bukkit assignTeams(): shuffle the waiting players at start and spread them over only as many teams as the
     * player count needs, respecting the mode's team size; a duel is RED against AQUA in join order.
     */
    private void assignWaitingTeams() {
        if (waiting.isEmpty() || teams.isEmpty()) return;
        List<UUID> came = new ArrayList<UUID>(waiting), list = new ArrayList<UUID>(waiting);
        waiting.clear();
        if (modeId != null && modeId.contains("duel")) {
            List<String> duel = new ArrayList<String>();
            for (String t : teams.keySet()) if (t.equalsIgnoreCase("red") || t.equalsIgnoreCase("aqua")) duel.add(t);
            int i = 0;
            for (UUID id : list) {
                if (i >= duel.size()) break;
                teams.get(duel.get(i++)).add(id);
            }
            return;
        }
        java.util.Collections.shuffle(list);
        GameModes.Mode mode = modeId == null ? null : GameModes.byId(modeId);
        int teamSize = mode != null ? Math.max(1, mode.teamSize()) : 1;
        // two teams at least: a few friends in a private game would all be on one, with nobody against them
        int used = Math.min(teams.size(), Math.max(Math.min(2, list.size()), (int) Math.ceil(list.size() / (double) teamSize)));
        List<String> names = new ArrayList<String>(teams.keySet());
        if (teamSize > 1 && privateCode == null) {
            // those who come together play together: real players share a team in the order they came, bots fill up
            List<UUID> real = new ArrayList<UUID>(came);
            real.removeIf(id -> !list.contains(id) || Lobby.isBot(net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id)));
            list.removeAll(real);
            java.util.Collections.shuffle(names);
            // nobody else there: two sides
            int seats = list.isEmpty() ? Math.min(teamSize, (real.size() + 1) / 2) : teamSize;
            for (int n = 0; n < real.size(); n++) {
                String at = names.get(Math.min(used - 1, n / seats));
                teams.get(at).add(real.get(n));
            }
        }
        for (UUID id : list) {
            // the emptiest of the teams that play, and when all of those are full the emptiest of all
            String pick = null;
            for (String cand : names.subList(0, used))
                if (teams.get(cand).size() < teamSize && (pick == null || teams.get(cand).size() < teams.get(pick).size())) pick = cand;
            if (pick == null) for (String cand : names)
                if (pick == null || teams.get(cand).size() < teams.get(pick).size()) pick = cand;
            if (pick != null) teams.get(pick).add(id);
        }
    }

    private void updateWaitingBoards() {
        if (board != null) board.update();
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
        if (state == State.PLAYING) return;
        assignWaitingTeams();
        setState(State.PLAYING);
        countdown = -1;
        playStartTick = ticks;
        hideWaitingBox();
        enderChests.clear();
        refreshNpcs();
        // Teams with no players at start lose their bed immediately, like Bukkit's participated check. Headless
        // fixtures that join by raw UUID (no online Player) keep every map team on the field.
        boolean anyOnline = false;
        for (List<UUID> list : teams.values())
            for (UUID id : list)
                if (MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id) != null) anyOnline = true;
        if (!anyOnline) {
            participated.addAll(teams.keySet());
        } else {
            for (String team : teams.keySet()) {
                boolean has = false;
                for (UUID id : teams.get(team))
                    if (MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id) != null) { has = true; break; }
                if (has) participated.add(team);
                else {
                    eliminated.add(team);
                    if (bedsAlive.remove(team)) clearBedBlocks(team);
                }
            }
        }
        java.util.List<Player> all = new ArrayList<Player>(gamePlayers());
        for (Player p : all) if (!Lobby.isBot(p)) health.addViewer(p, all);
        if (isDream("rush")) {
            for (String team : teams.keySet()) {
                grantUpgrade(team, Upgrades.SHARPNESS, 1);
                grantUpgrade(team, Upgrades.PROTECTION, 1);
                grantUpgrade(team, Upgrades.HASTE, 1);
                grantUpgrade(team, Upgrades.HEAL_POOL, 1);
                grantUpgrade(team, Upgrades.CUSHIONED_BOOTS, 1);
                grantUpgrade(team, Upgrades.FORGE, 2);
                for (TeamForge f : forges) if (f.team().equals(team)) f.setLevel(2);
            }
            for (MidGenerator g : midGenerators) g.setTier(3);
            broadcast("\u00a7e\u00a7lRUSH! \u00a7fEverything is upgraded at the start!");
        }
        if (isDream("swappage")) {
            nextSwapSecond = 60 + java.util.concurrent.ThreadLocalRandom.current().nextInt(180);
        }
        // the spawn kit goes in when the game begins, on the team spawn
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            for (UUID id : e.getValue()) {
                net.minestom.server.entity.Player p = playerById(id);
                if (p == null) continue;
                p.closeInventory();
                p.getInventory().clear();
                p.clearEffects();
                p.setInvisible(false);
                p.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
                p.setAllowFlying(false);
                p.setFlying(false);
                p.setHealth(20f);
                keepFoodFull(p);
                Pos spawn = teamSpawn(e.getKey());
                if (spawn != null) {
                    if (p.getInstance() != arena.instance()) p.setInstance(arena.instance(), spawn);
                    else p.teleport(spawn);
                }
                BedwarsKits.apply(this, e.getKey(), id, p.getInventory());
                applyTeamEffects(p);
                if (isDream("lucky")) {
                    p.getInventory().addItemStack(LuckyBlocks.item());
                    luckyGiven++;
                }
            }
        }
        sendStartMessage();
        if (board != null) board.update();
    }

    private void sendStartMessage() {
        String bar = "\u00a7a\u00a7l" + "\u25ac".repeat(80);
        String[] lines = {
                bar,
                center("\u00a7f\u00a7lBed Wars"),
                "",
                center("\u00a7e\u00a7lProtect your bed and destroy the enemy beds."),
                center("\u00a7e\u00a7lUpgrade yourself and your team by collecting"),
                center("\u00a7e\u00a7lIron, Gold, Emerald and Diamond from generators"),
                center("\u00a7e\u00a7lto access powerful upgrades."),
                "",
                bar
        };
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            for (String l : lines) p.sendMessage(net.kyori.adventure.text.Component.text(l));
        }
    }

    private static String center(String msg) {
        int px = 0;
        boolean code = false, bold = false;
        for (char c : msg.toCharArray()) {
            if (c == '\u00a7') { code = true; continue; }
            if (code) {
                code = false;
                char l = Character.toLowerCase(c);
                if (l == 'l') bold = true;
                else if (l == 'r' || (l >= '0' && l <= '9') || (l >= 'a' && l <= 'f')) bold = false;
                continue;
            }
            int w;
            switch (c) {
                case 'i': case '!': case ',': case '.': case ':': case ';': case '|': case '\'': w = 1; break;
                case 'l': case '`': w = 2; break;
                case 'I': case 't': case '[': case ']': case ' ': case '"': w = 3; break;
                case 'f': case 'k': case '(': case ')': case '{': case '}': case '<': case '>': case '*': w = 4; break;
                case '@': case '~': w = 6; break;
                default: w = c > 127 ? 7 : 5;
            }
            px += w + (bold ? 2 : 1);
        }
        int spaces = Math.max(0, (154 - px / 2) / 4);
        return " ".repeat(spaces) + msg;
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
        for (Player p : arena.instance().getPlayers()) keepFoodFull(p);
        if (state == State.WAITING || state == State.COUNTDOWN) {
            if (ticks % 20 == 0) {
                waitingSecond();
                // waitingSecond() may have just started the game (players are now on their islands): stop here
                // this tick, like Bukkit's switch break.
                if (state != State.WAITING && state != State.COUNTDOWN) return;
            }
            if (ticks % 10 == 0) {
                Pos wl = waitingLobbyPos();
                for (Player p : gamePlayers()) {
                    if (p.getPosition().y() < wl.y() - 25) p.teleport(wl);
                }
            }
            return;
        }
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        if (state == State.PLAYING) {
            if (!isDream("one_block")) for (TeamForge f : forges) f.tick();
            if (ticks % 5 == 0) {
                checkTraps();
                checkVoid();
                tickInvisibilityArmor();
            }
            if (!isDream("one_block")) for (MidGenerator g : midGenerators) g.animate(ticks);
            tickRespawns();
            dragons.tick();
            if (ticks % 10 == 0) {
                for (Player p : gamePlayers()) normalizeInventory(p);
                java.util.List<Player> visible = new ArrayList<Player>();
                for (Player p : gamePlayers())
                    if (!isOut(p.getUuid()) && !respawning(p.getUuid())) visible.add(p);
                health.update(gamePlayers(), visible);
            }
            if (ticks % 2 == 0) updateNpcLook();
            if (ticks % 20 == 0) {
                anchorNpcs();
                healPools();
                simulateElements();
                if (!isDream("one_block")) for (MidGenerator g : midGenerators) g.second(arena.instance());
                timeline();
                if (state != State.PLAYING) return;
                dreamSecond();
            }
            if (ticks % 40 == 0) {
                for (Player p : gamePlayers()) applyTeamEffects(p);
                updateTrackers();
            }
        } else if (state == State.ENDING) {
            dragons.tick();
            endingTick();
        }
    }

    private void endingTick() {
        boolean showFireworks = ticks % 20 == 0 && champion != null
                && endAt - ticks > (BedwarsSettings.get().efEndSeconds() - 6) * 20L;
        if (showFireworks) {
            for (UUID id : teams.getOrDefault(champion, java.util.Collections.emptyList())) {
                Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (p == null || p.getInstance() != arena.instance()) continue;
                try {
                    arena.instance().sendGroupedPacket(new net.minestom.server.network.packet.server.play.ParticlePacket(
                            net.minestom.server.particle.Particle.FIREWORK, p.getPosition().x(),
                            p.getPosition().y() + 1.5, p.getPosition().z(), 0.4f, 0.4f, 0.4f, 0.05f, 20));
                    BedwarsSounds.play(p, BedwarsSounds.NOTE_PLING);
                } catch (Throwable ignored) { }
            }
        }
        if (!finished && endAt > 0 && ticks >= endAt) finishOnce();
    }

    private void checkVoid() {
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            for (UUID id : new ArrayList<UUID>(e.getValue())) {
                Player p = playerById(id);
                if (p == null || p.getInstance() != arena.instance()) continue;
                if (p.getPosition().y() < 0) {
                    if (respawning(id)) {          // a ghost that flew down there is not a second death
                        p.teleport(spectatorSpawn());
                        continue;
                    }
                    if (isDream("voidless")) {
                        Pos back = teamSpawn(e.getKey());
                        if (back != null) p.teleport(back);
                        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
                        p.setVelocity(net.minestom.server.coordinate.Vec.ZERO);
                        p.sendMessage(net.kyori.adventure.text.Component.text(
                                "\u00a7eThe void is closed in Voidless mode!"));
                        continue;
                    }
                    boolean respawn = handleDeath(p);
                    if (respawn) {
                        enterGhost(p);
                        String[] title = Titles.death(respawnSecondsLeft(id));
                        Titles.show(p, title[0], title[1], 0, 30, 0);
                    } else {
                        makeSpectator(p);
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
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            Titles.show(p, "\u00a7c\u00a7lBED DESTROYED!", "\u00a7fAll beds have been destroyed!", 10, 60, 20);
            BedwarsSounds.play(p, BedwarsSounds.ENDERDRAGON_GROWL);
        }
    }

    private void suddenDeath() {
        broadcast("");
        broadcast("\u00a7c\u00a7lSUDDEN DEATH \u00a77- \u00a7fThe Ender Dragons have been unleashed!");
        for (String team : aliveTeams()) {
            int n = upgradeLevel(team, Upgrades.DRAGON_BUFF) > 0 ? 2 : 1;
            broadcast(center(TeamColors.coloredName(team) + "\u00a77 - \u00a76+" + n
                    + (n == 1 ? " Dragon" : " Dragons")));
        }
        broadcast("");
        dragons.spawnAll();
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            Titles.show(p, "\u00a7cSudden Death", "", 10, 50, 20);
            BedwarsSounds.play(p, BedwarsSounds.ENDERDRAGON_GROWL);
        }
    }

    private List<Player> gamePlayers() {
        List<Player> out = new ArrayList<Player>();
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getInstance() == arena.instance()) out.add(p);
        return out;
    }

    private void broadcast(String line) {
        boolean waitingState = state == State.WAITING || state == State.COUNTDOWN;
        for (Player p : gamePlayers())
            if (waitingState || !Lobby.isBot(p)) p.sendMessage(net.kyori.adventure.text.Component.text(line));
    }

    private void checkWin() {
        if (state != State.PLAYING) return;
        java.util.Set<String> alive = aliveTeams();
        if (alive.size() == 1) {
            // a disconnected player's empty team is kept alive while its /rejoin slot is open, so the game must
            // not end underneath them (Bukkit rejoin keeps the match running for the disconnect grace window)
            String only = alive.iterator().next();
            List<UUID> members = teams.get(only);
            if ((members == null || members.isEmpty()) && rejoinTeams.containsValue(only)) return;
        }
        if (alive.size() <= 1) endGame(alive.isEmpty() ? null : alive.iterator().next());
    }

    private void endGame(String winnerTeam) {
        if (state == State.ENDING) return;
        champion = winnerTeam;
        setState(State.ENDING);
        endAt = ticks + BedwarsSettings.get().efEndSeconds() * 20L;
        dragons.clear();
        GameModes.Mode mode = modeId != null ? GameModes.byId(modeId) : null;
        if (mode == null) mode = GameModes.byId(teams.size() <= 4 ? "bedwars_four_four" : "bedwars_eight_one");
        sendEndSummary();
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            boolean won = winnerTeam != null && winnerTeam.equals(teamOf(p.getUuid()));
            if (mode != null) net.h2020.api.core.PlayAgainFlow.record(p, mode, arena.map().name());
            if (won) {
                Titles.show(p, "\u00a76\u00a7lVICTORY!", "", 5, 80, 20);
                Cosmetics.victoryDance(p);
            } else {
                Titles.show(p, "\u00a7c\u00a7lGAME OVER!", "", 5, 80, 20);
            }
            sendRewards(p, won);
            net.h2020.api.core.PlayAgainFlow.giveAndPrompt(p, won, true);
        }
    }

    private String nameOf(UUID id) {
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        return p == null ? "Unknown" : p.getUsername();
    }

    private void sendEndSummary() {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        String bar = "\u00a7a\u00a7l" + "\u25ac".repeat(80);
        lines.add(bar);
        lines.add(center("\u00a7f\u00a7lBed Wars"));
        lines.add("");
        if (champion != null) {
            StringBuilder names = new StringBuilder();
            for (UUID id : teams.getOrDefault(champion, java.util.Collections.<UUID>emptyList())) {
                Player m = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (names.length() > 0) names.append("\u00a77, ");
                names.append(m == null ? "\u00a77" + nameOf(id) : rankName(m));
            }
            if (soloMode()) lines.add(center("\u00a7eWinner \u00a77- " + names));
            else lines.add(center(TeamColors.coloredName(champion) + "\u00a77 - " + names));
        } else {
            lines.add(center("\u00a7eWinner \u00a77- \u00a7cNone"));
        }
        lines.add("");
        java.util.List<UUID> killers = new java.util.ArrayList<UUID>(stats.keySet());
        killers.removeIf(id -> !teams.values().stream().anyMatch(l -> l.contains(id) || out.contains(id)));
        killers.sort((a, b) -> (stats(b)[KILLS] + stats(b)[FINAL_KILLS])
                - (stats(a)[KILLS] + stats(a)[FINAL_KILLS]));
        String[] place = {"\u00a7e\u00a7l1st Killer", "\u00a76\u00a7l2nd Killer", "\u00a7c\u00a7l3rd Killer"};
        int shown = 0;
        for (UUID id : killers) {
            int[] st = stats(id);
            if (shown >= 3 || st[KILLS] + st[FINAL_KILLS] <= 0) break;
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            lines.add(center(place[shown] + "\u00a77 - " + (p == null ? nameOf(id) : rankName(p))
                    + "\u00a77 - " + (st[KILLS] + st[FINAL_KILLS])));
            shown++;
        }
        if (shown > 0) lines.add("");
        lines.add(bar);
        for (Player p : gamePlayers()) {
            if (Lobby.isBot(p)) continue;
            for (String l : lines) p.sendMessage(net.kyori.adventure.text.Component.text(l));
        }
    }

    private void sendRewards(Player p, boolean won) {
        int[] st = stats(p.getUuid());
        p.sendMessage(net.kyori.adventure.text.Component.text(""));
        if (won) p.sendMessage(net.kyori.adventure.text.Component.text("\u00a76+"
                + (soloMode() ? 50 : 100) + " coins! (Win)"));
        if (st[KILLS] > 0) p.sendMessage(net.kyori.adventure.text.Component.text("\u00a76+"
                + (st[KILLS] * 10) + " coins! (Kills)"));
        if (st[FINAL_KILLS] > 0) p.sendMessage(net.kyori.adventure.text.Component.text("\u00a76+"
                + (st[FINAL_KILLS] * 20) + " coins! (Final Kills)"));
        if (st[BEDS_BROKEN] > 0) p.sendMessage(net.kyori.adventure.text.Component.text("\u00a76+"
                + (st[BEDS_BROKEN] * 20) + " coins! (Beds Broken)"));
        int minutes = Math.max(1, (int) (elapsedSeconds() / 60));
        p.sendMessage(net.kyori.adventure.text.Component.text("\u00a7b+"
                + (minutes * 5 + (won ? 50 : 0)) + " Bed Wars Experience (Time Played)"));
    }

    /** Ten seconds after the end screen, send everyone back to the lobby. */
    private void finishOnce() {
        finished = true;
        removeNpcs();
        removeHolograms();
        health.clear();
        for (UUID id : rejoinTeams.keySet()) Profiles.setPlayerData(id, "bedwars.rejoin", null);
        rejoinTeams.clear();
        for (Player p : gamePlayers()) Lobby.send(p, Lobby.BEDWARS);
        stop();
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

    /** A bucket is used up here. */
    @Override public boolean keepsBuckets() { return false; }

    private static boolean inBox(double[] c, double x, int y, double z, double r, double dyMin, double dyMax) {
        return x >= c[0] - r && x <= c[0] + r && z >= c[2] - r && z <= c[2] + r
                && y >= c[1] + dyMin && y <= c[1] + dyMax;
    }

    @Override
    public void onBlockPlaced(Player player, net.minestom.server.coordinate.BlockVec pos,
                              net.minestom.server.instance.block.Block block) {
        if (state == State.PLAYING && player != null && teamOf(player.getUuid()) != null)
            placedBlocks.add(key(pos.blockX(), pos.blockY(), pos.blockZ()));
        if (block == null) return;
        String n = block.name();
        if ("minecraft:chest".equals(n) || "minecraft:trapped_chest".equals(n)) {
            // a placed chest is a real container bound to its block position (empty; a broken one was removed)
            if (chestHandler.getAt(pos.blockX(), pos.blockY(), pos.blockZ()) == null)
                chestHandler.putIfAbsent(pos.blockX(), pos.blockY(), pos.blockZ(),
                        new net.minestom.server.inventory.Inventory(
                                net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "Chest"));
            bindChestAt(pos.blockX(), pos.blockY(), pos.blockZ());
        }
        if (n.contains("fire") && !n.contains("firework")) fireLife.putIfAbsent(pos, 20);
        else if (n.startsWith("minecraft:lava") || n.endsWith(":lava")) lavaDepth.putIfAbsent(pos, 0);
        else if (n.startsWith("minecraft:water") || n.endsWith(":water")) waterBlocks.add(pos);
    }

    private static boolean isFireBlock(String n) {
        return n != null && (n.equals("minecraft:fire") || n.endsWith(":fire"));
    }

    private static boolean isLavaBlock(String n) {
        return n != null && (n.startsWith("minecraft:lava") || n.endsWith(":lava"));
    }

    private static boolean isWaterBlock(String n) {
        return n != null && (n.startsWith("minecraft:water") || n.endsWith(":water"));
    }

    private static boolean flammable(String n) {
        if (n == null) return false;
        return n.contains("wool") || n.contains("planks") || n.contains("log") || n.contains("wood")
                || n.contains("fence") || n.contains("ladder") || n.contains("leaves") || n.contains("carpet")
                || n.contains("hay") || n.contains("bookshelf") || n.contains("tnt");
    }

    private static final int[][] SIDE4 = { {1,0,0}, {-1,0,0}, {0,0,1}, {0,0,-1} };

    /**
     * Fire/lava spread, ignition, burn damage and decay once a second while playing. Minestom does not run the
     * vanilla block-update fluid/fire ticks, so placed fire, lava and water are tracked and simulated here.
     */
    /** Public hook for the selftest: run one second of the fire/lava/water simulation without ticking the game. */
    public void tickElements() { simulateElements(); }

    private void simulateElements() {
        net.minestom.server.instance.Instance inst = arena.instance();
        java.util.List<net.minestom.server.entity.Player> players = gamePlayers();
        // fire: burn entities standing in it, spread to adjacent flammable blocks, decay when done or doused
        for (net.minestom.server.coordinate.BlockVec p :
                new java.util.ArrayList<>(fireLife.keySet())) {
            Integer left = fireLife.get(p);
            String curName = inst.getBlock(p).name();
            if (left == null) continue;
            if (!isFireBlock(curName)) { fireLife.remove(p); continue; }
            left = left - 1;
            boolean doused = false;
            for (int[] d : SIDE4) {
                String nb = inst.getBlock(p.blockX() + d[0], p.blockY() + d[1], p.blockZ() + d[2]).name();
                if (isWaterBlock(nb)) { doused = true; break; }
                if (flammable(nb) && (left % 4 == 0)) {
                    net.minestom.server.coordinate.BlockVec np =
                            new net.minestom.server.coordinate.BlockVec(p.blockX() + d[0], p.blockY() + d[1],
                                    p.blockZ() + d[2]);
                    inst.setBlock(np, net.minestom.server.instance.block.Block.fromKey("minecraft:fire"));
                    fireLife.put(np, 16);
                    left = left - 20;
                }
            }
            if (doused || left <= 0) {
                inst.setBlock(p, net.minestom.server.instance.block.Block.AIR);
                fireLife.remove(p);
                continue;
            }
            fireLife.put(p, left);
            for (net.minestom.server.entity.Player pl : players) {
                if (state != State.PLAYING || isOut(pl.getUuid())) continue;
                Pos pp = pl.getPosition();
                if (pp.blockX() == p.blockX() && pp.blockZ() == p.blockZ()
                        && (pp.blockY() == p.blockY() || pp.blockY() + 1 == p.blockY())) {
                    try {
                        pl.damage(new net.minestom.server.entity.damage.Damage(
                                net.minestom.server.registry.RegistryKey.of("minecraft:in_fire"),
                                null, null, p, 1.0f));
                    } catch (Throwable ignored) { }
                }
            }
        }
        // lava: flow up to 3 cells, ignite adjacent flammables and burn nearby players
        for (net.minestom.server.coordinate.BlockVec p :
                new java.util.ArrayList<>(lavaDepth.keySet())) {
            Integer depth = lavaDepth.get(p);
            if (depth == null) continue;
            if (!isLavaBlock(inst.getBlock(p).name())) { lavaDepth.remove(p); continue; }
            for (int[] d : SIDE4) {
                int nx = p.blockX() + d[0], ny = p.blockY() + d[1], nz = p.blockZ() + d[2];
                String nb = inst.getBlock(nx, ny, nz).name();
                if (flammable(nb)) {
                    net.minestom.server.coordinate.BlockVec fp =
                            new net.minestom.server.coordinate.BlockVec(nx, ny, nz);
                    inst.setBlock(fp, net.minestom.server.instance.block.Block.fromKey("minecraft:fire"));
                    fireLife.putIfAbsent(fp, 20);
                }
            }
            if (depth < 3) {
                int belowY = p.blockY() - 1;
                net.minestom.server.instance.block.Block below = inst.getBlock(p.blockX(), belowY, p.blockZ());
                if (below.air()) {
                    flowLava(inst, p.blockX(), belowY, p.blockZ(), depth + 1);
                } else {
                    for (int[] d : SIDE4) {
                        int nx = p.blockX() + d[0], nz = p.blockZ() + d[2];
                        net.minestom.server.instance.block.Block nb = inst.getBlock(nx, p.blockY(), nz);
                        if (nb.air() && (inst.getBlock(nx, belowY, nz).solid() || depth >= 1))
                            flowLava(inst, nx, p.blockY(), nz, depth + 1);
                    }
                }
            }
            for (net.minestom.server.entity.Player pl : gamePlayers()) {
                if (state != State.PLAYING || isOut(pl.getUuid())) continue;
                Pos pp = pl.getPosition();
                if (Math.abs(pp.x() - (p.blockX() + 0.5)) <= 0.8 && Math.abs(pp.z() - (p.blockZ() + 0.5)) <= 0.8
                        && pp.y() >= p.blockY() - 0.2 && pp.y() <= p.blockY() + 1.0) {
                    try {
                        pl.damage(new net.minestom.server.entity.damage.Damage(
                                net.minestom.server.registry.RegistryKey.of("minecraft:lava"),
                                null, null, p, 2.0f));
                    } catch (Throwable ignored) { }
                }
            }
        }
        // water: douse touching fire (how it flows is in Liquids)
        for (net.minestom.server.coordinate.BlockVec p : new java.util.ArrayList<>(waterBlocks)) {
            if (!isWaterBlock(inst.getBlock(p).name())) { waterBlocks.remove(p); continue; }
            for (int[] d : SIDE4) {
                net.minestom.server.coordinate.BlockVec fp =
                        new net.minestom.server.coordinate.BlockVec(p.blockX() + d[0], p.blockY() + d[1],
                                p.blockZ() + d[2]);
                if (isFireBlock(inst.getBlock(fp).name())) {
                    inst.setBlock(fp, net.minestom.server.instance.block.Block.AIR);
                    fireLife.remove(fp);
                }
            }
        }
    }

    private void flowLava(net.minestom.server.instance.Instance inst, int x, int y, int z, int depth) {
        net.minestom.server.coordinate.BlockVec np = new net.minestom.server.coordinate.BlockVec(x, y, z);
        if (lavaDepth.size() > 80 || !inst.getBlock(x, y, z).air()) return;
        inst.setBlock(np, net.minestom.server.instance.block.Block.fromKey("minecraft:lava"));
        lavaDepth.put(np, depth);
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
        BlockDrops.drop(player, arena.instance(), pos, block);
        if (block != null && ("minecraft:chest".equals(block.name())
                || "minecraft:trapped_chest".equals(block.name()))) {
            int x = pos.blockX(), y = pos.blockY(), z = pos.blockZ();
            net.minestom.server.inventory.Inventory inv = chestHandler.remove(x, y, z);
            teamChestBlocks.entrySet().removeIf(e -> {
                Pos p = e.getValue();
                return p.blockX() == x && p.blockY() == y && p.blockZ() == z;
            });
            // Spigot drops a broken chest's contents; mirror that with item entities at the block.
            if (inv != null) {
                for (net.minestom.server.item.ItemStack st : inv.getItemStacks()) {
                    if (st == null || st.isAir()) continue;
                    try {
                        net.minestom.server.entity.ItemEntity drop =
                                new net.minestom.server.entity.ItemEntity(st);
                        drop.setPickupDelay(java.time.Duration.ofMillis(500));
                        drop.setInstance(arena.instance(), new Pos(x + 0.5, y + 0.5, z + 0.5));
                    } catch (Throwable ignored) { }
                }
                inv.clear();
            }
        }
    }

    public boolean isPlaced(int x, int y, int z) { return placedBlocks.contains(key(x, y, z)); }
    public int placedBlockCount() { return placedBlocks.size(); }

    // ---------------------------------------------------------------- dream modes

    private void grantUpgrade(String team, Upgrades upgrade, int level) {
        if (!teams.containsKey(team)) return;
        upgradeLevels.computeIfAbsent(team, k -> new java.util.EnumMap<Upgrades, Integer>(Upgrades.class))
                .put(upgrade, level);
        if (upgrade == Upgrades.FORGE)
            for (TeamForge f : forges) if (f.team().equals(team)) f.setLevel(level);
    }

    /** Once a second while playing: Dream mode clocks. */
    private void dreamSecond() {
        int sec = (int) elapsedSeconds();
        if (isDream("one_block")) oneBlockSecond(sec);
        if (isDream("swappage")) {
            if (nextSwapSecond <= 0) nextSwapSecond = sec + 60 + java.util.concurrent.ThreadLocalRandom.current().nextInt(180);
            if (sec >= nextSwapSecond) {
                swappageSwap();
                nextSwapSecond = sec + 60 + java.util.concurrent.ThreadLocalRandom.current().nextInt(180);
            }
        }
        if (isDream("lucky") && sec > 0 && sec % 30 == 0) {
            for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) {
                if (isOut(p.getUuid()) || teamOf(p.getUuid()) == null) continue;
                p.getInventory().addItemStack(LuckyBlocks.item());
                luckyGiven++;
            }
        }
    }

    /** One Block: loot every 5/4/3/1 seconds (changes at 60/150/240s), game ends at 5 minutes. */
    private void oneBlockSecond(int sec) {
        int interval = sec >= 240 ? 1 : sec >= 150 ? 3 : sec >= 60 ? 4 : 5;
        if (sec == 60) broadcast("\u00a7eNew items every 4 seconds!");
        else if (sec == 150) broadcast("\u00a7eNew items every 3 seconds!");
        else if (sec == 240) broadcast("\u00a7eNew items every second!");
        if (sec > 0 && sec % interval == 0) {
            for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) {
                if (isOut(p.getUuid()) || teamOf(p.getUuid()) == null) continue;
                oneBlockGive(p);
            }
        }
        if (sec >= 300) {
            java.util.Set<String> alive = aliveTeams();
            endGame(alive.size() == 1 ? alive.iterator().next() : null);
        }
    }

    private void oneBlockGive(Player p) {
        String team = teamOf(p.getUuid());
        ShopItem[] items = ShopItem.values();
        ShopItem item = items[java.util.concurrent.ThreadLocalRandom.current().nextInt(items.length)];
        int sharp = team == null ? 0 : upgradeLevel(team, Upgrades.SHARPNESS);
        p.getInventory().addItemStack(Shop.deliver(item, team, sharp));
    }

    /** Swappage: exchange the members (and positions/kits) of two random teams that still have players. */
    public boolean swappageSwap() {
        List<String> candidates = new ArrayList<String>();
        for (String t : teams.keySet()) {
            boolean has = false;
            for (UUID id : teams.get(t)) {
                Player p = playerById(id);
                if (p != null && !isOut(id) && p.getInstance() == arena.instance()) { has = true; break; }
            }
            if (has) candidates.add(t);
        }
        if (candidates.size() < 2) return false;
        java.util.Collections.shuffle(candidates);
        String a = candidates.get(0), b = candidates.get(1);
        List<UUID> la = new ArrayList<UUID>(teams.get(a));
        List<UUID> lb = new ArrayList<UUID>(teams.get(b));
        teams.put(a, new ArrayList<UUID>(lb));
        teams.put(b, new ArrayList<UUID>(la));
        for (String team : new String[]{a, b}) {
            Pos spawn = teamSpawn(team);
            for (UUID id : new ArrayList<UUID>(teams.get(team))) {
                trackers.remove(id);
                Player p = playerById(id);
                if (p == null || p.getInstance() != arena.instance() || isOut(id)) continue;
                Titles.show(p, "\u00a7e\u00a7lSWAPPED!",
                        "\u00a7fYou are now on " + TeamColors.coloredName(team) + " Team\u00a7f!", 0, 40, 10);
                p.sendMessage(net.kyori.adventure.text.Component.text("\u00a7eYour team has been swapped to "
                        + TeamColors.coloredName(team) + "\u00a7e!"));
                if (!respawning(id) && spawn != null) {
                    p.teleport(spawn);
                    BedwarsKits.apply(this, team, id, p.getInventory());
                    applyTeamEffects(p);
                }
            }
        }
        broadcast("\u00a7e\u00a7lSWAPPAGE! \u00a7fTwo teams have swapped sides!");
        return true;
    }

    // ---------------------------------------------------------------- enemy tracker

    /** Buy/assign an enemy-team tracker for a player (until they die). */
    public boolean setTracker(UUID viewer, String team) {
        if (viewer == null || team == null || !teams.containsKey(team)) return false;
        if (team.equals(teamOf(viewer))) return false;
        trackers.put(viewer, team);
        return true;
    }

    public void clearTracker(UUID viewer) { trackers.remove(viewer); }
    public String trackedTeam(UUID viewer) { return trackers.get(viewer); }

    /** The nearest living enemy of the tracked team to a viewer, for the action-bar line. */
    public Player nearestTracked(UUID viewer) {
        String team = trackers.get(viewer);
        if (team == null) return null;
        Player self = playerById(viewer);
        if (self == null || self.getInstance() != arena.instance()) return null;
        Player best = null;
        double bestD = Double.MAX_VALUE;
        for (Player p : arena.instance().getPlayers()) {
            if (p == self || isOut(p.getUuid()) || respawning(p.getUuid())) continue;
            String pt = teamOf(p.getUuid());
            if (pt == null || !pt.equalsIgnoreCase(team)) continue;
            double d = self.getPosition().distanceSquared(p.getPosition());
            if (d < bestD) { bestD = d; best = p; }
        }
        return best;
    }

    /** Action-bar tracking line for a viewer, or null when there is no target left. */
    public String trackerStatus(UUID viewer) {
        Player target = nearestTracked(viewer);
        if (target == null) return null;
        String team = trackers.get(viewer);
        int dist = (int) Math.sqrt(playerById(viewer).getPosition().distanceSquared(target.getPosition()));
        return "\u00a77Tracking \u00a7c" + TeamColors.displayName(team) + " Team \u00a77- \u00a7f"
                + target.getUsername() + " \u00a77is \u00a7e" + dist + " \u00a77blocks away!";
    }

    private void updateTrackers() {
        for (UUID id : new ArrayList<UUID>(trackers.keySet())) {
            Player viewer = playerById(id);
            if (viewer == null || viewer.getInstance() != arena.instance() || isOut(id)) continue;
            String status = trackerStatus(id);
            if (status != null) viewer.sendActionBar(net.kyori.adventure.text.Component.text(status));
        }
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
        removeHolograms();
        LIVE.remove(this);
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
