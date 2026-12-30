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
 * <p>Every waiting game a real player is in is filled to its last seat before the countdown ends. A player who joins
 * later gets a bot's seat ({@link BotSeats}), and the bots leave with the last player. No other game gets any.
 */
public final class BotQueueFiller {

    private static final Random RND = new Random();
    private static final Map<Object, FillState> STATES = new IdentityHashMap<>();
    private static Games gamesRef;
    private static MapCatalog catalogRef;
    private static boolean enabled = true;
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
        /** Bots in a row that did not get in; after five the game is left as it is. */
        int failed;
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
        BotSeats.keeper(new BotSeats.Keeper() {
            @Override public int bots(LatticeGame g) { return waiting(g) ? seated(g).size() : 0; }
            @Override public boolean giveUp(LatticeGame g) { return BotQueueFiller.giveUp(g); }
            @Override public boolean coming(LatticeGame g) { return needsBots(g); }
        });
        MinecraftServer.getSchedulerManager().buildTask(BotQueueFiller::tick)
                .delay(TaskSchedule.tick(40))
                .repeat(TaskSchedule.tick(2)).schedule();
    }

    public static boolean enabled() { return enabled; }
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
                try { maybeFill(lg, now); } catch (Throwable t) {
                    FillState st = STATES.computeIfAbsent(raw, k -> newState(now));
                    st.failed++;
                    st.nextAtMs = now + 500;
                }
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

    /** With {@code lobby-bots: 0} nobody waits in a lobby: a bot that is out of its game leaves the server. */
    private static void sendIdleAway(long now) {
        if (LobbyBots.target() > 0) return;
        for (Bot b : BotRegistry.all()) {
            if (b.isRemoved()) continue;
            if (gamesRef.gameAt(b.entity().getInstance()) != null) { PLAYED.put(b, 0L); continue; }
            Long since = PLAYED.get(b);
            if (since == null) continue;
            if (since == 0) PLAYED.put(b, now);
            else if (now - since > 1000L) { PLAYED.remove(b); BotRegistry.remove(b); }
        }
    }

    /**
     * Bots do not play on by themselves: a game nobody real plays or watches any more ends. One that everybody left
     * before it began waits five minutes for the next, so that the worlds of many maps do not pile up.
     */
    private static void endAbandoned(long now) {
        LEFT_ALONE.keySet().retainAll(running());
        for (Object raw : gamesRef.all()) {
            if (!(raw instanceof LatticeGame lg) || !"PLAYING".equals(lg.gameState()) && !waiting(lg) || "PRACTICE".equalsIgnoreCase(lg.family())) continue;
            if (hasHuman(lg)) { LEFT_ALONE.put(raw, 0L); continue; }
            Long since = LEFT_ALONE.get(raw);
            if (since == null) continue;
            if (since == 0) LEFT_ALONE.put(raw, now);
            else if (now - since > (lg.awaitsReturn() || waiting(lg) ? ALONE_RETURN_MS : ALONE_MS)) {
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

    private static boolean waiting(LatticeGame lg) {
        String st = lg.gameState();
        return "WAITING".equals(st) || "COUNTDOWN".equals(st);
    }

    /** A real player is in the game, and not only watching. */
    private static boolean hasPlayer(LatticeGame lg) {
        Instance inst = lg.instance();
        if (inst == null) return false;
        for (net.minestom.server.entity.Player p : inst.getPlayers())
            if (!Lobby.isBot(p) && p.getGameMode() != net.minestom.server.entity.GameMode.SPECTATOR) return true;
        return false;
    }

    /** A waiting game that gets bots and has free seats. */
    private static boolean needsBots(LatticeGame lg) {
        if (!enabled || !fillable(lg) || !hasPlayer(lg) && !BACKGROUND.containsKey(lg)) return false;
        FillState st = STATES.get(lg);
        return (st == null || st.failed < 5) && !net.h2020.api.core.ReplayState.isHost(lg.gameId());
    }

    private static List<Bot> seated(LatticeGame lg) {
        List<Bot> out = new ArrayList<>();
        for (Bot b : BotRegistry.all()) if (!b.isRemoved() && b.entity().getInstance() == lg.instance()) out.add(b);
        return out;
    }

    /** The bot that came last leaves the waiting game, so that a player can have its seat. */
    private static synchronized boolean giveUp(LatticeGame lg) {
        if (!waiting(lg)) return false;
        List<Bot> all = seated(lg);
        if (all.isEmpty()) return false;
        Bot b = all.get(all.size() - 1);
        FillState st = STATES.get(lg);
        if (st != null) st.bots.remove(b);
        try { lg.leave(b.uuid()); } finally { BotRegistry.remove(b); }
        return true;
    }

    private static boolean hasHuman(LatticeGame lg) {
        Instance inst = lg.instance();
        if (inst == null) return false;
        for (net.minestom.server.entity.Player p : inst.getPlayers()) if (!Lobby.isBot(p)) return true;
        return false;
    }

    /** A waiting game of this mode that still has a seat for a bot, or null. */
    public static synchronized LatticeGame needingBot(String modeId) {
        if (gamesRef == null || modeId == null) return null;
        for (Object raw : gamesRef.all())
            if (raw instanceof LatticeGame lg && modeId.equalsIgnoreCase(lg.gameModeId()) && needsBots(lg)) return lg;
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

    /** Nobody real is left: the bots this class added leave the waiting game and the server. */
    private static void release(LatticeGame lg, FillState st) {
        st.bots.removeIf(b -> b.isRemoved() || b.entity().getInstance() != lg.instance());
        while (!st.bots.isEmpty()) {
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
        if (!waiting(lg) || lg.privateCode() != null) return false; // that one is only for those who have the code
        int max = lg.maxPlayers();
        return max > 0 && lg.gamePlayerCount() < max && lg.instance() != null;
    }

    private static void maybeFill(LatticeGame lg, long now) {
        FillState st = STATES.get(lg);
        if (st != null && waiting(lg) && !hasPlayer(lg) && !BACKGROUND.containsKey(lg)) release(lg, st);
        if (!needsBots(lg)) return;
        // A duel needs exactly one opponent; the second seat is filled at once every filler tick (Bukkit rule).
        if ("DUELS".equalsIgnoreCase(lg.family())) {
            if (st == null) STATES.put(lg, st = new FillState(1, now));
            if (now < st.nextAtMs) return;
            Bot b = spawnInto(lg);
            if (b == null) { st.failed++; st.nextAtMs = now + 500; } else { st.failed = 0; st.bots.add(b); }
            return;
        }
        if (st == null) STATES.put(lg, st = newState(now));
        // The countdown begins with half a lobby or less: whoever is still missing comes in the time that is left,
        // the last one three seconds before the start.
        int startsIn = lg.startsIn(), free = lg.maxPlayers() - lg.gamePlayerCount();
        if (startsIn >= 0) st.nextAtMs = Math.min(st.nextAtMs, now + Math.max(0, startsIn * 50L - 3000) / free);
        if (now < st.nextAtMs) return;
        Bot b = spawnInto(lg);
        if (b == null) { st.failed++; st.nextAtMs = now + 500; return; }
        st.failed = 0;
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
        List<MapInfo> fitting = catalogRef.arenas(mode);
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
