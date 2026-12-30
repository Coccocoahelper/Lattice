package net.h2020.minestom;

import net.h2020.minestom.ai.api.bot.BotSkill;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.timer.TaskSchedule;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Trickles bots into waiting games like a real queue (config {@code core.bot-fill}: enabled, min/max seconds, speed,
 * cheater-percent, cheat-types), fills a duel's second seat immediately, and keeps {@code core.background-games}
 * bot-only games running. Modelled on the Bukkit BotQueueFiller.
 *
 * <p>With {@code amount: minimum} (the default) a game with a real player gets only the bots it needs to start: one
 * leaves again for every player who joins before the start, and all of them leave when the last player does.
 */
public final class BotQueueFiller {

    private static final Random RND = new Random();
    private static final Map<Object, FillState> STATES = new IdentityHashMap<>();
    private static Games gamesRef;
    private static MapCatalog catalogRef;
    private static boolean enabled = true, full = false;
    /** Bot-only games started by {@link #maintainBackground}: filled although nobody real is in them. */
    private static final Map<Object, Boolean> BACKGROUND = new java.util.WeakHashMap<>();
    /** Running games that had a real player, and since when they have none. */
    private static final Map<Object, Long> LEFT_ALONE = new IdentityHashMap<>();
    private static final long ALONE_MS = 20_000L, ALONE_RETURN_MS = 300_000L;
    private static double minSeconds = 20, maxSeconds = 60, speed = 1.0, cheaterPercent = 0;
    private static List<String> cheatTypes = List.of();
    private static int backgroundGames = 0;
    private static double requeueChance = 0.55, lobbyChance = 0.25, leaveAfterElimination = 0.7;
    private static List<String> backgroundTypes = List.of("bedwars_eight_one", "solo_normal");
    private static long lastBackgroundAt;
    private static boolean scheduled;

    /** Per-game fill target and next-join time/tick, matching Bukkit BotQueueFiller.FillState. */
    private static final class FillState {
        final double targetSeconds;
        long nextAtMs;
        int burstLeft;
        /** The bots this class put into the game, last one first to go. */
        final List<Bot> bots = new ArrayList<>();
        FillState(double targetSeconds, long nextAtMs) { this.targetSeconds = targetSeconds; this.nextAtMs = nextAtMs; }
    }

    private BotQueueFiller() { }

    public static synchronized void install(Games games, MapCatalog catalog) {
        gamesRef = games;
        catalogRef = catalog;
        loadConfig();
        STATES.clear();
        lastBackgroundAt = 0;
        if (scheduled) return;
        scheduled = true;
        if (System.getProperty("lattice.selftest") != null) return;
        MinecraftServer.getSchedulerManager().buildTask(BotQueueFiller::tick)
                .delay(TaskSchedule.tick(40))
                .repeat(TaskSchedule.tick(2)).schedule();
    }

    public static boolean enabled() { return enabled; }
    public static boolean full() { return full; }
    public static int backgroundTarget() { return backgroundGames; }
    public static double requeueChance() { return requeueChance; }
    public static double lobbyChance() { return lobbyChance; }
    public static double leaveAfterElimination() { return leaveAfterElimination; }
    public static double fillMinSeconds() { return minSeconds; }
    public static double fillMaxSeconds() { return maxSeconds; }
    public static double fillSpeed() { return speed; }
    public static double cheaterPercent() { return cheaterPercent; }
    public static List<String> cheatTypes() { return new ArrayList<String>(cheatTypes); }
    public static List<String> backgroundTypes() { return new ArrayList<String>(backgroundTypes); }

    /** Re-read core.bot-fill / core.background-* after a config reload. */
    public static synchronized void reloadConfig() { loadConfig(); }

