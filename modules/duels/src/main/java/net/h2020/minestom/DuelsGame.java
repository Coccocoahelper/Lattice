package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.UUID;

/**
 * A Duels game on Minestom: two players, one on each end of the arena, first death decides it.
 *
 * <p>Spawns are the map's own {@code duel.spawn.a} and {@code duel.spawn.b}. The headline result is the same for every
 * mode - one player left standing - so this is the shared skeleton the per-mode rules (sumo knockback, boxing hits,
 * the border, UHC regeneration) will hang off rather than eight separate games.
 */
public final class DuelsGame implements LatticeGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    public static final int COUNTDOWN_TICKS = 10 * 20;

    private final Arena arena;
    private final DuelsModes.Mode mode;
    private final Pos spawnA, spawnB;
    private final UUID[] slots = new UUID[2];

    private Runnable secondHook;
    private State state = State.WAITING;
    private UUID winner;
    /** Boxing: hits landed per player. */
    private final java.util.Map<UUID, Integer> hits = new java.util.HashMap<UUID, Integer>();
    private int countdown;
    private int ticks;
    private long endAt = -1;
    private boolean finished;
    private Task task;

    public DuelsGame(Arena arena) { this(arena, DuelsModes.CLASSIC); }

    public DuelsGame(Arena arena, DuelsModes.Mode mode) {
        this.arena = arena;
        this.mode = mode;
        this.spawnA = point("duel.spawn.a", new Pos(0, 64, 0));
        this.spawnB = point("duel.spawn.b", new Pos(0, 64, 0));
    }

    private Pos point(String key, Pos fallback) {
        double[] p = arena.map().point(key);
        return p == null ? fallback : new Pos(p[0], p[1], p[2], (float) p[3], 0f);
    }

    /** Boxing and Sumo keep a full hunger bar (no food in the kit). */
    public boolean keepsHungerFull() {
        return mode.win() == DuelsModes.Win.HITS || mode.sumo();
    }

    public boolean roundLive() { return state == State.PLAYING; }

    public boolean noHealthLoss() {
        return mode.win() == DuelsModes.Win.HITS || mode.sumo();
    }

    public DuelsModes.Mode mode() { return mode; }
    public Arena arena() { return arena; }
    public DuelsModes.Mode modeRaw() { return mode; }
    @Override public String gameId() {
        return "duels_" + Integer.toString(System.identityHashCode(this) & 0xfffff, 36);
    }
    @Override public String family() { return "DUELS"; }
    @Override public String gameMap() { return arena.map().name(); }
    @Override public String gameState() { return state.name(); }
    @Override public int gamePlayerCount() { return (slots[0] != null ? 1 : 0) + (slots[1] != null ? 1 : 0); }
    @Override public int maxPlayers() { return 2; }
    @Override public net.minestom.server.instance.Instance instance() { return arena.instance(); }
    @Override public Pos spectatorSpawn() { return spawnA; }
    @Override public boolean addPlayer(net.minestom.server.entity.Player p) {
        if (p == null) return false;
        int s = join(p.getUuid());
        if (s < 0) return false;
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
        for (int i = 0; i < 2; i++) {
            if (slots[i] == null) continue;
            net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(slots[i]);
            if (p != null) Lobby.send(p);
        }
    }
    private int playingTicks;
    /** NoDebuff: when the border started closing (in playing ticks), and how wide it is now. */
    private int borderStart = -1;
    private double borderRadius = 12.0;      // DuelsArena.RADIUS
    public State state() { return state; }
    public void onSecond(Runnable r) { this.secondHook = r; }
    public int ticks() { return ticks; }
    public int countdown() { return countdown; }
    public Pos spawnA() { return spawnA; }
    public Pos spawnB() { return spawnB; }

    /** Join the first free side. Returns 0 or 1, or -1 when the duel is full. */
    public int join(UUID player) {
        if (slotOf(player) >= 0) return slotOf(player);   // already in: do not take the other side too
        for (int i = 0; i < 2; i++) if (slots[i] == null) { slots[i] = player; break; }
        if (slots[0] != null && slots[1] != null && state == State.WAITING) {
            state = State.COUNTDOWN;
            countdown = COUNTDOWN_TICKS;
        }
        return slotOf(player);
    }

    /** The player in a duel slot (0 or 1), or null. */
    public UUID slot(int i) { return i >= 0 && i < 2 ? slots[i] : null; }

    public int slotOf(UUID player) {
        for (int i = 0; i < 2; i++) if (player.equals(slots[i])) return i;
        return -1;
    }

    public Pos spawnFor(UUID player) {
        int s = slotOf(player);
        return s == 0 ? spawnA : s == 1 ? spawnB : null;
    }

    /**
     * A melee hit landed on the opponent (Boxing).
     *
     * <p>Boxing is won by hits, not by health: the first to {@code hitTarget} wins, and a lead of {@code mercy}
     * also ends it. Any other mode ignores this - its win is a death.
     *
     * @return true when that hit ended the duel
     */
    public boolean onHit(UUID attacker, UUID victim) {
        if (state != State.PLAYING || mode.win() != DuelsModes.Win.HITS) return false;
        if (slotOf(attacker) < 0 || !victim.equals(opponentOf(attacker))) return false;
        int mine = hits.getOrDefault(attacker, 0) + 1;
        hits.put(attacker, mine);
        int theirs = hits.getOrDefault(victim, 0);
        if (mine >= mode.hitTarget() || mine - theirs >= mode.mercy()) {
            winner = attacker;
            state = State.ENDING;
            endAt = ticks + 5 * 20L;
            return true;
        }
        return false;
    }

    public int hits(UUID player) { return hits.getOrDefault(player, 0); }

    /**
     * A player fell out of the world - in Sumo the only way to lose, and the same end in every mode.
     *
     * @return true when that decided the duel
     */
    public boolean fell(UUID player) {
        if (state != State.PLAYING || slotOf(player) < 0) return false;
        winner = opponentOf(player);
        state = State.ENDING;
        endAt = ticks + 5 * 20L;
        return true;
    }

    /** One player died; the other takes the duel. */
    public boolean playerDied(UUID player) {
        if (state != State.PLAYING || slotOf(player) < 0) return false;
        state = State.ENDING;
        winner = opponentOf(player);
        endAt = ticks + 5 * 20L;
        return true;
    }

    /** A player left: the opponent takes the duel, and the slot is freed. */
    public void leave(UUID player) {
        if (state == State.PLAYING) playerDied(player);
        for (int i = 0; i < 2; i++) if (player != null && player.equals(slots[i])) slots[i] = null;
    }

    /** The opponent of the given player, or null. */
    public UUID opponentOf(UUID player) {
        int s = slotOf(player);
        return s < 0 ? null : slots[1 - s];
    }

    public UUID winner() { return winner; }

    /**
     * The border closes in on a schedule for the modes that have one: from the arena radius (12) down to 7 over the
     * time left after {@code borderAt} seconds. The instance's world border is shrunk to match, which is what a
     * modern client draws and enforces.
     */
    private void tickBorder() {
        if (mode.borderAt() <= 0 || playingTicks < mode.borderAt() * 20) return;
        if (borderStart < 0) borderStart = playingTicks;
        double left = Math.max(0, mode.roundSeconds() - mode.borderAt());
        double progress = Math.min(1.0, (double) (playingTicks - borderStart) / Math.max(1.0, left * 20));
        borderRadius = 12.0 - (12.0 - 7.0) * progress;
        arena.instance().setWorldBorder(arena.instance().getWorldBorder().withDiameter(borderRadius * 2));
    }

    public double borderRadius() { return borderRadius; }

    public void forceStart() {
        state = State.PLAYING;
        countdown = 0;
        // the kits go in when the duel begins
        for (int i = 0; i < 2; i++) {
            if (slots[i] == null) continue;
            net.minestom.server.entity.Player p = net.minestom.server.MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(slots[i]);
            if (p == null) continue;
            p.getInventory().clear();
            p.setHealth(20f);
            p.setFood(20);
            DuelsKits.apply(mode, p.getInventory());
            DuelsKits.applyEffects(mode, p);
        }
    }

    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager().buildTask(this::tick).repeat(TaskSchedule.tick(1)).schedule();
    }

    public void tick() {
        ticks++;
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        if (state == State.COUNTDOWN && --countdown <= 0) forceStart();
        if (state == State.ENDING) {
            if (!finished && endAt > 0 && ticks >= endAt) finishOnce();
            return;
        }
        if (state != State.PLAYING) return;
        playingTicks++;
        if (keepsHungerFull() && ticks % 20 == 0) {
            for (int i = 0; i < 2; i++) {
                if (slots[i] == null) continue;
                net.minestom.server.entity.Player p = net.minestom.server.MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(slots[i]);
                if (p != null) { p.setFood(20); p.setFoodSaturation(5f); }
            }
        }
        if (mode.win() == DuelsModes.Win.BORDER) tickBorder();
        // below y=0 is out of the world: in Sumo that is the whole game, and it loses the duel in every mode
        for (int i = 0; i < 2; i++) {
            if (slots[i] == null) continue;
            net.minestom.server.entity.Player p = net.minestom.server.MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(slots[i]);
            if (p != null && p.getPosition().y() < 0 && fell(slots[i])) return;
        }
        // a round that runs out is a draw - nobody wins, the duel simply ends
        if (playingTicks / 20 >= mode.roundSeconds()) {
            state = State.ENDING;
            endAt = ticks + 5 * 20L;
        }
    }

    private void finishOnce() {
        finished = true;
        for (int i = 0; i < 2; i++) {
            if (slots[i] == null) continue;
            net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(slots[i]);
            if (p != null) Lobby.send(p);
        }
    }

    public void stop() { if (task != null) { task.cancel(); task = null; } }

    public String report() {
        return arena.map().name() + " [duels " + mode.id() + "] " + state + " ticks=" + ticks
                + " players=" + (slots[0] != null ? 1 : 0) + (slots[1] != null ? 1 : 0);
    }
}
