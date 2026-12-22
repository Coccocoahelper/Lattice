package net.h2020.minestom;

import net.h2020.api.game.events.GameEvents;
import net.h2020.api.game.events.GameStateChangeEvent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.timer.TaskSchedule;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A practice session: one drill, one generated arena.
 *
 * <p>What is ported so far is the shell - the empty world with a stone platform (the Bukkit PracticeArena builds a
 * void world and lets the drill place everything), the player on it, and the timer. The drills themselves (what
 * counts, how it is scored, the HUD) are not ported yet, so nothing here ends the session.
 */
public final class PracticeGame implements LatticeGame {

    public enum State { WAITING, PLAYING, ENDING }

    private final GameModes.Mode mode;
    private final InstanceContainer instance;
    private Pos spawn = new Pos(0.5, 65, 0.5);
    private final Set<UUID> players = new LinkedHashSet<UUID>();
    private State state = State.WAITING;
    private int ticks;
    private int sidebarTicks;
    private final java.util.Random rnd = new java.util.Random();
    /** Ticks since the first player arrived - the drill's clock. */
    private int playingTicks;
    private net.minestom.server.timer.Task task;
    private final java.util.Set<UUID> countedShots = new java.util.HashSet<UUID>();
    /** Watcher -> the bot body they are watching (Bukkit PracticeGame.follow). */
    private final java.util.Map<UUID, UUID> following = new java.util.LinkedHashMap<UUID, UUID>();

    /** The bridging drill when this session is one of the two bridging modes, else null. */
    private final PracticeEventGame eventView = new PracticeEventGame(this);
    private final BridgingDrill bridging;
    /** The fireball-jump drill for practice_fireballjump, else null. */
    private final FireballJumpDrill fireballJump;
    /** The bow-aiming drill for practice_bow, else null. */
    private final BowDrill bow;
    /** The fireball-deflect drill for practice_fireball, else null. */
    private final FireballDrill fireballDrill;
    /** The game-sense drill for practice_gamesense, else null. */
    private final GameSenseDrill gameSense;
    /** The bed-defence drill for practice_beddefence, else null. */
    private final BedDefenceDrill bedDefence;
    /** The block-clutch drill for practice_blockclutch, else null. */
    private final BlockClutchDrill blockClutch;
    /** The block-in drill for practice_blockin, else null. */
    private final BlockInDrill blockIn;

    public PracticeGame(GameModes.Mode mode) {
        this.mode = mode;
        this.instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        // practice fireballs use the Lattice gadget (FireballGadget); don't arm Polyp's BedWars fireball here
        io.github.term4.polyp.Polyp.getInstance().profiles().setInstance(instance,
                io.github.term4.polyp.MechanicsKeys.PROJECTILES,
                io.github.term4.polyp.presets.vanilla18.Vanilla18.projectiles());
        if (mode.id().equals("practice_bridge") || mode.id().equals("practice_bridge_diagonal")) {
            bridging = new BridgingDrill(mode.id().endsWith("diagonal"));
            bridging.build(instance);
            fireballJump = null;
            bow = null;
            fireballDrill = null;
            gameSense = null;
            bedDefence = null;
            blockClutch = null;
            blockIn = null;
        } else if (mode.id().equals("practice_fireballjump")) {
            bridging = null;
            fireballJump = new FireballJumpDrill();
            fireballJump.build(instance);
            bow = null;
            fireballDrill = null;
            gameSense = null;
            bedDefence = null;
            blockClutch = null;
            blockIn = null;
        } else if (mode.id().equals("practice_bow")) {
            bridging = null;
            fireballJump = null;
            bow = new BowDrill();
            bow.build(instance);
            bow.spawnTargets(instance);
            spawn = bow.spawn();
            fireballDrill = null;
            gameSense = null;
            bedDefence = null;
            blockClutch = null;
            blockIn = null;
        } else if (mode.id().equals("practice_fireball")) {
            bridging = null;
            fireballJump = null;
            bow = null;
            fireballDrill = new FireballDrill();
            fireballDrill.build(instance);
            spawn = fireballDrill.spawn();
            gameSense = null;
            bedDefence = null;
            blockClutch = null;
            blockIn = null;
        } else if (mode.id().equals("practice_gamesense")) {
            bridging = null;
            fireballJump = null;
            bow = null;
            fireballDrill = null;
            gameSense = new GameSenseDrill();
            gameSense.build(instance);
            spawn = gameSense.spawn();
            bedDefence = null;
            blockClutch = null;
            blockIn = null;
        } else if (mode.id().equals("practice_beddefence")) {
            bridging = null;
            fireballJump = null;
            bow = null;
            fireballDrill = null;
            gameSense = null;
            bedDefence = new BedDefenceDrill();
            bedDefence.build(instance);
            spawn = bedDefence.spawn();
            blockClutch = null;
            blockIn = null;
        } else if (mode.id().equals("practice_blockclutch")) {
            bridging = null;
            fireballJump = null;
            bow = null;
            fireballDrill = null;
            gameSense = null;
            bedDefence = null;
            blockClutch = new BlockClutchDrill();
            blockClutch.build(instance);
            spawn = blockClutch.spawn();
            blockIn = null;
        } else if (mode.id().equals("practice_blockin")) {
            bridging = null;
            fireballJump = null;
            bow = null;
            fireballDrill = null;
            gameSense = null;
            bedDefence = null;
            blockClutch = null;
            blockIn = new BlockInDrill();
            blockIn.build(instance);
            spawn = blockIn.spawn();
        } else {
            bridging = null;
            fireballJump = null;
            bow = null;
            fireballDrill = null;
            gameSense = null;
            bedDefence = null;
            blockClutch = null;
            blockIn = null;
            // the drill's ground: a 9x9 stone platform in an empty world (the Bukkit PracticeArena's void world)
            for (int x = -4; x <= 4; x++)
                for (int z = -4; z <= 4; z++)
                    instance.setBlock(x, 64, z, Block.STONE);
        }
    }