    private static void loadConfig() {
        LatticeConfig.Config cfg = LatticeConfig.get();
        enabled = cfg.botFillEnabled;
        full = cfg.fillFull;
        minSeconds = Math.max(1, cfg.fillMinSeconds);
        maxSeconds = Math.max(minSeconds, cfg.fillMaxSeconds);
        speed = Math.max(0.05, cfg.fillSpeed);
        cheaterPercent = Math.max(0, Math.min(100, cfg.cheaterPercent));
        cheatTypes = new ArrayList<String>();
        for (String s : cfg.cheatTypes) if (s != null && !s.isBlank()) cheatTypes.add(s.trim().toUpperCase(Locale.ROOT));
        backgroundGames = Math.max(0, cfg.backgroundGames);
        requeueChance = Math.max(0, Math.min(1, cfg.requeueChance));
        lobbyChance = Math.max(0, Math.min(1, cfg.lobbyChance));
        leaveAfterElimination = Math.max(0, Math.min(1, cfg.leaveAfterElimination));
        backgroundTypes = new ArrayList<String>();
        for (String s : cfg.backgroundTypes) if (s != null && !s.isBlank())
            backgroundTypes.add(s.trim().toLowerCase(Locale.ROOT));
        if (backgroundTypes.isEmpty()) backgroundTypes = List.of("bedwars_eight_one", "solo_normal");
    }

    private static synchronized void tick() {
        if (gamesRef == null) return;
        long now = System.currentTimeMillis();
        if (enabled) {
            STATES.keySet().retainAll(running());
            for (Object raw : new ArrayList<>(gamesRef.all())) {
                if (!(raw instanceof LatticeGame lg)) continue;
                try { maybeFill(lg, now); } catch (Throwable t) { STATES.put(raw, new FillState(1, Long.MAX_VALUE)); }
            }
        }
        endAbandoned(now);
        sendIdleAway(now);
        if (now - lastBackgroundAt >= 10_000L) {
            lastBackgroundAt = now;
            maintainBackground();
        }
    }

    /** Bots that have been in a game, and since when they are out of it (0 while they are in one). */
    private static final Map<Bot, Long> PLAYED = new java.util.WeakHashMap<>();

    /** With {@code lobby-bots: 0} nobody waits in a lobby for ever: a bot whose game is over plays where one is needed, or goes. */
    private static void sendIdleAway(long now) {
        if (full || LobbyBots.target() > 0) return;
        for (Bot b : BotRegistry.all()) {
            if (b.isRemoved()) continue;
            if (gamesRef.gameAt(b.entity().getInstance()) != null) { PLAYED.put(b, 0L); continue; }
            Long since = PLAYED.get(b);
            if (since == null) continue;
            if (since == 0) PLAYED.put(b, now);
            else if (now - since > 20_000L) { PLAYED.remove(b); BotRegistry.remove(b); }
        }
    }

    /** Bots do not play on by themselves: a game nobody real plays or watches any more ends. */
    private static void endAbandoned(long now) {
        LEFT_ALONE.keySet().retainAll(running());
        for (Object raw : gamesRef.all()) {
            if (!(raw instanceof LatticeGame lg) || !"PLAYING".equals(lg.gameState()) || "PRACTICE".equalsIgnoreCase(lg.family())) continue;
            if (hasHuman(lg)) { LEFT_ALONE.put(raw, 0L); continue; }
            Long since = LEFT_ALONE.get(raw);
            if (since == null) continue;
            if (since == 0) LEFT_ALONE.put(raw, now);
            else if (now - since > (lg.awaitsReturn() ? ALONE_RETURN_MS : ALONE_MS)) {
                LEFT_ALONE.remove(raw);
                lg.shutdown();
            }
        }
    }

    /** Identity set of the running games: a finished game takes its fill state with it. */
    private static java.util.Set<Object> running() {
        java.util.Set<Object> out = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(gamesRef.all());
        return out;
    }

    /** How many players a waiting game is filled up to: every seat, or only what it needs to start. */
    public static int targetPlayers(LatticeGame lg) {
        int max = lg.maxPlayers();
        return full ? max : Math.max(1, Math.min(max, lg.minPlayers()));
    }

    private static boolean waiting(LatticeGame lg) {
        String st = lg.gameState();
        return "WAITING".equals(st) || "COUNTDOWN".equals(st);
    }

    private static boolean hasHuman(LatticeGame lg) {
        Instance inst = lg.instance();
        if (inst == null) return false;
        for (net.minestom.server.entity.Player p : inst.getPlayers()) if (!Lobby.isBot(p)) return true;
        return false;
    }

