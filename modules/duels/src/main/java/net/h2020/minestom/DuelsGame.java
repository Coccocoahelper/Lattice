package net.h2020.minestom;

import net.h2020.api.core.PlayAgainFlow;
import net.h2020.api.game.events.GameEvents;
import net.h2020.api.game.events.GameKillEvent;
import net.h2020.api.game.events.GameStateChangeEvent;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A Duels game on Minestom: two players, one arena, one mode.
 *
 * <p>Spawns are the map's own {@code duel.spawn.a} and {@code duel.spawn.b}. The per-mode rules (sumo knockback,
 * boxing hits, the border, UHC regeneration) hang off this shared skeleton.
 */
public final class DuelsGame implements LatticeGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    public static final int COUNTDOWN_TICKS = 3 * 20;
    public static final int END_TICKS = 5 * 20;

    private final Arena arena;
    private final DuelsModes.Mode mode;
    private final Pos spawnA, spawnB;
    private final UUID[] slots = new UUID[2];
    private final DuelsEventGame eventView = new DuelsEventGame(this);
    private final Map<UUID, Integer> hits = new LinkedHashMap<UUID, Integer>();
    private final Map<UUID, Long> lastHitAt = new LinkedHashMap<UUID, Long>();
    private final Map<UUID, UUID> lastAttacker = new LinkedHashMap<UUID, UUID>();

    private Runnable secondHook;
    private State state = State.WAITING;
    private UUID winner;
    private int countdown;
    private int ticks;
    private long endAt = -1;
    private boolean finished;
    private Task task;
    private int playingTicks;
    /** NoDebuff: when the border started closing (in playing ticks), and how wide it is now. */
    private int borderStart = -1;
    private double borderRadius;
    /** Where the border closes in on, and from how far: the middle between the starts and all the ground around them. */
    private final double borderX, borderZ, borderFrom;
    private boolean borderWarned;

    public DuelsGame(Arena arena) { this(arena, DuelsModes.CLASSIC); }

    public DuelsGame(Arena arena, DuelsModes.Mode mode) {
        this.arena = arena;
        this.mode = mode;
        this.spawnA = point("duel.spawn.a", new Pos(0, 64, 0));
        this.spawnB = point("duel.spawn.b", new Pos(0, 64, 0));
        this.borderX = (spawnA.x() + spawnB.x()) / 2;
        this.borderZ = (spawnA.z() + spawnB.z()) / 2;
        this.borderFrom = Math.max(12, Math.max(Math.abs(spawnA.x() - spawnB.x()), Math.abs(spawnA.z() - spawnB.z())) / 2 + 12);
        this.borderRadius = borderFrom;
        // no health comes back by itself in a duel, a full food bar or not
        io.github.term4.polyp.Polyp.getInstance().profiles().setInstance(arena.instance(),
                io.github.term4.polyp.MechanicsKeys.HUNGER,
                io.github.term4.polyp.presets.vanilla18.Vanilla18.hunger().toBuilder().naturalRegen(false).build());
        Games.register(arena.instance(), this);
        GameEvents.fire(new GameStateChangeEvent(eventView, null,
                net.h2020.api.game.GameState.WAITING));
    }

    private Pos point(String key, Pos fallback) {
        double[] p = arena.map().point(key);
        return p == null ? fallback : new Pos(p[0], p[1], p[2], (float) p[3], 0f);
    }

    private void setState(State to) {
        State from = state;
        if (from == to) return;
        state = to;
        GameEvents.fire(new GameStateChangeEvent(eventView, apiState(from), apiState(to)));
    }

    private static net.h2020.api.game.GameState apiState(State s) {
        return switch (s) {
            case COUNTDOWN -> net.h2020.api.game.GameState.STARTING;
            case PLAYING -> net.h2020.api.game.GameState.PLAYING;
            case ENDING -> net.h2020.api.game.GameState.ENDING;
            default -> net.h2020.api.game.GameState.WAITING;
        };
    }

    private Player online(UUID id) {
        return id == null ? null : MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
    }

    private List<Player> onlinePlayers() {
        List<Player> out = new ArrayList<Player>();
        for (int i = 0; i < 2; i++) {
            Player p = online(slots[i]);
            if (p != null) out.add(p);
        }
        return out;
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
    @Override public String gameModeId() { return mode.id(); }
    @Override public int gamePlayerCount() { return (slots[0] != null ? 1 : 0) + (slots[1] != null ? 1 : 0); }
    @Override public int maxPlayers() { return 2; }
    @Override public int startsIn() { return state == State.COUNTDOWN ? countdown : -1; }
    @Override public net.minestom.server.instance.Instance instance() { return arena.instance(); }
    @Override public Pos spectatorSpawn() { return spawnA; }
    @Override public boolean addPlayer(Player p) {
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
        setState(State.ENDING);
        finished = true;
        for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) Lobby.send(p);
    }
    public State state() { return state; }
    public void onSecond(Runnable r) { this.secondHook = r; }
    public int ticks() { return ticks; }
    public int countdown() { return countdown; }
    public Pos spawnA() { return spawnA; }
    public Pos spawnB() { return spawnB; }

    /** Join the first free side. Returns 0 or 1, or -1 when the duel is full. */
    public int join(UUID player) {
        if (player == null) return -1;
        if (state == State.ENDING) return -1;
        if (slotOf(player) >= 0) return slotOf(player);   // already in: do not take the other side too
        if (state == State.WAITING || state == State.COUNTDOWN) BotSeats.make(this, online(player));
        for (int i = 0; i < 2; i++) if (slots[i] == null) { slots[i] = player; break; }
        hits.putIfAbsent(player, 0);
        Player p = online(player);
        if (p != null) {
            p.getInventory().clear();
            DuelsKits.apply(mode, p.getInventory());
            DuelsKits.applyEffects(mode, p);
            p.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE);
            p.setHealth(20f);
            p.setFood(20);
            p.sendMessage(Component.text("\u00a7eYou joined \u00a7b\u00a7l" + mode.display() + "\u00a7e duel \u00a77("
                    + gamePlayerCount() + "/2)"));
        }
        if (slots[0] != null && slots[1] != null && state == State.WAITING) {
            setState(State.COUNTDOWN);
            countdown = COUNTDOWN_TICKS;
            for (Player q : onlinePlayers()) {
                Titles.show(q, "\u00a7e\u00a7l" + mode.display(), "\u00a77The duel begins...", 0, 20, 10);
                Sounds.play(q, Sounds.NOTE_PLING);
            }
        }
        return slotOf(player);
    }

    /** The player in a duel slot (0 or 1), or null. */
    public UUID slot(int i) { return i >= 0 && i < 2 ? slots[i] : null; }

    public int slotOf(UUID player) {
        if (player == null) return -1;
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
     * @return true when that hit ended the duel
     */
    public boolean onHit(UUID attacker, UUID victim) {
        if (state != State.PLAYING || slotOf(attacker) < 0 || !victim.equals(opponentOf(attacker))) return false;
        lastAttacker.put(victim, attacker);
        lastHitAt.put(victim, System.currentTimeMillis());
        if (mode.win() != DuelsModes.Win.HITS) return false;
        int mine = hits.getOrDefault(attacker, 0) + 1;
        hits.put(attacker, mine);
        int theirs = hits.getOrDefault(victim, 0);
        if (mine >= mode.hitTarget() || mine - theirs >= mode.mercy()) {
            Player a = online(attacker);
            if (a != null) a.sendActionBar(Component.text("\u00a7aHits: \u00a7f" + mine + " \u00a77(+" + (mine - theirs) + ")"));
            endMatch(attacker, victim);
            return true;
        }
        Player pa = online(attacker), pv = online(victim);
        if (pa != null) {
            pa.sendActionBar(Component.text("\u00a7aHits: \u00a7f" + mine + " \u00a77(\u00a7a+" + (mine - theirs) + "\u00a77)"));
            Sounds.play(pa, Sounds.CLICK);
        }
        if (pv != null) {
            pv.sendActionBar(Component.text("\u00a7cHits: \u00a7f" + theirs + " \u00a77(\u00a7c" + (theirs - mine) + "\u00a77)"));
        }
        return false;
    }

    public int hits(UUID player) { return hits.getOrDefault(player, 0); }

    /**
     * A player fell out of the world - in Sumo the only way to lose, and the same end in every mode.
     */
    public boolean fell(UUID player) {
        if (state != State.PLAYING || slotOf(player) < 0) return false;
        endMatch(opponentOf(player), player);
        return true;
    }

    /** One player died; the other takes the duel. */
    public boolean playerDied(UUID player) {
        return playerDied(player, opponentOf(player));
    }

    public boolean playerDied(UUID player, UUID killer) {
        if (state != State.PLAYING || slotOf(player) < 0) return false;
        UUID credit = lastAttacker.get(player);
        Long at = lastHitAt.get(player);
        if (credit == null || at == null || System.currentTimeMillis() - at > 8000L) credit = killer;
        Player victim = online(player);
        Player kp = online(credit);
        GameEvents.fire(new GameKillEvent(eventView, victim, kp, true));
        endMatch(credit == null ? opponentOf(player) : credit, player);
        return true;
    }

    /** A player left: the opponent takes the duel, and the slot is freed. */
    public void leave(UUID player) {
        if (state == State.PLAYING) playerDied(player, opponentOf(player));
        for (int i = 0; i < 2; i++) if (player != null && player.equals(slots[i])) slots[i] = null;
        if (state == State.COUNTDOWN && gamePlayerCount() < 2) setState(State.WAITING); // it starts anew with the next one
    }

    /** Only watching: neither of the two fighters, or the one who has just lost. */
    /** Nothing is built, poured or broken before the round begins and after it is over. */
    @Override public String placeDenial(Player p, net.minestom.server.coordinate.BlockVec pos, net.minestom.server.instance.block.Block block) {
        return canBreak(p, pos, block) ? null : "\u00a7cYou can't place blocks right now!";
    }
    @Override public boolean canBreak(Player p, net.minestom.server.coordinate.BlockVec pos, net.minestom.server.instance.block.Block block) {
        return state == State.PLAYING && p != null && !isGhost(p);
    }

    @Override public boolean isGhost(Player p) {
        return p != null && (slotOf(p.getUuid()) < 0 || p.getGameMode() == net.minestom.server.entity.GameMode.SPECTATOR);
    }

    /** The opponent of the given player, or null. */
    public UUID opponentOf(UUID player) {
        int s = slotOf(player);
        return s < 0 ? null : slots[1 - s];
    }

    public UUID winner() { return winner; }

    /**
     * The border closes in on a schedule for the modes that have one: from the whole arena down to 7 over the
     * time left after {@code borderAt} seconds.
     */
    private void tickBorder() {
        if (mode.borderAt() <= 0 || playingTicks < mode.borderAt() * 20) return;
        if (borderStart < 0) {
            borderStart = playingTicks;
            for (Player p : onlinePlayers()) {
                p.sendMessage(Component.text("\u00a7c\u00a7lThe border is closing in!"));
                Sounds.play(p, Sounds.WITHER_SPAWN);
            }
            borderWarned = true;
        }
        double left = Math.max(0, mode.roundSeconds() - mode.borderAt());
        double progress = Math.min(1.0, (double) (playingTicks - borderStart) / Math.max(1.0, left * 20));
        borderRadius = borderFrom - (borderFrom - 7.0) * progress;
        arena.instance().setWorldBorder(arena.instance().getWorldBorder().withCenter(borderX, borderZ).withDiameter(borderRadius * 2));
        for (Player p : onlinePlayers()) {
            Pos l = p.getPosition();
            double x = l.x() - borderX, z = l.z() - borderZ;
            if (Math.max(Math.abs(x), Math.abs(z)) > borderRadius && playingTicks % 10 == 0) {
                float hp = Math.max(0f, p.getHealth() - 1f);
                p.setHealth(hp);
                if (hp <= 0f) { playerDied(p.getUuid()); return; }
                double len = Math.sqrt(x * x + z * z);
                if (len > 1e-4) {
                    p.setVelocity(p.getVelocity().add(new Vec(-x / len, 0.15, -z / len).mul(0.35 * net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND)));
                }
            }
        }
    }

    public double borderRadius() { return borderRadius; }
    public boolean borderCloses() { return borderStart >= 0; }
    public boolean borderWarned() { return borderWarned; }

    public void forceStart() {
        if (state == State.PLAYING) return;
        startRound();
    }

    private void startRound() {
        countdown = 0;
        setState(State.PLAYING);
        playingTicks = 0;
        borderStart = -1;
        borderWarned = false;
        borderRadius = borderFrom;
        hits.clear();
        for (int i = 0; i < 2; i++) if (slots[i] != null) hits.put(slots[i], 0);
        for (int i = 0; i < 2; i++) {
            Player p = online(slots[i]);
            if (p == null) continue;
            p.getInventory().clear();
            p.clearEffects();
            p.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
            Pos sp = i == 0 ? spawnA : spawnB;
            if (p.getInstance() == arena.instance()) p.teleport(sp);
            else p.setInstance(arena.instance(), sp);
            p.setHealth(20f);
            p.setFood(20);
            p.setFoodSaturation(5f);
            DuelsKits.apply(mode, p.getInventory());
            DuelsKits.applyEffects(mode, p);
            Titles.show(p, "\u00a7a\u00a7lFIGHT!", "\u00a77" + mode.display(), 0, 20, 10);
            Sounds.play(p, Sounds.ENDERDRAGON_GROWL);
        }
    }

    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager().buildTask(this::tick).repeat(TaskSchedule.tick(1)).schedule();
    }

    public void tick() {
        ticks++;
        if (secondHook != null && ticks % 20 == 0) secondHook.run();
        if (state == State.COUNTDOWN) {
            countdown--;
            if (countdown > 0 && countdown % 20 == 0) {
                int sec = countdown / 20;
                if (sec <= 3) {
                    for (Player p : onlinePlayers()) {
                        Titles.show(p, "\u00a7a\u00a7l" + sec, "\u00a77" + mode.display(), 0, 20, 10);
                        Sounds.play(p, Sounds.NOTE_PLING);
                    }
                }
            }
            if (countdown <= 0) startRound();
            return;
        }
        if (state == State.ENDING) {
            if (!finished && endAt > 0 && ticks >= endAt) finishOnce();
            return;
        }
        if (state != State.PLAYING) return;
        playingTicks++;
        // a hit in Boxing and Sumo shows but costs nothing, and what slips through does not add up
        if (noHealthLoss() && ticks % 10 == 0) for (Player p : onlinePlayers()) if (!p.isDead() && p.getHealth() < 20f) p.setHealth(20f);
        if (keepsHungerFull() && ticks % 20 == 0) {
            for (Player p : onlinePlayers()) { p.setFood(20); p.setFoodSaturation(5f); }
        }
        tickBorder();
        // out of the world loses the duel in every mode, and off the platform is the whole game in Sumo
        double floor = mode.sumo() ? spawnA.y() - 2 : 0;
        for (int i = 0; i < 2; i++) {
            Player p = online(slots[i]);
            if (p != null && p.getPosition().y() < floor && fell(slots[i])) return;
        }
        // a round that runs out is a draw - nobody wins, the duel simply ends
        if (playingTicks / 20 >= mode.roundSeconds()) {
            endMatch(null, null);
        }
    }

    /** Summary block lines: winner + hits, matching the Bukkit DuelsGame.endMatch screen. */
    public List<String> summaryLines() {
        List<String> block = new ArrayList<String>();
        block.add("\u00a77\u00a7m------------------------------------------------");
        block.add("\u00a7f\u00a7lDuels \u00a77- " + mode.display());
        block.add("");
        if (winner == null) {
            block.add("\u00a7eWinner \u00a77- \u00a77Nobody");
        } else {
            Player w = online(winner);
            block.add("\u00a7eWinner \u00a77- \u00a7f" + (w == null ? "?" : w.getUsername()));
        }
        if (mode.win() == DuelsModes.Win.HITS) {
            for (int i = 0; i < 2; i++) {
                if (slots[i] == null) continue;
                Player q = online(slots[i]);
                block.add("\u00a77" + (q == null ? slots[i].toString().substring(0, 6) : q.getUsername())
                        + ": \u00a7f" + hits(slots[i]) + " hits");
            }
        }
        block.add("\u00a77\u00a7m------------------------------------------------");
        return block;
    }

    private void endMatch(UUID matchWinner, UUID loser) {
        if (state == State.ENDING) return;
        winner = matchWinner;
        setState(State.ENDING);
        endAt = ticks + END_TICKS;
        List<String> block = summaryLines();
        GameModes.Mode gm = GameModes.byId(mode.id());
        for (int i = 0; i < 2; i++) {
            if (slots[i] == null) continue;
            Player p = online(slots[i]);
            if (p == null) continue;
            for (String l : block) p.sendMessage(Component.text(l));
            if (gm != null) PlayAgainFlow.record(p, gm, arena.map().name());
            LastMode.record(p, gm);
            boolean won = matchWinner != null && matchWinner.equals(slots[i]);
            if (won) {
                Titles.show(p, "\u00a76\u00a7lVICTORY!", "\u00a77You won the duel!", 5, 60, 20);
                Sounds.play(p, Sounds.LEVEL_UP);
            } else {
                Titles.show(p, "\u00a7c\u00a7lDEFEAT", matchWinner == null ? "\u00a77The duel was a draw."
                        : "\u00a77You lost the duel.", 5, 60, 20);
            }
            PlayAgainFlow.giveAndPrompt(p, won, false);
        }
    }

    private void finishOnce() {
        finished = true;
        // everybody in the world, those who only watch too
        for (Player p : new ArrayList<Player>(arena.instance().getPlayers())) {
            Titles.clear(p.getUuid());
            Lobby.send(p);
        }
    }

    public void stop() { if (task != null) { task.cancel(); task = null; } }

    public String report() {
        return arena.map().name() + " [duels " + mode.id() + "] " + state + " ticks=" + ticks
                + " players=" + (slots[0] != null ? 1 : 0) + (slots[1] != null ? 1 : 0);
    }
}
