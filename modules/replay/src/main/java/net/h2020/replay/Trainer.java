package net.h2020.replay;

import net.h2020.minestom.BedwarsGame;
import net.h2020.minestom.Bot;
import net.h2020.minestom.BotBrain;
import net.h2020.minestom.BotRegistry;
import net.h2020.minestom.LatticeContext;
import net.h2020.minestom.MapInfo;
import net.h2020.minestom.ai.api.bot.BotSkill;
import net.h2020.minestom.ai.brain.AdversarialBrain;
import net.h2020.minestom.ai.brain.ArenaBrain;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.GameMode;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * A concurrency governor for bot-only training runs.
 *
 * <p>The sprint mode keeps as many Bed Wars games alive as the server can sustain; the duel mode keeps up to
 * {@link #MAX_DUELS} close-quarters duels alive on a generated flat pad, three bots each. The governor never unloads a
 * world itself; games are stopped through their own stop().
 *
 * <p>Minestom port: games are created from the core MapCatalog/Arena/BedwarsGame, bots from BotRegistry, and the
 * scheduler is the Minestom SchedulerManager. The old reflective PvpArena bootstrap is replaced by a locally built
 * flat pad instance.
 */
public final class Trainer {
    private static final Logger LOG = Logger.getLogger("Lattice");
    private static final int MAX_GAMES_CAP = 24;
    private static final int DURATION_WINDOW = 20;

    private static final int MAX_DUELS = 4;
    private static final int BOTS_PER_DUEL = 3;
    private static final int DUEL_FLOOR_Y = 64;
    private static final String ARENA_WORLD = "pvp_arena";

    private static LatticeContext CTX;
    private static boolean installed;
    private static boolean running;
    private static boolean duelsMode;

    private static int target;
    private static int maxTarget;
    private static int maxGames;

    private static final Map<String, BedwarsGame> trackedGames = new LinkedHashMap<String, BedwarsGame>();
    private static final Map<String, Long> startTimes = new HashMap<String, Long>();
    private static final Map<String, List<Bot>> trackedBots = new HashMap<String, List<Bot>>();

    private static final Map<Integer, Long> duelStartTimes = new HashMap<Integer, Long>();
    private static final Map<Integer, List<Bot>> duelBots = new HashMap<Integer, List<Bot>>();
    private static final Map<Integer, Integer> duelCycles = new HashMap<Integer, Integer>();
    private static final Set<UUID> PUNISHERS = new HashSet<UUID>();
    private static InstanceContainer duelWorld;

    private static int duelSeconds = 60;
    private static long duelsRecycled;

    private static long gamesStarted;
    private static long gamesFinished;
    private static long gamesForced;
    private static long runStartedAt;

    private static final double[] lastGameSeconds = new double[DURATION_WINDOW];
    private static int durationCount;
    private static int durationNext;

    private static long replay0;
    private static long tracked0;
    private static long armed0;
    private static long hit0;
    private static long taken0;
    private static long beds0;

    private static int botsPerGame = 16;
    private static int gameSeconds = 60;
    private static final double minTps = 18.0;
    private static int mapCursor;

    private static long pass;
    private static long lastAdaptPass;
    private static boolean lastCreateOk;
    private static double lastTps = 20.0;
    private static long lastCreateWarn;

    private Trainer() {}

    public static void install(LatticeContext ctx) {
        if (ctx == null) return;
        CTX = ctx;
        if (installed) return;
        MinecraftServer.getSchedulerManager().buildTask(Trainer::tick)
                .delay(TaskSchedule.tick(1)).repeat(TaskSchedule.tick(5)).schedule();
        installed = true;
    }

    public static boolean running() { return running; }
    public static boolean active() { return running; }

    public static String start(int maxGamesWanted) { return start(maxGamesWanted, 90); }

    public static String start(int maxGamesWanted, int gameSecondsWanted) {
        if (running) return "already running (target " + target + "/" + maxGames + ")";
        if (Arena.running()) return "arena is running - stop it first";
        if (CTX == null) return "replay module not available";
        int cap = Math.max(1, Math.min(MAX_GAMES_CAP, maxGamesWanted));
        gameSeconds = Math.max(10, Math.min(3600, gameSecondsWanted));
        trackedGames.clear();
        startTimes.clear();
        clearBotsMap();
        clearDuelState();
        gamesStarted = 0; gamesFinished = 0; gamesForced = 0;
        runStartedAt = System.currentTimeMillis();
        captureBaselines();
        durationCount = 0; durationNext = 0;
        Arrays.fill(lastGameSeconds, 0.0);
        mapCursor = 0; pass = 0; lastAdaptPass = 0;
        lastCreateOk = true; lastTps = 20.0; lastCreateWarn = 0L;
        target = 1; maxTarget = cap; maxGames = cap;
        duelsMode = false;
        running = true;
        return "sprint trainer started: target 1, max " + cap + " games, game cap " + gameSeconds
                + "s, 5-tick governor";
    }

    public static String startDuels(int maxDuelsWanted, int duelSecondsWanted) {
        if (running) return "already running (" + (duelsMode ? duelStartTimes.size() + " duels" : "target " + target + "/" + maxGames + ")");
        if (Arena.running()) return "arena is running - stop it first";
        if (CTX == null) return "replay module not available";
        if (duelWorld == null) duelWorld = buildDuelWorld();
        if (duelWorld == null) return "could not create the pvp arena";

        int cap = Math.max(1, Math.min(MAX_DUELS, maxDuelsWanted));
        duelSeconds = Math.max(10, Math.min(600, duelSecondsWanted));
        trackedGames.clear();
        startTimes.clear();
        clearBotsMap();
        clearDuelState();
        gamesStarted = 0; gamesFinished = 0; gamesForced = 0;
        runStartedAt = System.currentTimeMillis();
        captureBaselines();
        durationCount = 0; durationNext = 0;
        Arrays.fill(lastGameSeconds, 0.0);
        mapCursor = 0; pass = 0; lastAdaptPass = 0;
        lastCreateOk = true; lastTps = 20.0; lastCreateWarn = 0L;
        target = 0; maxTarget = 0; maxGames = 0;
        duelsMode = true;
        running = true;
        long now = System.currentTimeMillis();
        for (int slot = 0; slot < cap; slot++) {
            duelCycles.put(Integer.valueOf(slot), Integer.valueOf(0));
            duelStartTimes.put(Integer.valueOf(slot), Long.valueOf(now));
            spawnDuel(slot, 0);
        }
        net.h2020.api.core.Worlds.arena(ARENA_WORLD, duelWorld);
        LOG.info("[trainer] duel mode: " + cap + " duels x " + BOTS_PER_DUEL + " bots in " + ARENA_WORLD
                + ", recycling every " + duelSeconds + "s");
        return "duel trainer started: " + cap + " duels x " + BOTS_PER_DUEL + " bots in " + ARENA_WORLD
                + ", recycle every " + duelSeconds + "s";
    }

    private static InstanceContainer buildDuelWorld() {
        try {
            InstanceContainer inst = MinecraftServer.getInstanceManager().createInstanceContainer();
            for (int x = -22; x <= 22; x++)
                for (int z = -22; z <= 22; z++)
                    inst.setBlock(x, DUEL_FLOOR_Y, z, Block.STONE);
            for (int y = DUEL_FLOOR_Y + 1; y <= DUEL_FLOOR_Y + 3; y++)
                for (int i = -22; i <= 22; i++) {
                    inst.setBlock(-22, y, i, Block.STONE_BRICKS);
                    inst.setBlock(22, y, i, Block.STONE_BRICKS);
                    inst.setBlock(i, y, -22, Block.STONE_BRICKS);
                    inst.setBlock(i, y, 22, Block.STONE_BRICKS);
                }
            net.h2020.minestom.ai.api.core.Worlds.arena(ARENA_WORLD);
            return inst;
        } catch (Throwable t) {
            LOG.warning("[trainer] could not build duel pad: " + t);
            return null;
        }
    }

    public static String stop() {
        if (!running) return "trainer not running";
        long elapsed = Math.max(0L, System.currentTimeMillis() - runStartedAt);
        long started = gamesStarted, finished = gamesFinished, forced = gamesForced;
        boolean wasDuels = duelsMode;
        int liveDuels = duelStartTimes.size();
        long recycled = duelsRecycled;

        if (wasDuels) {
            removeAllDuelBots();
        } else {
            for (String id : new ArrayList<String>(trackedGames.keySet())) {
                BedwarsGame g = trackedGames.get(id);
                if (g != null) {
                    try { g.stop(); } catch (Throwable t) { LOG.warning("[trainer] shutdown of " + id + " failed: " + t); }
                }
                List<Bot> bots = trackedBots.remove(id);
                if (bots != null) for (Bot b : bots) BotRegistry.remove(b);
            }
        }
        trackedGames.clear();
        startTimes.clear();
        clearDuelState();
        running = false;
        target = 0; maxTarget = 0; maxGames = 0;
        gamesStarted = 0; gamesFinished = 0; gamesForced = 0;
        runStartedAt = 0L;
        resetBaselines();
        durationCount = 0; durationNext = 0;
        Arrays.fill(lastGameSeconds, 0.0);
        mapCursor = 0; pass = 0; lastAdaptPass = 0;
        lastCreateOk = false; lastTps = 20.0; lastCreateWarn = 0L;
        duelsMode = false;
        if (wasDuels) {
            return "duel trainer stopped after " + clock(elapsed) + ": " + liveDuels + " duels, " + recycled + " recycled";
        }
        return "sprint trainer stopped after " + clock(elapsed) + ": " + started + " started, " + finished
                + " finished, " + forced + " force-finished";
    }

    public static List<String> report() {
        List<String> out = new ArrayList<String>();
        if (!running) {
            out.add("\u00a77trainer not running");
            return out;
        }
        long elapsed = Math.max(0L, System.currentTimeMillis() - runStartedAt);
        long denom = Math.max(1L, elapsed);
        if (duelsMode) {
            long armed = delta("ml.place.armed", armed0);
            long hit = delta("ml.place.outcome.hit", hit0);
            long taken = delta("ml.place.outcome.taken", taken0);
            long armedPerHour = armed * 3600000L / denom;
            long hitPerHour = hit * 3600000L / denom;
            out.add("\u00a76[trainer] \u00a7emode \u00a7fduels\u00a77, duels \u00a7f" + duelStartTimes.size()
                    + "\u00a77 live, recycled \u00a7f" + duelsRecycled + "\u00a77, TPS \u00a7f"
                    + String.format(Locale.ROOT, "%.1f", lastTps));
            out.add("\u00a77games: \u00a7f0\u00a7 started, \u00a7f0\u00a7 finished, \u00a7f0\u00a7 force-finished \u00a78(duel mode - no games)");
            out.add("\u00a77throughput: \u00a7f0\u00a7 games/hour \u00a78(duel mode - no games)");
            out.add("\u00a77learning: \u00a7f" + armed + "\u00a77 decisions armed, \u00a7f" + hit
                    + "\u00a77 outcome-hit, \u00a7f" + taken + "\u00a77 outcome-taken");
            out.add("\u00a77per hour: \u00a7f" + armedPerHour + "\u00a77 armed, \u00a7f" + hitPerHour + "\u00a77 hits");
            return out;
        }
        long gamesPerHour = (gamesFinished + gamesForced) * 3600000L / denom;
        long trackedPlaced = Math.max(0L, total("ml.place.tracked") - tracked0);
        long armed = Math.max(0L, total("ml.place.armed") - armed0);
        long hit = Math.max(0L, total("ml.place.outcome.hit") - hit0);
        long taken = Math.max(0L, total("ml.place.outcome.taken") - taken0);
        long beds = Math.max(0L, total("bed.raid.ok") - beds0);
        long trackedPerHour = trackedPlaced * 3600000L / denom;
        long rows = Math.max(0L, Replay.rows() - replay0);
        out.add("\u00a76[trainer] \u00a7erun \u00a7f" + clock(elapsed) + "\u00a77, target \u00a7f" + target
                + "\u00a77/\u00a7f" + maxGames + "\u00a77 games, TPS \u00a7f" + String.format(Locale.ROOT, "%.1f", lastTps));
        out.add("\u00a77games: \u00a7f" + gamesStarted + "\u00a77 started, \u00a7f" + gamesFinished
                + "\u00a77 finished, \u00a7f" + gamesForced + "\u00a77 force-finished");
        out.add("\u00a77throughput: \u00a7f" + gamesPerHour + "\u00a77 games/hour, median game \u00a7f"
                + String.format(Locale.ROOT, "%.1f", medianSeconds()) + "s");
        out.add("\u00a77learning: \u00a7f" + trackedPerHour + "\u00a77 placements tracked/hour, \u00a7f" + armed
                + "\u00a77 armed, \u00a7f" + hit + "\u00a77 outcome-hit, \u00a7f" + taken + "\u00a77 outcome-taken, \u00a7f"
                + beds + "\u00a77 beds");
        out.add("\u00a77replay rows: \u00a7f" + rows + "\u00a77 (human-only stream)");
        return out;
    }

    // ------------------------------------------------------------------------------------------------ scheduler

    private static void tick() {
        if (!running) return;
        pass++;
        lastTps = 20.0;
        if (duelsMode) { tickDuels(); return; }
        long now = System.currentTimeMillis();
        for (String id : new ArrayList<String>(trackedGames.keySet())) {
            BedwarsGame g = trackedGames.get(id);
            if (g == null) { finish(id, false); continue; }
            if (ReplayGames.isEnding(g)) { finish(id, false); continue; }
            Long at = startTimes.get(id);
            long age = at == null ? 0L : now - at.longValue();
            if (age > gameSeconds * 1000L) {
                LOG.warning("[trainer] game " + id + " stuck for " + (age / 1000L) + "s, force-finishing it");
                try { g.stop(); } catch (Throwable t) { LOG.warning("[trainer] shutdown of stuck game " + id + " failed: " + t); }
                finish(id, true);
            }
        }
        while (running && trackedGames.size() < target) {
            if (!startOne()) break;
        }
        if (pass - lastAdaptPass >= 20L && target < maxTarget && lastCreateOk) {
            target++;
            lastAdaptPass = pass;
        }
    }

    private static void tickDuels() {
        long now = System.currentTimeMillis();
        for (Integer slot : new ArrayList<Integer>(duelStartTimes.keySet())) {
            Long at = duelStartTimes.get(slot);
            if (at == null) continue;
            if (now - at.longValue() >= duelSeconds * 1000L) recycleDuel(slot.intValue(), now);
        }
    }

    private static void recycleDuel(int slot, long now) {
        removeDuelBots(slot);
        int cycle = cycleOf(slot) + 1;
        duelCycles.put(Integer.valueOf(slot), Integer.valueOf(cycle));
        duelStartTimes.put(Integer.valueOf(slot), Long.valueOf(now));
        spawnDuel(slot, cycle);
        duelsRecycled++;
        LOG.info("[trainer] duel " + slot + " recycled (cycle " + cycle + ")");
    }

    private static int cycleOf(int slot) {
        Integer c = duelCycles.get(Integer.valueOf(slot));
        return c == null ? 0 : c.intValue();
    }

    private static void spawnDuel(int slot, int cycle) {
        if (duelWorld == null) return;
        double cx = (slot % 2 == 0 ? -1.0 : 1.0) * 9.5;
        double cz = (slot / 2 == 0 ? -1.0 : 1.0) * 9.5;
        double phase = cycle * 0.9 + slot * 0.4;
        double radius = 2.5;
        for (int i = 0; i < BOTS_PER_DUEL; i++) {
            double angle = phase + i * (Math.PI * 2.0 / BOTS_PER_DUEL);
            double x = cx + Math.cos(angle) * radius;
            double z = cz + Math.sin(angle) * radius;
            float yaw = (float) Math.toDegrees(Math.atan2(x, -z));
            Pos at = new Pos(x, DUEL_FLOOR_Y + 1, z, yaw, 0f);
            try {
                Bot bot = BotRegistry.spawn(duelWorld, at, BotSkill.average());
                if (bot == null) continue;
                giveArenaKit(bot);
                List<Bot> list = duelBots.get(Integer.valueOf(slot));
                if (list == null) { list = new ArrayList<Bot>(); duelBots.put(Integer.valueOf(slot), list); }
                list.add(bot);
                if (i == 0) {
                    bot.setBrain(new PinnedBrain(new ArenaBrain().committed()));
                    ReplayStats.inc("train.duel.trainee");
                } else {
                    PUNISHERS.add(bot.uuid());
                    bot.setBrain(new PinnedBrain(new AdversarialBrain()));
                    ReplayStats.inc("train.duel.punisher");
                }
            } catch (Throwable t) {
                LOG.warning("[trainer] could not spawn a duel bot: " + t);
            }
        }
    }

    /** A brain wrapper that is not a BaseBrain, so the bots AI's reconcile leaves the trainer's choice alone. */
    private static final class PinnedBrain implements BotBrain {
        private final BotBrain delegate;
        PinnedBrain(BotBrain delegate) { this.delegate = delegate; }
        @Override public void start(Bot bot) { delegate.start(bot); }
        @Override public void tick(Bot bot) { delegate.tick(bot); }
        @Override public void stop(Bot bot) { delegate.stop(bot); }
    }

    private static void giveArenaKit(Bot bot) {
        try {
            var entity = bot.entity();
            entity.setGameMode(GameMode.SURVIVAL);
            entity.setHealth(20f);
            entity.setFood(20);
            entity.setFireTicks(0);
            try { entity.removeEffect(PotionEffect.INVISIBILITY); } catch (Throwable ignored) { }
            var inv = entity.getInventory();
            inv.setItemStack(0, ItemStack.of(Material.IRON_SWORD));
            inv.setEquipment(EquipmentSlot.HELMET, (byte) 0, ItemStack.of(Material.IRON_HELMET));
            inv.setEquipment(EquipmentSlot.CHESTPLATE, (byte) 0, ItemStack.of(Material.IRON_CHESTPLATE));
            inv.setEquipment(EquipmentSlot.LEGGINGS, (byte) 0, ItemStack.of(Material.IRON_LEGGINGS));
            inv.setEquipment(EquipmentSlot.BOOTS, (byte) 0, ItemStack.of(Material.IRON_BOOTS));
        } catch (Throwable ignored) { }
    }

    private static void removeDuelBots(int slot) {
        List<Bot> list = duelBots.remove(Integer.valueOf(slot));
        if (list == null) return;
        for (Bot b : list) { PUNISHERS.remove(b.uuid()); BotRegistry.remove(b); }
    }

    private static void removeAllDuelBots() {
        for (Integer slot : new ArrayList<Integer>(duelBots.keySet())) removeDuelBots(slot.intValue());
    }

    private static void clearDuelState() {
        duelStartTimes.clear();
        duelBots.clear();
        duelCycles.clear();
        PUNISHERS.clear();
        duelsRecycled = 0L;
    }

    private static void clearBotsMap() {
        for (List<Bot> bots : trackedBots.values()) for (Bot b : bots) BotRegistry.remove(b);
        trackedBots.clear();
    }

    // ------------------------------------------------------------------------------------------------ baselines

    private static void captureBaselines() {
        replay0 = Replay.rows();
        tracked0 = total("ml.place.tracked");
        armed0 = total("ml.place.armed");
        hit0 = total("ml.place.outcome.hit");
        taken0 = total("ml.place.outcome.taken");
        beds0 = total("bed.raid.ok");
    }

    private static void resetBaselines() {
        replay0 = 0L; tracked0 = 0L; armed0 = 0L; hit0 = 0L; taken0 = 0L; beds0 = 0L;
    }

    private static long total(String counter) { return ReplayStats.totalLong(counter); }

    private static long delta(String counter, long baseline) {
        return Math.max(0L, total(counter) - baseline);
    }

    private static void finish(String id, boolean forced) {
        Long at = startTimes.remove(id);
        trackedGames.remove(id);
        List<Bot> bots = trackedBots.remove(id);
        if (bots != null) for (Bot b : bots) BotRegistry.remove(b);
        if (at != null) recordDuration((System.currentTimeMillis() - at.longValue()) / 1000.0);
        if (forced) gamesForced++;
        else gamesFinished++;
    }

    private static void recordDuration(double seconds) {
        lastGameSeconds[durationNext] = Math.max(0.0, seconds);
        durationNext = (durationNext + 1) % DURATION_WINDOW;
        if (durationCount < DURATION_WINDOW) durationCount++;
    }

    private static double medianSeconds() {
        if (durationCount <= 0) return 0.0;
        double[] copy = new double[durationCount];
        System.arraycopy(lastGameSeconds, 0, copy, 0, durationCount);
        Arrays.sort(copy);
        int mid = durationCount / 2;
        return durationCount % 2 == 1 ? copy[mid] : (copy[mid - 1] + copy[mid]) / 2.0;
    }

    private static String clock(long millis) {
        long total = Math.max(0L, millis) / 1000L;
        return String.format(Locale.ROOT, "%02d:%02d", total / 60L, total % 60L);
    }

    // ------------------------------------------------------------------------------------------------ starting

    private static boolean startOne() {
        if (CTX == null) { warnStart("lattice context is not available"); lastCreateOk = false; return false; }
        List<MapInfo> templates = new ArrayList<MapInfo>();
        for (MapInfo m : CTX.catalog().arenas("BEDWARS")) if (m.teams().contains(4)) templates.add(m);
        if (templates.isEmpty()) templates.addAll(CTX.catalog().arenas("BEDWARS"));
        if (templates.isEmpty()) {
            warnStart("no Bed Wars 4v4v4v4 maps are available");
            lastCreateOk = false;
            return false;
        }
        MapInfo map = templates.get(Math.abs(mapCursor) % templates.size());
        mapCursor++;
        try {
            InstanceContainer inst = MinecraftServer.getInstanceManager().createInstanceContainer();
            net.h2020.minestom.Arena arena = new net.h2020.minestom.Arena(map, inst, CTX.slimeRoot());
            BedwarsGame g = new BedwarsGame(arena);
            CTX.games().add(inst, g);
            g.start();
            String id = ReplayGames.idOf(g, inst);
            trackedGames.put(id, g);
            startTimes.put(id, System.currentTimeMillis());
            gamesStarted++;
            lastCreateOk = true;

            List<Bot> bots = new ArrayList<Bot>();
            int want = Math.min(botsPerGame, Math.max(1, g.teams().size() * 4));
            for (int i = 0; i < want; i++) {
                try {
                    Bot b = BotRegistry.spawn(inst, arena.defaultSpawn(), BotSkill.average());
                    if (b == null) continue;
                    if (g.join(b.entity()) == null) { BotRegistry.remove(b); continue; }
                    bots.add(b);
                } catch (Throwable t) {
                    warnStart("could not spawn a bot: " + t);
                }
            }
            trackedBots.put(id, bots);
            g.forceStart();
            LOG.info("[trainer] game " + id + " (" + map.name() + "), " + bots.size() + " bots, target "
                    + target + "/" + maxGames);
            return true;
        } catch (Throwable t) {
            warnStart("could not create a game on " + map.name() + ": " + t);
            lastCreateOk = false;
            return false;
        }
    }

    private static void warnStart(String why) {
        long now = System.currentTimeMillis();
        if (CTX != null && now - lastCreateWarn > 30000L) {
            lastCreateWarn = now;
            LOG.warning("[trainer] cannot start a game: " + why);
        }
    }
}