    /** A waiting game of this mode that still needs a bot to start, or null. */
    public static synchronized LatticeGame needingBot(String modeId) {
        if (gamesRef == null || modeId == null || !enabled) return null;
        for (Object raw : gamesRef.all())
            if (raw instanceof LatticeGame lg && modeId.equalsIgnoreCase(lg.gameModeId()) && fillable(lg)
                    && lg.privateCode() == null && hasHuman(lg) && lg.gamePlayerCount() < targetPlayers(lg)) return lg;
        return null;
    }

    /** Put a bot whose own game is over into a game that needs one, so it is counted like a freshly queued bot. */
    public static synchronized boolean requeue(Bot bot, String modeId) {
        LatticeGame lg = needingBot(modeId);
        if (lg == null || !lg.addPlayer(bot.entity())) return false;
        FillState st = STATES.get(lg);
        if (st == null) STATES.put(lg, st = newState(System.currentTimeMillis()));
        st.bots.add(bot);
        return true;
    }

    /** Take bots this class added out of a waiting game: those above the target, or all when nobody real is left. */
    private static void release(LatticeGame lg, FillState st, int keep) {
        st.bots.removeIf(b -> b.isRemoved() || b.entity().getInstance() != lg.instance());
        while (!st.bots.isEmpty() && lg.gamePlayerCount() > keep) {
            Bot b = st.bots.remove(st.bots.size() - 1);
            try { lg.leave(b.uuid()); } finally { BotRegistry.remove(b); }
        }
    }

    private static FillState newState(long now) {
        return new FillState(rand(minSeconds, maxSeconds) / speed, now + (long) (rand(0.5, 2.5) * 1000 / speed));
    }

    private static boolean fillable(LatticeGame lg) {
        String fam = lg.family();
        if (fam == null || fam.isEmpty() || fam.equalsIgnoreCase("PRACTICE")) return false;
        if (!waiting(lg)) return false;
        int max = lg.maxPlayers();
        return max > 0 && lg.gamePlayerCount() < max && lg.instance() != null;
    }

    private static void maybeFill(LatticeGame lg, long now) {
        FillState st = STATES.get(lg);
        boolean wanted = full || BACKGROUND.containsKey(lg) || hasHuman(lg);
        if (!full && st != null && waiting(lg)) release(lg, st, wanted ? targetPlayers(lg) : 0);
        if (!wanted || !fillable(lg)) return;
        if (net.h2020.api.core.ReplayState.isHost(lg.gameId())) return;
        int target = targetPlayers(lg);
        if (lg.gamePlayerCount() >= target) return;
        // A duel needs exactly one opponent; the second seat is filled at once every filler tick (Bukkit rule).
        if ("DUELS".equalsIgnoreCase(lg.family())) {
            if (st != null && st.nextAtMs == Long.MAX_VALUE) return;
            if (st == null) STATES.put(lg, st = new FillState(1, now));
            Bot b = spawnInto(lg);
            if (b == null) st.nextAtMs = Long.MAX_VALUE; else st.bots.add(b);
            return;
        }
        if (st == null) STATES.put(lg, st = newState(now));
        if (now < st.nextAtMs) return;
        Bot b = spawnInto(lg);
        if (b == null) { st.nextAtMs = Long.MAX_VALUE; return; }
        st.bots.add(b);
        st.nextAtMs = now + nextGapMs(st, lg.gamePlayerCount(), lg.maxPlayers());
    }

    /** Bukkit nextGapMs: exponential gaps, faster near full, occasional bursts of 2-4. */
    private static long nextGapMs(FillState st, int size, int max) {
        if (st.burstLeft > 0) {
            st.burstLeft--;
            return (long) (rand(150, 700) / speed);
        }
        if (RND.nextDouble() < 0.18 && max - size >= 2) st.burstLeft = 1 + RND.nextInt(3);
        double mean = st.targetSeconds / max;
        double ratio = size / (double) max;
        double factor = 1.15 - 0.6 * ratio; // faster near full
        double gap = -Math.log(1 - RND.nextDouble()) * mean * factor;
        gap = Math.max(0.25 / speed, Math.min(gap, mean * 3.5));
        return (long) (gap * 1000);
    }