    /** The bridging drill this session runs, or null. */
    public BridgingDrill bridging() { return bridging; }
    /** The fireball-jump drill this session runs, or null. */
    public FireballJumpDrill fireballJump() { return fireballJump; }
    /** The bow-aiming drill this session runs, or null. */
    public BowDrill bow() { return bow; }
    /** The fireball-deflect drill this session runs, or null. */
    public FireballDrill fireballDrill() { return fireballDrill; }
    /** The game-sense drill this session runs, or null. */
    public GameSenseDrill gameSense() { return gameSense; }
    /** The bed-defence drill this session runs, or null. */
    public BedDefenceDrill bedDefence() { return bedDefence; }
    /** The block-clutch drill this session runs, or null. */
    public BlockClutchDrill blockClutch() { return blockClutch; }
    /** The block-in drill this session runs, or null. */
    public BlockInDrill blockIn() { return blockIn; }

    private void setState(State to) {
        State from = state;
        if (from == to) return;
        state = to;
        GameEvents.fire(new GameStateChangeEvent(eventView, apiState(from), apiState(to)));
    }

    private static net.h2020.api.game.GameState apiState(State s) {
        return switch (s) {
            case PLAYING -> net.h2020.api.game.GameState.PLAYING;
            case ENDING -> net.h2020.api.game.GameState.ENDING;
            default -> net.h2020.api.game.GameState.WAITING;
        };
    }