    private static double rand(double a, double b) { return a + RND.nextDouble() * (b - a); }

    private static Bot spawnInto(LatticeGame lg) {
        Instance inst = lg.instance();
        if (inst == null) return null;
        // Spawn the bot in the lobby first; addPlayer moves it to the game's waiting lobby / cage / team spawn,
        // which is already chunk-loaded (asking a game instance for a map point before that can hit unloaded chunks).
        Instance home = Lobby.instance();
        Pos at = Lobby.spawn();
        if (home == null || at == null) {
            home = inst;
            try { at = lg.spectatorSpawn(); } catch (Throwable t) { at = null; }
            if (at == null) at = new Pos(0, 64, 0);
        }
        Bot b = BotRegistry.spawn(home, at);
        if (b == null) return null;
        if (cheaterPercent > 0 && !cheatTypes.isEmpty() && RND.nextDouble() * 100 < cheaterPercent)
            b.setCheat(cheatTypes.get(RND.nextInt(cheatTypes.size())));
        boolean ok;
        try { ok = lg.addPlayer(b.entity()); } catch (Throwable t) { ok = false; }
        if (!ok) { BotRegistry.remove(b); return null; }
        System.out.println("[bots] " + b.name() + " joined " + lg.family().toLowerCase(Locale.ROOT) + "/"
                + lg.gameMap() + " (" + lg.gamePlayerCount() + "/" + lg.maxPlayers() + ")");
        return b;
    }

    /** Spawn and add up to {@code count} bots to a game immediately (selftest and admin fill). */
    public static synchronized List<Bot> fillNow(LatticeGame lg, int count) {
        List<Bot> out = new ArrayList<>();
        if (lg == null || count <= 0) return out;
        int max = lg.maxPlayers();
        for (int i = 0; i < count; i++) {
            if (max > 0 && lg.gamePlayerCount() >= max) break;
            Bot b = spawnInto(lg);
            if (b == null) break;
            out.add(b);
        }
        return out;
    }

    /** Keep N bot-only games alive, drawn from core.background-types. */
    private static void maintainBackground() {
        if (backgroundGames <= 0 || gamesRef == null || catalogRef == null) return;
        int botOnly = 0;
        for (Object raw : new ArrayList<>(gamesRef.all())) {
            if (!(raw instanceof LatticeGame lg)) continue;
            String st = lg.gameState();
            if ("ENDING".equals(st)) continue;
            boolean human = false;
            Instance inst = lg.instance();
            if (inst != null) for (net.minestom.server.entity.Player p : inst.getPlayers())
                if (!Lobby.isBot(p)) { human = true; break; }
            if (!human) botOnly++;
        }
        if (botOnly >= backgroundGames) return;
        String id = backgroundTypes.get(RND.nextInt(backgroundTypes.size()));
        GameModes.Mode mode = GameModes.byId(id);
        if (mode == null || mode.family().equalsIgnoreCase("PRACTICE")) return;
        String fam = mode.family().toUpperCase(Locale.ROOT);
        if (fam.startsWith("BEDWARS")) fam = "BEDWARS";
        List<MapInfo> fitting = new ArrayList<>();
        for (MapInfo m : catalogRef.arenas(fam)) {
            if (m.isLobby()) continue;
            if (m.teams().isEmpty() || m.teams().contains(mode.teams())) fitting.add(m);
        }
        if (fitting.isEmpty()) return;
        MapInfo map = fitting.get(RND.nextInt(fitting.size()));
        try {
            Object created = GameStart.create(gamesRef, map, mode);
            if (created instanceof LatticeGame) BACKGROUND.put(created, true);
            if (created instanceof LatticeGame lg)
                System.out.println("[bots] background game " + lg.family().toLowerCase(Locale.ROOT) + "/"
                        + lg.gameMap() + " (" + mode.id() + ")");
        } catch (Throwable t) {
            System.out.println("[bots] background game failed: " + t);
        }
    }
}