    /** Start ticking the session. */
    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager().buildTask(this::tick).repeat(TaskSchedule.tick(1)).schedule();
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }

    public void tick() {
        ticks++;
        if (state == State.PLAYING) playingTicks++;
        if (++sidebarTicks % 20 == 0) updateSidebar();
        if (bow != null && state == State.PLAYING) {
            // real arrows (Polyp's legacy bow) that reach a standing bot target count as hits
            for (net.minestom.server.entity.Entity e
                    : new java.util.ArrayList<net.minestom.server.entity.Entity>(instance.getEntities())) {
                if (!(e instanceof io.github.term4.polyp.mechanics.projectile.entities.arrow.ArrowEntity arrow)) continue;
                if (!(arrow.getShooter() instanceof net.minestom.server.entity.Player shooter)) continue;
                if (!players.contains(shooter.getUuid())) continue;
                if (countedShots.add(arrow.getUuid())) bow.onShoot(shooter.getUuid());
                Pos ap = arrow.getPosition();
                int idx = bow.targetIndexNear(ap.x(), ap.y(), ap.z());
                if (idx < 0) continue;
                double dist = ap.distance(shooter.getPosition());
                bow.onArrowHit(shooter.getUuid(), idx, ap.x(), ap.z(), dist);
                arrow.remove();
                countedShots.remove(arrow.getUuid());
            }
        }
        if (blockClutch != null && state == State.PLAYING) {
            java.util.List<net.minestom.server.entity.Player> alive =
                    new java.util.ArrayList<net.minestom.server.entity.Player>();
            for (UUID id : players) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(id);
                if (p != null) alive.add(p);
            }
            blockClutch.tick(instance, alive, ticks);
        }
        if (gameSense != null && state == State.PLAYING) {
            for (UUID id : new java.util.ArrayList<UUID>(players)) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(id);
                if (p != null) gameSense.tick(p, ticks);
            }
        }
        if (fireballDrill != null && state == State.PLAYING) {
            java.util.List<net.minestom.server.entity.Player> alive =
                    new java.util.ArrayList<net.minestom.server.entity.Player>();
            for (UUID id : players) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(id);
                if (p != null) alive.add(p);
            }
            fireballDrill.tick(instance, alive, rnd);
        }
        if (fireballJump != null && state == State.PLAYING) {
            for (UUID id : new java.util.ArrayList<UUID>(players)) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(id);
                if (p == null) continue;
                if (p.getPosition().y() < 0) { resetPlayer(p); continue; }
                if (fireballJump.tick(id, p.getPosition(), p.isOnGround(), p.getVelocity().y(), ticks)) {
                    p.sendMessage(net.kyori.adventure.text.Component.text("Crossed! " + fireballJump.hud(id)));
                    resetPlayer(p);
                }
            }
        }
        if (state == State.PLAYING) {
            for (UUID id : new java.util.ArrayList<UUID>(players)) {
                net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(id);
                if (p == null) continue;
                if (p.getPosition().y() < 0 && bridging == null && fireballJump == null && blockClutch == null)
                    resetPlayer(p);
                if (ticks % 5 == 0) {
                    String hud = hudFor(id);
                    if (hud != null) p.sendActionBar(net.kyori.adventure.text.Component.text(hud));
                }
            }
        }
        if (bridging == null || state != State.PLAYING) return;
        for (UUID id : new java.util.ArrayList<UUID>(players)) {
            net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager()
                    .getOnlinePlayerByUuid(id);
            if (p == null) continue;
            if (p.getPosition().y() < 0) {         // fell out of the arena
                bridging.fell(id);
                resetPlayer(p);
                continue;
            }
            BridgingDrill.Crossing c = bridging.observe(id, p.getPosition(), ticks);
            if (c != null) {
                p.sendMessage(net.kyori.adventure.text.Component.text("Crossed in " + c.ms() + " ms with "
                        + c.blocks() + " blocks (gap " + c.gap() + ")"));
                bridging.grow();
                bridging.build(instance);          // the longer gap replaces the old layout
            }
        }
    }

    /** Current action-bar line for a player (used by /practice stats). */
    public String hud(java.util.UUID id) { return hudFor(id); }

    private String hudFor(UUID id) {
        if (bridging != null) return bridging.hud(id);
        if (fireballJump != null) return fireballJump.hud(id);
        if (bow != null) return bow.hud(id);
        if (fireballDrill != null) return fireballDrill.hud(id);
        if (gameSense != null) return gameSense.hud(id);
        if (bedDefence != null) return bedDefence.hud(id);
        if (blockClutch != null) return blockClutch.hud(id);
        if (blockIn != null) return blockIn.hud(id);
        return null;
    }

    /** Watch a body: spectator, dropped at it once so the view starts on the bot that is bridging. */
    public void follow(Player watcher, Player target) {
        if (watcher == null || target == null) return;
        following.put(watcher.getUuid(), target.getUuid());
        watcher.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
        watcher.setAllowFlying(true);
        watcher.setFlying(true);
        watcher.teleport(target.getPosition().add(0, 1.2, 0));
        watcher.sendMessage(net.kyori.adventure.text.Component.text(
                "\u00a77Spectating \u00a7f" + target.getUsername() + "\u00a77. Fly to look around."));
    }

    public boolean isFollowing(Player p) { return p != null && following.containsKey(p.getUuid()); }

    /** A player died in a drill: the drill loses its run and the body comes back next tick. */
    public void handleDeath(Player p) {
        if (p == null || !players.contains(p.getUuid())) return;
        if (bridging != null) bridging.fell(p.getUuid());
        if (fireballJump != null) fireballJump.hud(p.getUuid());
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (p.isOnline() && players.contains(p.getUuid())) resetPlayer(p);
        }).delay(TaskSchedule.tick(1)).schedule();
    }

    /** Teleport back to the drill's spawn with a fresh kit, full health and no effects. */
    public void resetPlayer(Player player) {
        if (following.containsKey(player.getUuid())) {
            player.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            return;
        }
        player.clearEffects();
        player.setHealth(20f);
        player.setFood(20);
        player.setFoodSaturation(5f);
        player.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
        player.getInventory().clear();
        if (bridging != null) bridging.applyKit(player.getInventory());
        if (fireballJump != null) fireballJump.applyKit(player.getInventory());
        if (bow != null) bow.applyKit(player.getInventory());
        if (fireballDrill != null) fireballDrill.applyKit(player.getInventory());
        if (gameSense != null) gameSense.applyKit(player.getInventory());
        if (bedDefence != null) bedDefence.applyKit(player.getInventory());
        if (blockClutch != null) blockClutch.applyKit(player.getInventory());
        if (blockIn != null) blockIn.applyKit(player.getInventory());
        player.setVelocity(new net.minestom.server.coordinate.Vec(0, 0, 0));
        player.teleport(spawn);
    }

    /** Put a player on the platform and start the drill clock. */
    public void join(Player player) {
        players.add(player.getUuid());
        if (player.getInstance() == instance) player.teleport(spawn);
        else player.setInstance(instance, spawn);
        resetPlayer(player);
        if (state == State.WAITING) setState(State.PLAYING);
        updateSidebar();
    }

    /** A player left the session; an empty session is over. */
    public void leave(UUID player) {
        following.remove(player);
        players.remove(player);
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(player);
        if (p != null) LobbySidebar.hide(p);
        if (players.isEmpty()) setState(State.ENDING);
    }

    /** Render the sidebar.yml practice board for this session (main's PracticeGame.updateSidebar). */
    private void updateSidebar() {
        java.util.Map<String, String> vars = new java.util.LinkedHashMap<String, String>();
        vars.put("drill", mode.displayName());
        vars.put("id", gameId());
        vars.put("players", String.valueOf(players.size()));
        long seconds = Math.max(0, playingTicks / 20L);
        vars.put("session", String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60));
        java.util.Set<String> flags = new java.util.HashSet<String>();
        flags.add("practice");
        flags.add(mode.id().replace("practice_", "").replace("-", ""));
        for (UUID id : new java.util.ArrayList<UUID>(players)) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p == null) continue;
            String hud = hudFor(id);
            String progress = hud == null ? "" : hud.split(" \\| ")[0];
            vars.put("practice_progress", progress);
            if (bedDefence != null) {
                vars.put("done", String.valueOf(bedDefence.done(id)));
                long best = bedDefence.bestMs(id);
                vars.put("best", best == 0 ? "-" : best + "ms");
                vars.put("level", String.valueOf(bedDefence.level()));
                vars.put("levels", String.valueOf(bedDefence.levels()));
                vars.put("blocks", "");
                if (bedDefence.levels() > 1) flags.add("levelled");
                if (best > 0) flags.add("scored");
            } else if (bridging != null) {
                vars.put("best", "-");
                vars.put("done", "-");
                vars.put("level", "1");
                vars.put("levels", "-");
                vars.put("blocks", String.valueOf(bridging.gapBlocks()));
            } else if (blockIn != null) {
                long best = blockIn.bestMs(id);
                vars.put("best", best == 0 ? "-" : best + "ms");
                vars.put("done", "-");
                vars.put("level", "1");
                vars.put("levels", "-");
                vars.put("blocks", "");
                if (best > 0) flags.add("scored");
            } else {
                vars.put("best", "-");
                vars.put("done", "-");
                vars.put("level", "1");
                vars.put("levels", "-");
                vars.put("blocks", "");
            }
            LobbySidebar.showBoard(p, "practice", vars, flags, "\u00a7b\u00a7lPRACTICE");
        }
    }

    public GameModes.Mode mode() { return mode; }
    public InstanceContainer instance() { return instance; }
    public Pos spawn() { return spawn; }
    public State state() { return state; }
    public int ticks() { return ticks; }
    public int playingTicks() { return playingTicks; }
    public int players() { return players.size(); }
    public String id() { return mode.id(); }
    @Override public String gameId() { return "practice_" + Integer.toString(System.identityHashCode(this) & 0xfffff, 36); }
    @Override public String family() { return "PRACTICE"; }
    @Override public String gameMap() { return mode.displayName(); }
    @Override public String gameState() { return state.name(); }
    @Override public int gamePlayerCount() { return players.size(); }
    @Override public int maxPlayers() { return 1; }
    @Override public Pos spectatorSpawn() { return spawn; }
    @Override public boolean addPlayer(Player player) { if (player == null) return false; join(player); return true; }
    @Override public void forceStart() { if (state == State.WAITING) state = State.PLAYING; }
    @Override public void shutdown() {
        stop();
        state = State.ENDING;
        for (java.util.UUID id : new java.util.ArrayList<java.util.UUID>(players)) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (p != null) Lobby.send(p);
        }
    }

    public String report() {
        return "Practice " + mode.id() + ": state=" + state + " ticks=" + ticks + " players=" + players.size();
    }
}
