package net.h2020.minestom.ai.brain;

import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.api.game.BedwarsView;
import net.h2020.minestom.ai.api.game.GameState;
import net.h2020.minestom.ai.api.game.GameTeam;
import net.h2020.minestom.ai.api.game.TeamColor;
import net.h2020.minestom.ai.BotAI;
import net.h2020.minestom.ai.brain.bedwars.BedDefense;
import net.h2020.minestom.ai.brain.bedwars.BwTask;
import net.h2020.minestom.ai.brain.bedwars.CollectTask;
import net.h2020.minestom.ai.brain.bedwars.DefendTask;
import net.h2020.minestom.ai.brain.bedwars.GuardTask;
import net.h2020.minestom.ai.brain.bedwars.HoldOutTask;
import net.h2020.minestom.ai.brain.bedwars.StepOutTask;
import net.h2020.minestom.ai.brain.bedwars.Role;
import net.h2020.minestom.ai.brain.bedwars.SalvageTask;
import net.h2020.minestom.ai.brain.bedwars.RushTask;
import net.h2020.minestom.ai.brain.bedwars.ShareTask;
import net.h2020.minestom.ai.brain.bedwars.ShopPlanner;
import net.h2020.minestom.ai.brain.bedwars.ShopTask;
import net.h2020.minestom.ai.brain.bedwars.TravelBlocks;
import net.h2020.minestom.ai.brain.bedwars.TeamPlay;
import net.h2020.minestom.ai.brain.bedwars.TeamJobs;
import net.h2020.minestom.ai.brain.bedwars.ScoutModel;
import net.h2020.minestom.ai.brain.bedwars.DepositTask;
import net.h2020.minestom.ai.brain.bedwars.HuntTask;
import net.h2020.minestom.ai.brain.bedwars.WithdrawTask;
import net.h2020.minestom.ai.brain.bedwars.GiftTask;
import net.h2020.minestom.ai.brain.bedwars.VoidTask;
import net.h2020.minestom.ai.perception.TeamTalk;
import net.h2020.minestom.ai.brain.bedwars.EndChestTask;
import net.h2020.minestom.ai.brain.bedwars.VoidItemsTask;
import net.h2020.minestom.ai.inv.Inv;
import net.h2020.minestom.ai.nav.NavOptions;
import net.h2020.minestom.ai.perception.Sighting;
import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Bed Wars decision layer: a utility-scored task selector over shop trips, iron collection, bed defense, rushing,
 * diamond/emerald runs, team upgrades, guarding and resource sharing, with fight and "enemy at our bed" interrupts.
 * Roles (defender / rusher / farmer) come from personality and, in team modes, from coordination among the
 * team's bots (one defends, one rushes). Reacts to BED DESTRUCTION (final-life caution), respawns (re-buys gear).
 */
public final class BedwarsBrain extends GameBrain {
    private final BedwarsView view;
    /** Where the chests of our base stand, for {@link WithdrawTask}, and when that was looked up. */
    public java.util.List<net.h2020.minestom.ai.compat.block.Block> baseChests;
    public long baseChestsAt;
    private TeamColor color;
    private Role role = Role.FARMER;
    private BwTask task;
    /** Surroundings snapshot: behind us, heard sounds, third parties. */
    private net.h2020.minestom.ai.perception.Awareness aware;
    /** Idle watchdog: position and tick of the last real movement. */
    private double lastX = Double.NaN, lastZ = Double.NaN;
    private long lastMovedTick;
    /** Purpose-first placement: seal, deny a landing, escape. Runs between the fight and the chore. */
    private net.h2020.minestom.ai.combat.PlacementPlanner planner;
    private long taskStartTick;
    private int taskStartIron;
    private BedDefense defense;
    private TravelBlocks travelBlocks;
    private IdleBehavior pregame;
    private long playStart = -1;
    private long nextDecision;
    private boolean bedWasAlive = true;
    private boolean finalLife;
    private boolean justRespawned;
    private long lastShare = -100000;
    private long lastDeposit = -100000;
    private long lastHuntTry = -100000;
    private boolean roleRewarded;
    /** Last decide() inputs and scores, for /bot why <name>. */
    private double[] lastScores;
    private boolean lastCanShop;
    private TeamColor lastTarget;
    private int lastBlocks, lastGsec;
    private String lastJob = "-";

    public String whyString() {
        StringBuilder sb = new StringBuilder();
        sb.append("role=").append(role).append(" task=").append(task == null ? "-" : task.name())
                .append(" blocks=").append(lastBlocks).append(" canShop=").append(lastCanShop)
                .append(" target=").append(lastTarget).append(" gsec=").append(lastGsec)
                .append(" teamJob=").append(lastJob);
        sb.append(" | shop=").append(f(lastScores, 0)).append(" upg=").append(f(lastScores, 1))
                .append(" iron=").append(f(lastScores, 2)).append(" defend=").append(f(lastScores, 3))
                .append(" rush=").append(f(lastScores, 4)).append(" dia=").append(f(lastScores, 5))
                .append(" em=").append(f(lastScores, 6)).append(" guard=").append(f(lastScores, 7));
        BwTask t = task;
        if (t != null) sb.append(" | goal=").append(t.goal() == null ? "-" : t.goal().getBlockX() + "," + t.goal().getBlockZ());
        sb.append(" | nav=").append(ctx.nav.active() ? (ctx.nav.bridging() ? "bridging" : "walking") : "idle")
                .append(" inv iron=").append(Inv.count(ctx.player, net.h2020.minestom.ai.compat.Material.IRON_INGOT))
                .append(" gold=").append(Inv.count(ctx.player, net.h2020.minestom.ai.compat.Material.GOLD_INGOT));
        return sb.toString();
    }

    private static String f(double[] a, int i) {
        return a == null || i >= a.length ? "-" : String.format(java.util.Locale.ROOT, "%.2f", a[i]);
    }
    private static boolean loggedTaskError;
    private long campSince = -1;
    private int campReports;
    private int defendStalls;            // consecutive defences that left the wall no better than they found it
    private long lastEnemySeen = -1;     // last tick any enemy was visible at all         // tick we started loitering at our own base with no enemy near
    private long lastRoleCheck = -1000;
    private int defenses;
    private boolean defenceFullLogged;
    private int jumpTimer;
    private long bedAlertCooldown;
    /** Team whose bed the bot is going for right now (kept for the in-fight bed raid and for shop priorities). */
    private TeamColor raidTarget;
    /** This farmer goes for the emeralds at mid rather than the diamond islands. */
    private boolean emeraldRunner, emeraldPicked;
    private final java.util.Map<Location, Long> emeraldVisit = new java.util.HashMap<Location, Long>();
    private double defendDoneIntegrity = 2;
    private long defendRetryAt;
    private final java.util.Map<Class<?>, Long> quickFailUntil = new java.util.HashMap<>();
    /** How much of the team chat this bot has already read. */
    private long talkVersion;
    private long lastDoomTry = -1000;
    /** Enemy candidates for the next-opponent model, as this bot saw them at the last refresh. */
    private double[][] oppFeats;
    private Player[] oppList;
    private Player predictedOpponent, lastSeenTarget;
    private long oppTick = -100;
    /** The base of the team this bot rushed first (null once that team is out). */
    private TeamColor firstRushTeam;

    public BedwarsBrain(BedwarsView view) {
        super(view);
        this.view = view;
    }

    // ---- accessors for tasks ----
    public BedwarsView view() { return view; }
    public boolean bedAliveNow() { return color != null && view.bedAlive(color); }
    public int roleIndexPublic() { return roleIndex(); }
    public TeamColor color() { return color; }
    public Role role() { return role; }
    /** The task this bot is running (null when idle) - teammates read it for coordination. */
    public BwTask task() { return task; }

    @Override public String taskName() { return task == null ? "none" : task.name(); }
    /** The colour of the team a player is on (null for spectators / unknown). */
    public TeamColor teamColorOf(Player p) {
        net.h2020.minestom.ai.api.game.GameTeam t = game.teamOf(p);
        return t == null ? null : t.color();
    }

    @Override
    public String toString() {
        return "BedwarsBrain[" + role + " " + (task == null ? "-" : task.name()) + (finalLife ? " final" : "") + "]";
    }
    public boolean finalLife() { return finalLife; }
    public boolean teamMode() { return game.type().teamSize() > 1; }
    public int blocks() { return Inv.count(ctx.player, Inv.BLOCK); }

    /**
     * The next player to hunt: somebody on a team whose bed is gone. The last player of a team is worth a lot (it is
     * a final kill and a team out of the game), so it is pulled to the front of the queue.
     */
    public Player nextHuntTarget(Player except) {
        Player best = null;
        double bd = 1e9;
        for (GameTeam t : game.teams()) {
            if (t.color() == color || !t.alive()) continue;
            if (view.bedAlive(t.color())) continue;              // still has a bed: that is a rush, not a hunt
            int alive = 0;
            for (Player p : t.members()) if (!p.isDead()) alive++;
            for (Player p : t.members()) {
                if (p == except || p.isDead() || p.getWorld() != ctx.player.getWorld()) continue;
                double d = ctx.pos().distance(p.getLocation()) - (alive <= 1 ? 40 : 0);
                if (d < bd) { bd = d; best = p; }
            }
        }
        return best;
    }

    /** A player's team base (null if unknown). */
    public Location baseOf(Player p) {
        TeamColor t = teamColorOf(p);
        return t == null ? null : view.teamSpawn(t);
    }

    /** +1 when the finished task achieved its goal, -1 when it failed, 0 when it is neither (guard, share...). */
    private double taskResult(BwTask t) {
        if (t instanceof CollectTask) return ((CollectTask) t).reachedTarget() ? 1 : -1;
        if (t instanceof ShopTask) {
            ShopTask st = (ShopTask) t;
            if (st.bought() > 0) return 1;
            return st.tried() ? -1 : 0;          // nothing worth buying is not a failure of the idea
        }
        if (t instanceof RushTask) return ((RushTask) t).brokeBed() ? 1 : -1;
        if (t instanceof DefendTask) return ((DefendTask) t).placed() > 0 ? 1 : -1;
        if (t instanceof DepositTask || t instanceof WithdrawTask) return 1;   // the trip itself is the point
        // (role model: the first job a role takes on tells whether the role suits this bot)
        return 0;
    }

    private java.util.List<Player> enemyTeamMembers(TeamColor t) {
        java.util.List<Player> out = new java.util.ArrayList<Player>();
        for (GameTeam team : game.teams()) {
            if (team.color() != t) continue;
            for (Player p : team.members()) if (!p.isDead()) out.add(p);
        }
        return out;
    }

    /** Alive teammates, not counting this bot. */
    private int aliveTeammates() {
        int n = 0;
        for (Player p : teammates()) if (!p.isDead()) n++;
        return n;
    }

    /** Role as the macro policy's index: rusher 0, farmer 1, defender 2. */
    private int roleIndex() { return role == Role.RUSHER ? 0 : role == Role.FARMER ? 1 : 2; }

    private double distanceToBed(TeamColor t) {
        Location bed = t == null ? null : view.bedLocation(t);
        return bed == null || bed.getWorld() != ctx.player.getWorld() ? 100 : ctx.pos().distance(bed);
    }
    /** Blocks it takes to get to the bed this bot is after, as far as it has looked; 0 = no plan to go there. */
    public int rushBlocks() {
        if (raidTarget == null || role == Role.DEFENDER && gameSeconds() < 90 || !view.bedAlive(raidTarget)) return 0;
        return blocksTo(raidTarget);
    }

    /** The open void on the straight way to a bed, in blocks of a bridge that turns corners. */
    private int blocksTo(TeamColor t) {
        Location bed = view.bedLocation(t), me = ctx.pos();
        if (bed == null || bed.getWorld() != me.getWorld()) return MOST_BLOCKS;
        if (t == gapTeam && ctx.tick - gapTick < 20 * 10) return gapBlocks;
        net.h2020.minestom.ai.world.WorldView wv = ctx.world();
        int x = me.getBlockX(), z = me.getBlockZ(), dx = bed.getBlockX() - x, dz = bed.getBlockZ() - z;
        int y = Math.max(me.getBlockY(), bed.getBlockY()) + 4, steps = Math.abs(dx) + Math.abs(dz), gap = 0;
        for (int i = 1; i < steps; i++) {
            if (wv.voidBelow(x + Math.round(dx * i / (float) steps), y, z + Math.round(dz * i / (float) steps), 40)) gap++;
        }
        gapTeam = t;
        gapTick = ctx.tick;
        return gapBlocks = Math.max(8, Math.min(MOST_BLOCKS, gap + 6));
    }
    /** More than this nobody carries: the rest of a longer way is somebody else's bridge or an island in between. */
    private static final int MOST_BLOCKS = 64;
    private TeamColor gapTeam;
    private long gapTick;
    private int gapBlocks;

    public int gameSeconds() { return playStart < 0 ? 0 : (int) ((ctx.tick - playStart) / 20); }

    public BedDefense defense() {
        if (defense == null && color != null && view.bedLocation(color) != null) defense = BedDefense.of(view.bedLocation(color));
        return defense;
    }

    @Override
    protected void onGameStart() {
        pregame = new IdleBehavior(ctx, 7, false);
        // tell the pathfinder and the block tactics which blocks of this world are player-placed (the rest is map)
        net.h2020.minestom.ai.api.game.PlacedRegistry.register(game.world(), view);
        registerGenerators();
        travelBlocks = new TravelBlocks(ctx, this);
        GameTeam t = myTeam();
        if (t != null) color = t.color();
        configureCombat();
    }

    private void configureCombat() {
        ctx.combat.allowThrowables = false;
        ctx.combat.allowBow = true;
        ctx.combat.allowGapple = true;
        ctx.combat.allowPearl = ctx.persona.tryhard;
        ctx.combat.allowFireball = ctx.persona.tryhard || gameSeconds() > 240;
        ctx.combat.leash = role == Role.DEFENDER ? 22 : 35;
        // bed gone: clutch. Nothing to defend any more, so trade: longer leash, pearls and fireballs always on, and
        // the shop buys the knockback-stick / pearl / potion kit (ShopPlanner) instead of another wool stack.
        ctx.combat.clutchMode = finalLife;
        if (finalLife) {
            ctx.combat.leash = 45;
            ctx.combat.allowPearl = true;
            ctx.combat.allowFireball = true;
            ctx.combat.allowGapple = true;
        }
        NavOptions chase = NavOptions.bridging(8);
        chase.maxNodes = 3500;
        ctx.combat.chaseOptions = net.h2020.minestom.ai.combat.Combat.chase(chase);
        // (the brain hands the fight layer a live view of the bed it should break when the chance shows up)
        final BedwarsBrain self = this;
        ctx.combat.bedInfo = new net.h2020.minestom.ai.combat.Combat.BedInfo() {
            @Override public Location foot() { return self.bedInFightReach(); }
            @Override public boolean alive() { return self.bedInFightReach() != null; }
        };
    }

    /**
     * The enemy bed a bot may break in the middle of a fight: the rush target while it is still up, otherwise the
     * nearest enemy bed within 14 blocks. Null when there is nothing worth breaking right here.
     */
    public Location bedInFightReach() {
        Location me = ctx.pos();
        if (raidTarget != null && view.bedAlive(raidTarget)) {
            Location b = view.bedLocation(raidTarget);
            if (b != null && b.getWorld() == me.getWorld() && b.distance(me) < 14) return b;
        }
        Location best = null;
        double bd = 14;
        for (GameTeam t : game.teams()) {
            if (t.color() == color || !t.alive() || !view.bedAlive(t.color())) continue;
            Location b = view.bedLocation(t.color());
            if (b == null || b.getWorld() != me.getWorld()) continue;
            double d = b.distance(me);
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    /**
     * The bed we are rushing is behind wool / end stone and we have no tool for that material: the shop trip has to
     * buy shears / a pickaxe before the next luxury (this is how a 2020 player shops before a bed break).
     */
    public boolean needsBedTools() {
        TeamColor t = raidTarget;
        if (t == null) return false;
        Location bed = view.bedLocation(t);
        if (bed == null || !view.bedAlive(t)) return false;
        boolean wool = false, hard = false;
        for (int dx = -1; dx <= 2; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = -1; dz <= 2; dz++) {
            Material m = ctx.world().type(bed.getBlockX() + dx, bed.getBlockY() + dy, bed.getBlockZ() + dz);
            if (m == Material.WOOL) wool = true;
            else if (m == Material.ENDER_STONE || m == Material.STAINED_CLAY || m == Material.HARD_CLAY || m == Material.OBSIDIAN) hard = true;
        }
        if (wool && !Inv.has(ctx.player, Inv.SHEARS)) return true;
        return hard && !Inv.has(ctx.player, Inv.PICKAXE);
    }

    /**
     * What the bed we are going for is actually wrapped in. Scareshow's own post-mortem: he bought a pickaxe against a
     * one-layer wool bed and called it "a waste of 10 iron". The shop uses this to skip the pickaxe when wool is all
     * that is in the way - shears already handle that, and 10 iron saved is a stone sword on the next respawn.
     *
     * @return 0 unknown (no raid target, or nothing scanned), 1 wool only, 2 hard material present
     */
    public int bedShell() {
        TeamColor t = raidTarget;
        if (t == null) return 0;
        Location bed = view.bedLocation(t);
        if (bed == null || !view.bedAlive(t)) return 0;
        boolean wool = false, hard = false;
        for (int dx = -1; dx <= 2; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = -1; dz <= 2; dz++) {
            Material m = ctx.world().type(bed.getBlockX() + dx, bed.getBlockY() + dy, bed.getBlockZ() + dz);
            if (m == Material.WOOL) wool = true;
            else if (m == Material.ENDER_STONE || m == Material.STAINED_CLAY || m == Material.HARD_CLAY
                    || m == Material.OBSIDIAN || m == Material.WOOD) hard = true;
        }
        if (hard) return 2;
        return wool ? 1 : 0;
    }

    @Override
    protected boolean canAct() {
        return super.canAct() && !view.isRespawning(ctx.player);
    }

    @Override
    protected void onInactive() {
        if (task != null) { task.abort(); task = null; }
        if (travelBlocks != null) travelBlocks.cancel();
    }

    @Override
    protected void onActive() {
        if (playStart >= 0) justRespawned = true;
        nextDecision = ctx.tick + AIMath.range(ctx.rng, 4, 16);
    }

    /** Below this there is no fight worth finishing unless it is already won. */
    private static final double RETREAT_HP = 7.0;

    /**
     * Is there a team upgrade the team can afford right now?
     *
     * <p>Distinct from "is there one unbought": the job board re-makes every 1.2 seconds, so a job handed out for an
     * upgrade nobody can pay for is a body doing nothing. The affordability lives here because the board cannot read
     * the wallet cheaply for every bot every remake.
     */
    public boolean needsUpgradeJob() {
        if (!bedAliveNow() || color == null) return false;
        if (!ShopPlanner.wantsUpgrade(this, gameSeconds())) return false;
        int have = ShopPlanner.diamonds(ctx.player) + ShopPlanner.chestDiamonds(this);
        return have >= 2;          // the cheapest tier that matters
    }
    private long denyFinalCooldown;

    /**
     * Run away from an enemy, preferring ground that exists. Called when dying would be elimination, so the point is
     * not raw distance: heading straight back along a bridge with the enemy behind is how a retreat becomes the death
     * it was trying to avoid, so try the two tangents first and only fall back to straight away.
     */
    private void fleeFrom(Player enemy) {
        net.h2020.minestom.ai.compat.Location me = ctx.pos();
        net.h2020.minestom.ai.compat.Location them = enemy.getLocation();
        if (me.getWorld() != them.getWorld()) return;
        double dx = me.getX() - them.getX(), dz = me.getZ() - them.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 0.01) { dx = 1; dz = 0; d = 1; }
        double[][] dirs = {{-dz / d, dx / d}, {dz / d, -dx / d}, {dx / d, dz / d}};
        int fx = me.getBlockX(), fy = me.getBlockY(), fz = me.getBlockZ();
        for (double[] dir : dirs) {
            for (int dist : new int[]{6, 4, 2}) {
                int ax = fx + (int) Math.round(dir[0] * dist), az = fz + (int) Math.round(dir[1] * dist);
                // ground to stand on, and head room to stand in
                if (!net.h2020.minestom.ai.world.Shape.floor(ctx.world().shape(ax, fy - 1, az))) continue;
                if (!ctx.world().passable(ax, fy, az) || !ctx.world().passable(ax, fy + 1, az)) continue;
                ctx.nav.goTo(new net.h2020.minestom.ai.compat.Location(me.getWorld(), ax + 0.5, fy, az + 0.5), 1.5);
                CombatStats.inc("retreat.flee.path");
                return;
            }
        }
        ctx.nav.goTo(me.clone().add(dx / d * 3, 0, dz / d * 3), 1.5);
        CombatStats.inc("retreat.flee.blind");
    }

    protected void think() {
        if (aware == null) aware = new net.h2020.minestom.ai.perception.Awareness(ctx);
        aware.tick();
        pollState();
        if (color == null) { GameTeam t = myTeam(); if (t != null) color = t.color(); }
        GameState gs = game.state();
        if (gs == GameState.WAITING || gs == GameState.STARTING) {
            if (pregame != null) pregame.tick();
            return;
        }
        if (gs == GameState.ENDING) {
            if (task != null) { task.abort(); task = null; }
            ctx.nav.stop();
            if (won() && --jumpTimer <= 0) { ctx.motor.jump(true); jumpTimer = AIMath.range(ctx.rng, 2, 25); }
            return;
        }
        if (playStart < 0) {
            playStart = ctx.tick;
            assignRole();
            nextDecision = ctx.tick + AIMath.range(ctx.rng, 2, 12);
        }
        if (ctx.tick - lastRoleCheck > 600) assignRole();
        if (ctx.tick % 20 == 0) checkBed();
        if (ctx.tick % 20 == 0) scout();
        if (ctx.tick % 20 == 0) scoutOpponents();
        if (ctx.tick % 40 == 0) registerGenerators();
        // asking happens in ServerQuestions (its timer), not here: the bots' own question lines were retired

        // the fight is lost and it knows it: get the valuables out before the hit lands
        boolean locked = task != null && !task.interruptible();
        if (!locked && doomedItems()) return;
        // Dying is an elimination when the bed is gone, and an elimination is worth denying: a player who is about to
        // be finished walks into the void and takes the kill with them. It was never a behaviour here - a bot with no
        // bed and no health stood still and handed over the final. The test is deliberately narrow, because this is
        // only right when all three hold: no bed, about to die, and an enemy who will land the hit.
        if (!locked && !bedAliveNow() && ctx.health() <= 4.0 && ctx.combat.engaged()
                && ctx.combat.winProbability() < 0.12 && ctx.tick > denyFinalCooldown + 100) {
            denyFinalCooldown = ctx.tick;
            CombatStats.inc("gamesense.denyfinal.try");
            ctx.combat.disengage();
            switchTo(new VoidTask(this));
            return;
        }
        // point-blank: a player standing on top of you is not a perception question. The sighting meter can lag when
        // his body is behind your aim (you were looking at the bed), and bots used to stand at 1.4 blocks doing nothing
        // while a player broke our bed. Being touched is information in itself.
        Player touching = nearestEnemyPlayer(4.2);
        // (not through a wall: a fight that is dropped on the same tick it starts leaves no tick to do anything else)
        if (!locked && touching != null && ctx.combat.target() != touching && !ctx.combat.pointless(touching)) ctx.combat.engage(touching);
        // pick the fight, do not wait to be hit: a player with better gear and health walks at you, and a player who
        // is behind on both keeps farming. This is the difference between aggro and feeding.
        if (!locked && ctx.combat.target() == null && !ctx.nav.bridging() && ctx.health() >= 16
                && !(task instanceof RushTask)) {
            Player seen = nearestEnemyPlayer(engageRange());
            if (seen != null && gearEdge(seen) >= 0 && !ctx.combat.pointless(seen)) {
                ctx.combat.engage(seen);
                net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.engage.advantage");
            }
        }

        // fights. A rusher with the bed in front of it walks past players that are not stopping it - that is what a
        // rush is. It turns around only when it is being hit or when somebody is right on top of it.
        boolean rushing = task instanceof RushTask && ((RushTask) task).committed();
        boolean mustFight = (!rushing || ctx.combat.recentlyHurt(50) || threatWithin(3.2)) && !declineEngagement();
        // blocks going down beside our own bed and nobody in sight: that is a raid in progress, not a coincidence
        if (!locked && aware.bedNoise() && !ctx.combat.engaged() && !(task instanceof GuardTask)
                && bedAliveNow() && ctx.tick > bedAlertCooldown + 100) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("aware.bednoise.defend");
            switchTo(new GuardTask(this, 20 * 20));
            bedAlertCooldown = ctx.tick;
            return;
        }
        // Retreating from a lost fight is the single decision that separates a player who is good from one who feeds.
        // The brain had no retreat at all: it engaged on a gear edge and then fought to the death whatever happened.
        // Two separate situations, because they cost different things:
        //
        //   - bed alive: dying is a respawn, so a low-health fight is worth leaving but not worth dying to leave.
        //   - bed gone:   dying is elimination. At that point any fight this bot is losing is worth breaking off
        //                 even if the disengage costs health getting out.
        if (!locked && !ctx.combat.noRetreat() && ctx.combat.engaged() && ctx.health() <= RETREAT_HP) {
            boolean bedGone = !bedAliveNow();
            // bed gone and health already low enough that the next hit is the last one: leave regardless of gear
            Player foe = ctx.combat.target();
            boolean losing = foe != null && (ctx.player.getHealth() < foe.getHealth() - 2 || gearEdge(foe) < 0);
            boolean shouldLeave = bedGone ? losing : (losing && ctx.health() <= RETREAT_HP / 2);
            if (shouldLeave) {
                net.h2020.minestom.ai.api.stats.CombatStats.inc(bedGone ? "retreat.final" : "retreat.respawn");
                ctx.combat.disengage();
                mustFight = false;
                // run to the safest thing nearby: own base if close, otherwise away from the enemy
                if (bedGone && foe != null) fleeFrom(foe);
                else if (color != null && view.bedLocation(color) != null) ctx.nav.goTo(view.bedLocation(color), 2.0);
                ctx.chat.callout("backing off", 0.2);
            }
        }
        // a third party inside eight blocks turns a duel into a trap: break it off while there is still room
        if (mustFight && aware.thirdParty() && ctx.combat.target() != null && ctx.health() < 16) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("aware.thirdparty");
            ctx.combat.disengage();
            mustFight = false;
        }
        if (planner == null) planner = new net.h2020.minestom.ai.combat.PlacementPlanner(this);
        // The placer claims the aim (P_TASK, and an equal priority cannot take it back) but not the body: a player
        // keeps walking, sprinting and jumping while they scaffold, and a bot that freezes for every block reads as
        // a statue and loses the race to place it.
        boolean placing = false;
        if (!locked && !ctx.combat.engaged() && !ctx.nav.doingAction()) placing = planner.tick();
        if (!locked && mustFight && combatPolicy(engageRange())) {
            // two of us on one of them and the fight is already won: the weaker one leaves and takes their bed, the
            // other keeps fighting (TeamPlay claims the hand-off so only one goes)
            Player enemy = ctx.combat.target();
            if (enemy != null && !(task instanceof RushTask)) {
                TeamColor trade = TeamPlay.peelOff(this, enemy, ctx.combat.winProbability(), blocks());
                if (trade != null && view.bedAlive(trade)) {
                    ctx.combat.disengage();
                    switchTo(new RushTask(this, trade));
                    if (teamMode()) ctx.chat.callout(ctx.rng.nextBoolean() ? "ill take bed" : "going bed", 0.4);
                    return;
                }
            }
            if (task != null && !(task instanceof RushTask) && !(task instanceof GuardTask)) {
                // dropping a chore to answer a threat is the right call, and the macro policy should hear that
                net.h2020.minestom.ai.ml.MacroPolicy.abandon(ctx.player);
                task.abort();
                task = null;
            }
            ctx.combat.tick();
            return;
        }
        // Somebody is coming for the bed. Detected at 45 blocks, not at 12, and answered by meeting them: the closest
        // bot intercepts, the next closest converges, everybody else keeps working. Standing near the bed while they
        // walk in is how a real player killed eight bots island to island without a contest.
        if (!locked && color != null && view.bedAlive(color)
                && !(task instanceof net.h2020.minestom.ai.brain.bedwars.InterceptTask)) {
            Player inc = net.h2020.minestom.ai.brain.bedwars.Incursion.threat(this);
            if (inc != null) {
                int rank = net.h2020.minestom.ai.brain.bedwars.Incursion.rank(this, inc);
                boolean lead = rank == 0;
                boolean support = rank == 1
                        && ctx.pos().getWorld() == inc.getWorld()
                        && ctx.pos().distance(inc.getLocation()) <= net.h2020.minestom.ai.brain.bedwars.Incursion.SUPPORT_RANGE;
                if (lead || support) {
                    if (ctx.combat.target() != inc && ctx.pos().distance(inc.getLocation()) <= 4.6) {
                        ctx.combat.engage(inc);
                    }
                    if (task != null && !(task instanceof GuardTask)) task.abort();
                    switchTo(new net.h2020.minestom.ai.brain.bedwars.InterceptTask(this, inc));
                    net.h2020.minestom.ai.api.stats.CombatStats.inc(lead ? "incursion.lead" : "incursion.support");
                    if (teamMode() && lead) ctx.chat.callout(ctx.rng.nextBoolean() ? "inc" : "on them", 0.4);
                    bedAlertCooldown = ctx.tick + 200;
                    return;
                }
                if (lead || support) return;
            }
        }
        // what the team is saying: "inc" pulls us home, "void" gets us out, "drop" hands the valuables over
        if (!locked && handleTeamTalk()) return;
        // blocks while travelling: put a floor block back into a holed bridge, or a head hitter over a contested one
        // A top-up while travelling claims the aim for the tick, not the legs: the bot keeps walking the bridge it is
        // repairing, which is what the player it is copying does.
        if (travelBlocks != null && !placing && !ctx.combat.engaged() && !ctx.c.containerOpen()
                && (task == null || task.interruptible())) travelBlocks.auto();
        idleWatchdog();
        if (!locked && !(task instanceof VoidTask) && !(task instanceof SalvageTask)) {
            int dig = salvage();
            if (!shutIn()) shutInFailures = ctx.nav.failuresTotal;
            if (dig > 0) switchTo(new SalvageTask(this, dig));
            else if (shutIn && ctx.nav.failuresTotal - shutInFailures >= 2 && !(task instanceof StepOutTask) && ctx.tick >= stepOutAt) {
                stepOutAt = ctx.tick + 20 * 10;
                CombatStats.inc("brain.stepout");
                switchTo(new StepOutTask(this));
            }
            else if (marooned()) switchTo(new VoidTask(this));
            else if (task == null && !bedAliveNow() && ctx.nav.failuresTotal != heldFailures && ctx.nav.missingBlocks() > blocks()) {
                heldFailures = ctx.nav.failuresTotal;
                switchTo(new HoldOutTask(this, refusedAt == null ? ctx.pos() : refusedAt));
            }
        }
        if (task != null) {
            boolean running;
            try { running = task.tick(); } catch (RuntimeException ex) { running = false; }
            if (!running) {
                if (task instanceof DefendTask && ((DefendTask) task).placed() > 3) {
                    defenses++;
                    if (teamMode() && defenses == 1) ctx.chat.callout("bed defended", 0.5);
                }
                // the macro policy learns from what the plan actually achieved, not from how long it lasted
                double result = taskResult(task);
                double taskSeconds = (ctx.tick - taskStartTick) / 20.0;
                int ironNow = net.h2020.minestom.ai.inv.Inv.count(ctx.player, net.h2020.minestom.ai.inv.Inv.type(net.h2020.minestom.ai.compat.Material.IRON_INGOT))
                        + net.h2020.minestom.ai.inv.Inv.count(ctx.player, net.h2020.minestom.ai.inv.Inv.type(net.h2020.minestom.ai.compat.Material.GOLD_INGOT));
                net.h2020.minestom.ai.ml.MacroPolicy.reward(ctx.player, result, taskSeconds, Math.max(0, taskStartIron - ironNow));
                if (!roleRewarded && result != 0) { net.h2020.minestom.ai.ml.RoleModel.reward(result > 0); roleRewarded = true; }
                // a trip that gave up straight away (no route yet, nav cooldown): don't pick it again every tick
                if ((task instanceof RushTask || task instanceof CollectTask) && ctx.tick - task.startedTick() < 40) {
                    quickFailUntil.put(task.getClass(), ctx.tick + 20 * 8);
                }
                // waited for the generator and it did not deliver: there are better things to do for a while
                if (task instanceof CollectTask c && c.waitedInVain()) minedOutUntil = ctx.tick + 20 * 60;
                // nothing on sale for what is in the bag: do not turn around at the door and ask again
                if (task instanceof ShopTask shop && shop.bought() == 0 && (shop.tried() || ctx.nav.failed())) {
                    if (shop.name().equals("upgrades")) upgradeRetryAt = ctx.tick + 20 * 30; else shopRetryAt = ctx.tick + 20 * 10;
                }
                if (task instanceof DefendTask) {
                    // whatever is still open could not be placed from anywhere: don't stand there retrying it
                    BedDefense d = defense();
                    double left = d == null ? 1 : d.integrity(ctx.world());
                    defendDoneIntegrity = left;
                    // an unfinished wall is a hole in the base: come straight back to it. Only a wall that is done (or
                    // that has nothing placeable left) earns the long back-off, which is what used to stretch one
                    // defence over minutes.
                    // A defence that leaves the wall exactly as it found it is not going to finish by being retried:
                    // two of those in a row and the bot leaves it alone for 45 s instead of re-deciding every 3 s,
                    // which is what kept the mini89A bots at their beds for minutes.
                    if (left >= defendDoneIntegrity - 0.01) {
                        if (++defendStalls >= 2) {
                            defendStalls = 0;
                            defendRetryAt = ctx.tick + 20 * 45;
                            net.h2020.minestom.ai.api.stats.CombatStats.inc("defend.stalled");
                        } else {
                            defendRetryAt = ctx.tick + 20 * 3;
                        }
                    } else {
                        defendStalls = 0;
                        defendRetryAt = ctx.tick + (left >= 0.99 || Inv.count(ctx.player, Inv.BLOCK) < 4 ? 20 * 30 : 20 * 3);
                    }
                }
                task = null;
                nextDecision = ctx.tick + AIMath.range(ctx.rng, 2, 10);
            }
            return;
        }
        if (ctx.tick < nextDecision) return;
        BwTask next = decide();
        if (next == null) {
            // the macro found nothing it liked: standing still is never the answer. Collecting iron is always useful
            // and always moving, and it puts the bot back in a position to be given a real job a moment later.
            net.h2020.minestom.ai.api.stats.CombatStats.inc("brain.fallback");
            Location fg = color == null ? null : view.teamGenerator(color);
            if (fg == null) return;
            next = new net.h2020.minestom.ai.brain.bedwars.CollectTask(this, fg,
                    net.h2020.minestom.ai.brain.bedwars.CollectTask.Kind.IRON, 16, 20 * 15);
            if (next == null) return;
        }
        switchTo(next);
        nextDecision = ctx.tick + 10;
    }

    /** Hardly a step to walk from here: the bot stands in a hole. */
    public boolean shutIn() {
        if (ctx.tick >= shutInAt) {
            shutInAt = ctx.tick + 20;
            shutIn = ctx.player.isOnGround() && net.h2020.minestom.ai.world.Ground.around(ctx.world(), ctx.pos(), 6).size() < 6;
        }
        return shutIn;
    }
    private long shutInAt;
    private boolean shutIn;
    /** Failed trips when the bot last stood free, and when it may dig itself out next. */
    private int shutInFailures;
    private long stepOutAt;

    /**
     * Cut off without the wool for a way out: the number of blocks to dig up from what is lying around, 0 for none. With
     * the bed alive the void is the shorter way home, unless there is something in the bag that would be lost with it.
     */
    private int salvage() {
        int missing = ctx.nav.missingBlocks(), have = blocks();
        if (missing == 0 || have >= missing || ctx.tick < salvageAt || ctx.combat.engaged()) return 0;
        salvageAt = ctx.tick + 20 * 5;
        if (bedAliveNow() && Inv.count(ctx.player, Inv.type(net.h2020.minestom.ai.compat.Material.EMERALD)) < 1
                && Inv.count(ctx.player, Inv.type(net.h2020.minestom.ai.compat.Material.DIAMOND)) < 2) return 0;
        int there = SalvageTask.around(this);
        if (there < 4) return 0;
        CombatStats.inc("brain.salvage");
        return Math.min(have + there - 1, Math.min(missing, 32));
    }
    private long salvageAt;
    /** Failed trips when the bot last settled for waiting: every wait is followed by another try. */
    private int heldFailures;

    /**
     * Every way off this spot is refused: the bridge is cut and there is not enough wool left to build another. With
     * the bed alive the void is the way back. Without a bed it is the end, so then the bot holds out for a good while
     * first instead of keeping the whole game waiting on a block over the void.
     */
    private boolean marooned() {
        Location me = ctx.pos();
        if (refusedAt != null && (refusedAt.getWorld() != me.getWorld() || refusedAt.distance(me) > 8)) refusedAt = null;
        if (ctx.nav.failuresTotal == navFailures && !gaveUpWaiting) return false;
        navFailures = ctx.nav.failuresTotal;
        gaveUpWaiting = false;
        Location spawn = color == null ? null : view.teamSpawn(color), to = ctx.nav.lastGoal();
        if (spawn == null || to == null || to.distance(me) < 3) return false;
        // at home only a refused way through the own base counts, not one to somewhere else
        if (spawn.distance(me) < 30 && spawn.distance(to) > 20) return false;
        if (refusedAt == null) { refusedAt = me.clone(); refusedSince = ctx.tick; refused = 0; }
        refused++;
        if (refused < 3 || ctx.tick - refusedSince < (bedAliveNow() ? 20 * 5 : 20 * 60)) return false;
        refusedAt = null;
        CombatStats.inc("brain.marooned");
        return true;
    }
    private Location refusedAt;
    /** The idle watchdog ended a task that was still waiting for a route. */
    private boolean gaveUpWaiting;
    private long refusedSince;
    private int navFailures, refused;
    private long shopRetryAt, upgradeRetryAt, minedOutUntil;

    private void switchTo(BwTask t) {
        if (task != null) task.abort();
        taskStartTick = ctx.tick;
        taskStartIron = net.h2020.minestom.ai.inv.Inv.count(ctx.player, net.h2020.minestom.ai.inv.Inv.type(net.h2020.minestom.ai.compat.Material.IRON_INGOT))
                + net.h2020.minestom.ai.inv.Inv.count(ctx.player, net.h2020.minestom.ai.inv.Inv.type(net.h2020.minestom.ai.compat.Material.GOLD_INGOT));
        task = t;
        announce(t);
    }

    /** Tell the team what we are doing - what a teammate would hear, not a status dump. */
    private void announce(BwTask t) {
        if (t == null || !teamMode()) return;
        if (ctx.rng.nextDouble() > 0.2 + 0.5 * ctx.persona.skill.chattiness) return;
        String n = t.name();
        if (n.startsWith("rush-")) {
            ctx.chat.planRush(n.substring(5), 0.85);
        }
        else if (n.equals("collect-emerald")) ctx.chat.callout(ctx.rng.nextBoolean() ? "mid" : "going mid", 0.25);
        else if (n.equals("collect-diamond")) ctx.chat.callout(ctx.rng.nextBoolean() ? "dias" : "diamonds", 0.25);
        else if (n.equals("deposit")) ctx.chat.callout("dropping at base", 0.3);
        else if (n.equals("defend")) ctx.chat.callout("defending", 0.3);
        else if (n.equals("shop")) ctx.chat.callout("shopping", 0.15);
    }

    /** Nearest enemy player within `range` blocks, straight from the world - no sighting required. */
    public Player nearestEnemyPlayer(double range) {
        Player best = null;
        double bd = range;
        for (Player p : ctx.player.getWorld().getPlayers()) {
            if (p == ctx.player || p.isDead() || !p.isOnline()) continue;
            if (teammates().contains(p)) continue;
            GameTeam t = game.teamOf(p);
            if (t == null) continue;                          // spectators
            if (t.color() == color) continue;
            double d = p.getLocation().distance(ctx.player.getLocation());
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    /** Sword + armour tier difference, ours minus theirs. Positive means the trade is ours to take. */
    private int gearEdge(Player other) {
        return (int) Math.round(ctx.combat.gearDiffVs(other));
    }

    private double engageRange() {
        double r;
        switch (role) {
            case RUSHER: r = 12; break;
            case DEFENDER: r = 10; break;
            default: r = 9;
        }
        if (finalLife) r *= 0.75;
        return r;
    }

    // ------------------------------------------------------------------------------------------------ roles

    private void assignRole() {
        lastRoleCheck = ctx.tick;
        double a = ctx.persona.skill.aggression;
        if (!teamMode()) {
            role = a > 0.62 ? Role.RUSHER : (a < 0.3 ? Role.DEFENDER : Role.FARMER);
            if (!emeraldPicked) { emeraldPicked = true; emeraldRunner = ctx.rng.nextDouble() < 0.3; }
            configureCombat();
            return;
        }
        // coordinate with the other bots on the team: most aggressive rushes, least aggressive defends
        List<Player> mates = new ArrayList<>(teammates());
        mates.add(ctx.player);
        List<Player> bots = new ArrayList<>();
        for (Player p : mates) {
            BaseBrain b = BotAI.brainOf(p);
            if (b instanceof BedwarsBrain && b.context() != null) bots.add(p);
        }
        Collections.sort(bots, new Comparator<Player>() {
            public int compare(Player x, Player y) {
                double ax = BotAI.brainOf(x).context().persona.skill.aggression;
                double ay = BotAI.brainOf(y).context().persona.skill.aggression;
                int c = Double.compare(ay, ax);
                return c != 0 ? c : x.getName().compareTo(y.getName());
            }
        });
        int idx = bots.indexOf(ctx.player);
        int n = bots.size();
        boolean humansOnTeam = mates.size() > n;
        // A dedicated defender is a luxury of a big team. On a duo the only body assigned to defence spends most of the
        // game guarding a bed nobody is attacking, while its partner is alone on every rush: measured guard 15.2% of all
        // decisions and iron 32.2%, with rush at 1.9%. Two players cover defence between them - the one who is at base
        // defends, and that is decided by the job board's DEFEND job, which already exists and is re-made every second.
        if (n <= 1) role = humansOnTeam ? (a > 0.5 ? Role.RUSHER : Role.DEFENDER) : (a > 0.62 ? Role.RUSHER : Role.FARMER);
        else if (n == 2) role = idx == 0 ? Role.RUSHER : Role.FARMER;      // no dedicated defender on a duo
        else if (idx == 0) role = Role.RUSHER;
        else if (idx == n - 1) role = Role.DEFENDER;
        else role = Role.FARMER;
        // with two farmers one runs diamonds, the other the emeralds at mid
        emeraldRunner = role == Role.FARMER && n >= 4 && idx == n - 2;
        // the learned correction on top of the personality-based prior
        double[] prior = new double[net.h2020.minestom.ai.ml.RoleModel.ACTIONS];
        prior[net.h2020.minestom.ai.ml.RoleModel.RUSHER] = a * 1.2;
        prior[net.h2020.minestom.ai.ml.RoleModel.FARMER] = 0.55;
        prior[net.h2020.minestom.ai.ml.RoleModel.DEFENDER] = (1.0 - a) * 1.1;
        double[] rx = net.h2020.minestom.ai.ml.RoleModel.features(ctx, game.type().teamSize(),
                teammates().size(), bedAliveNow(), gameSeconds());
        int picked = net.h2020.minestom.ai.ml.RoleModel.choose(ctx, prior, rx);
        role = picked == net.h2020.minestom.ai.ml.RoleModel.RUSHER ? Role.RUSHER
                : picked == net.h2020.minestom.ai.ml.RoleModel.DEFENDER ? Role.DEFENDER : Role.FARMER;
        configureCombat();
    }

    // ------------------------------------------------------------------------------------------------ bed

    /** The generators of this game, for anything that needs to know whether somebody is farming. */
    private void registerGenerators() {
        java.util.List<Location> gens = new java.util.ArrayList<Location>();
        gens.addAll(view.diamondGenerators());
        gens.addAll(view.emeraldGenerators());
        if (color != null && view.teamGenerator(color) != null) gens.add(view.teamGenerator(color));
        net.h2020.minestom.ai.api.game.GeneratorRegistry.set(game.world(), gens);
        java.util.List<Location> forges = new java.util.ArrayList<Location>();
        for (GameTeam t : game.teams()) {
            Location f = view.teamGenerator(t.color());
            if (f != null) forges.add(f);
        }
        net.h2020.minestom.ai.api.game.GeneratorRegistry.setPoints(game.world(), net.h2020.minestom.ai.api.game.GeneratorRegistry.TEAM_GEN, forges);
        net.h2020.minestom.ai.api.game.GeneratorRegistry.setPoints(game.world(), net.h2020.minestom.ai.api.game.GeneratorRegistry.DIAMOND_GEN, view.diamondGenerators());
        net.h2020.minestom.ai.api.game.GeneratorRegistry.setPoints(game.world(), net.h2020.minestom.ai.api.game.GeneratorRegistry.EMERALD_GEN, view.emeraldGenerators());
        java.util.List<Location> shops = new java.util.ArrayList<Location>();
        for (GameTeam t : game.teams()) {
            if (view.shopNpc(t.color()) != null) shops.add(view.shopNpc(t.color()));
            if (view.upgradesNpc(t.color()) != null) shops.add(view.upgradesNpc(t.color()));
        }
        net.h2020.minestom.ai.api.game.GeneratorRegistry.setPoints(game.world(), net.h2020.minestom.ai.api.game.GeneratorRegistry.SHOP, shops);
        java.util.List<Location> beds = new java.util.ArrayList<Location>();
        for (GameTeam t : game.teams()) {
            if (!view.bedAlive(t.color())) continue;
            Location b = view.bedLocation(t.color());
            if (b != null) beds.add(b);
        }
        net.h2020.minestom.ai.api.game.GeneratorRegistry.setPoints(game.world(), net.h2020.minestom.ai.api.game.GeneratorRegistry.BED, beds);
        java.util.List<Location> islands = new java.util.ArrayList<Location>();
        java.util.List<String> islandNames = new java.util.ArrayList<String>();
        for (GameTeam t : game.teams()) {
            Location sp = view.teamSpawn(t.color());
            if (sp != null) { islands.add(sp); islandNames.add(t.color().name()); }
        }
        net.h2020.minestom.ai.api.game.GeneratorRegistry.setIslands(game.world(), islands, islandNames);
    }

    /** Fold what we can see of the other teams into the scout model (skill, gear, resources in hand). */
    private void scout() {
        if (color == null) return;
        for (Sighting s : ctx.perception.all()) {
            if (!s.known || s.ally || s.player == null || s.player.isDead()) continue;
            if (!s.visible) continue;
            TeamColor tc = teamColorOf(s.player);
            if (tc == null || tc == color) continue;
            ScoutModel.observe(game.world(), tc, s.player, s, ctx.tick);
            net.h2020.minestom.ai.compat.inventory.ItemStack hand = s.player.getItemInHand();
            if (hand != null) {
                if (hand.getType() == Material.EMERALD || hand.getType() == Material.DIAMOND) {
                    ScoutModel.sawResource(game.world(), tc, hand.getType());
                } else if (hand.getType() == Material.DIAMOND_SWORD || hand.getType().name().startsWith("DIAMOND_")) {
                    ScoutModel.sawResource(game.world(), tc, hand.getType());
                }
            }
        }
    }

    /**
     * Who is this bot likely to run into next? The candidate enemies are everybody still in the game on another team
     * (the tab list is public); where they are is our memory of them, or their base if we have never seen them. The
     * scout weights learn from every engagement who actually showed up.
     */
    private void scoutOpponents() {
        if (color == null) return;
        java.util.List<Player> cands = new java.util.ArrayList<Player>();
        java.util.List<double[]> feats = new java.util.ArrayList<double[]>();
        Location myBed = view.bedLocation(color);
        Location firstBase = firstRushTeam == null ? null : view.bedLocation(firstRushTeam);
        for (GameTeam t : game.teams()) {
            if (t.color() == color || !t.alive()) continue;
            int alive = 0;
            for (Player p : t.members()) if (!p.isDead()) alive++;
            for (Player p : t.members()) {
                if (p.isDead() || p.getWorld() != ctx.player.getWorld()) continue;
                Sighting s = ctx.perception.get(p);
                Location pos = s != null && s.lastPos != null ? s.estimate(ctx.tick) : view.teamSpawn(t.color());
                if (pos == null) continue;
                cands.add(p);
                feats.add(net.h2020.minestom.ai.ml.NextOpponent.features(ctx, p, pos, myBed, alive <= 1,
                        view.bedAlive(t.color()), firstBase));
            }
        }
        oppList = cands.toArray(new Player[0]);
        oppFeats = feats.toArray(new double[0][]);
        int best = net.h2020.minestom.ai.ml.NextOpponent.best(oppFeats);
        predictedOpponent = best >= 0 && best < oppList.length ? oppList[best] : null;
        oppTick = ctx.tick;
        // "inc": the bot we expect to meet next is closing on our bed
        if (predictedOpponent != null && teamMode() && bedWasAlive && ctx.tick > bedAlertCooldown) {
            Location bed = color == null ? null : view.bedLocation(color);
            if (bed != null) {
                Sighting ps = ctx.perception.get(predictedOpponent);
                Location at = ps != null && ps.lastPos != null ? ps.estimate(ctx.tick) : null;
                if (at != null && at.getWorld() == bed.getWorld() && at.distance(bed) < 40) {
                    TeamColor tc = teamColorOf(predictedOpponent);
                    ctx.chat.callout("inc " + (tc == null ? "" : tc.name().toLowerCase()), 0.35);
                    bedAlertCooldown = ctx.tick + 400;
                }
            }
        }
    }

    /** An enemy showed up: teach the next-opponent model. */
    private void opponentArrived(Player enemy) {
        if (enemy == null || oppFeats == null || oppList == null) return;
        for (int i = 0; i < oppList.length; i++) {
            if (oppList[i] == enemy) { net.h2020.minestom.ai.ml.NextOpponent.observe(oppFeats, i); return; }
        }
    }

    @Override
    public void onHurt(Player attacker, double damage) {
        opponentArrived(attacker);
        super.onHurt(attacker, damage);
    }

    /** The predicted next opponent (may be null). */
    public Player predictedOpponent() { return predictedOpponent; }

    /** One of our bots saw an enemy pick something up (called by the AI listener for nearby bots). */
    public void sawPickup(Player p, Material m) {
        if (color == null || p == null || p.getWorld() != ctx.player.getWorld()) return;
        TeamColor tc = teamColorOf(p);
        if (tc == null || tc == color) return;
        double d = ctx.pos().distance(p.getLocation());
        if (d > 24) return;
        Sighting s = ctx.perception.get(p);
        if (d > 8 && (s == null || !s.visible)) return;    // far away and not in sight: we cannot know
        ScoutModel.sawResource(game.world(), tc, m);
    }

    private void checkBed() {
        if (color == null) return;
        boolean alive = view.bedAlive(color);
        if (bedWasAlive && !alive) {
            finalLife = true;
            if (task instanceof DefendTask || task instanceof GuardTask) { task.abort(); task = null; }
            if (teamMode()) ctx.chat.callout(pick("bed gone", "they broke bed", "bed", "bro our bed"), 0.55);
            else ctx.chat.callout(pick("bruh", "bro", "omg", "really"), 0.3);
            configureCombat();
        }
        bedWasAlive = alive;
    }

    private String pick(String... s) { return s[ctx.rng.nextInt(s.length)]; }

    public boolean enemyNearBed() {
        Location bed = view.bedLocation(color);
        if (bed == null) return false;
        // whoever is physically within 12 of the bed, whether or not the sighting meter has caught up
        for (Player p : bed.getWorld().getPlayers()) {
            if (p == ctx.player || p.isDead() || teammates().contains(p)) continue;
            GameTeam t = game.teamOf(p);
            if (t == null || t.color() == color) continue;
            if (p.getLocation().distance(bed) < 12) return true;
        }
        for (Sighting s : ctx.perception.all()) {
            if (!s.known || s.ally || s.lastPos == null) continue;
            if (s.confidence(ctx.tick) < 0.3) continue;
            if (s.estimate(ctx.tick).distance(bed) < 9) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------ utility

    private BwTask decide() {
        if (color == null) return null;
        // A team without a bed is a final kill waiting, and finishing them is not a personality trait. A bedless enemy
        // close by, while we are healthy and nobody is on our bed, is taken now: the dice stay for the distant ones,
        // which is where a farmer is right to keep farming.
        if (!(task instanceof HuntTask) && ctx.tick - lastHuntTry > 200) {
            Player hunt = nextHuntTarget(null);
            if (hunt != null && hunt.getWorld() == ctx.player.getWorld()) {
                double d = ctx.pos().distance(hunt.getLocation());
                boolean decisive = d < 40 && ctx.health() >= 14 && !enemyNearBed();
                boolean hunting = ctx.rng.nextDouble() < 0.25 + 0.7 * ctx.persona.skill.aggression;
                if (d < 70 && (decisive || hunting)) {
                    lastHuntTry = ctx.tick;
                    net.h2020.minestom.ai.api.stats.CombatStats.inc(decisive ? "hunt.decisive" : "hunt.roll");
                    return new HuntTask(this, hunt);
                }
            }
        }
        // hurt and a teammate is right here: hand the valuables over instead of losing them to the next hit
        if (ctx.health() <= 8 && !(task instanceof GiftTask)) {
            Player mate = nearbyMate(7);
            if (mate != null && GiftTask.carriesValuables(ctx.player)) return new GiftTask(this, mate, false);
        }
        int gsec = gameSeconds();
        int iron = ShopPlanner.iron(ctx.player);
        int dia = ShopPlanner.diamonds(ctx.player);
        int blocks = blocks();
        Location spawn = view.teamSpawn(color);
        Location gen = view.teamGenerator(color);
        double toBase = spawn == null ? 0 : ctx.pos().distance(spawn);
        boolean nearBase = toBase < 30;
        boolean bedAlive = view.bedAlive(color);
        BedDefense def = defense();
        double integrity = def == null ? 1 : def.integrity(ctx.world());
        if (integrity >= 0.99 && !defenceFullLogged) { defenceFullLogged = true; net.h2020.minestom.ai.api.stats.CombatStats.inc("defence.full"); net.h2020.minestom.ai.stats.DefenceStats.completed(ctx.tick); }
        boolean canShop = !ShopPlanner.plan(ctx.player, role, ctx.persona.tryhard, gsec, finalLife, needsBedTools(),
                null, true, false, rushBlocks()).isEmpty();

        double sShop = canShop ? (blocks < 16 ? 1.2 : 0.75) * (nearBase ? 1 : 0.35) : 0;
        if (justRespawned && canShop) sShop += 0.7;
        // Team upgrades were scored on diamonds IN THE BAG at a moment the team is near its own base - but diamonds get
        // banked in the team chest, so the bag is usually empty exactly when the bot is at base. Measured: 5 upgrade
        // visits in 844 tasks and zero purchases. What matters is whether there is an upgrade left to buy and whether
        // the diamonds are reachable - in the bag OR in the chest.
        boolean upgradeWanted = ShopPlanner.wantsUpgrade(this, gsec);
        int upgradeDia = dia + (ShopPlanner.chestDiamonds(this));
        // Only worth a trip when the bot could actually complete it: a bot sent to the upgrade NPC holding one diamond
        // walks there, fails, and walks back - 223 of 1043 decisions went to upgrades while diamond runs went to zero,
        // which is the errand eating the errand's own funding.
        double sUpg = 0;
        if (upgradeWanted && upgradeDia >= 2) {
            // in hand or banked at the base we are standing at: either way the purchase completes this trip
            if (dia >= 2) sUpg = 0.9;
            else if (nearBase) sUpg = 0.75;
        }
        double sIron = 0;
        // opening: grab just enough for the first wool (2020 players were at the shop within ~10 s), not a pile
        // (and for the one who attacks, the wool of the whole bridge in one trip: four ingots a stack of 16)
        int openingIron = role == Role.RUSHER ? Math.max(12, Math.min(16, (rushBlocks() + 15) / 16 * 4)) : 8;
        // (already at the counter, three stacks now beat walking back for the fourth)
        Location counter = color == null ? null : view.shopNpc(color);
        if (iron >= 12 && counter != null && counter.getWorld() == ctx.pos().getWorld() && counter.distance(ctx.pos()) < 5) openingIron = 12;
        boolean opening = gsec < 40 && blocks < 16 && iron < openingIron;
        if (opening) sIron = 1.35;
        else if (!canShop && nearBase && (blocks < 16 || role == Role.DEFENDER)) sIron = 0.5;
        // blocks in the bag but nothing the shop will sell us: standing still is the worst of the three options, so go
        // and mine what the next purchase needs (a sword, armour) instead of idling at spawn
        else if (!canShop && iron < 24) sIron = Math.max(sIron, 0.45);
        double sDefend = 0;
        // after a defend pass, only come back for it when the cover got worse (someone broke in) or a while later
        boolean defendWorthIt = integrity < defendDoneIntegrity - 0.01 || ctx.tick >= defendRetryAt;
        // start with enough wool to finish the layer in one pass: starting at 8 blocks meant running out halfway and
        // leaving the bed half covered while the bot walked back for more
        if (bedAlive && blocks >= 20 && integrity < 0.99 && defendWorthIt) {
            if (role == Role.DEFENDER) sDefend = 1.25;
            else if (role == Role.FARMER) sDefend = defenses == 0 && !teamHasDefender() ? 0.95 : 0.3;
            else sDefend = defenses == 0 && !teamMode() && ctx.rng.nextDouble() < 0.3 ? 0.9 : 0.2;
            // no wall at all and blocks in the bag: this is not a role preference, it is the bed being naked
            if (integrity < 0.6) sDefend = Math.max(sDefend, nearBase ? 0.95 : 0.75);
            if (!nearBase) sDefend *= 0.4;
        }
        // predicted intent: an enemy the model reads as "rushing", near our bed, is worth defending against now
        if (bedAlive && view.bedLocation(color) != null) {
            for (Sighting sg : ctx.perception.all()) {
                if (!sg.known || sg.ally || sg.player.isDead()) continue;
                Location est = sg.estimate(ctx.tick);
                if (est == null) continue;
                boolean rushing = net.h2020.minestom.ai.ml.IntentModel.predict(sg.player) == net.h2020.minestom.ai.ml.IntentModel.RUSH;
                // the classical read: looking at our base with wool in the bag, or closing on it
                boolean aimedAtUs = color.name().equals(net.h2020.minestom.ai.ml.IntentModel.observedRush(sg.player));
                if ((rushing || aimedAtUs) && est.distance(view.bedLocation(color)) < 40) {
                    sDefend = Math.max(sDefend, 0.6);
                    break;
                }
            }
        }
        boolean secondLayer = role == Role.DEFENDER && (Inv.has(ctx.player, Inv.type(Material.ENDER_STONE)) || blocks >= 40);
        if (bedAlive && def != null && secondLayer && defendWorthIt && integrity >= 0.99 && !def.open(def.layer2, ctx.world()).isEmpty() && blocks >= 12) sDefend = Math.max(sDefend, 0.9);

        TeamColor target = chooseTarget();
        if (target != null) {
            raidTarget = target;
            if (firstRushTeam == null) firstRushTeam = target;
        }
        if (firstRushTeam != null && !view.bedAlive(firstRushTeam)) firstRushTeam = null;   // that base is done
        // somebody on the team is already digging a bed: that is the bed to be at, no matter what the distances say.
        // The information was being collected and never used.
        if (firstRushTeam == null) {
            for (GameTeam t : game.teams()) {
                if (t.color() == color || !t.alive() || !view.bedAlive(t.color())) continue;
                for (Player m : t.members()) {
                    if (m != null && net.h2020.minestom.ai.ml.QuestionBook.belief(m,
                            net.h2020.minestom.ai.ml.QuestionBook.DIGGING_BED) > 0.7) {
                        firstRushTeam = t.color();
                        net.h2020.minestom.ai.api.stats.CombatStats.inc("rush.followed.dig");
                        break;
                    }
                }
                if (firstRushTeam != null) break;
            }
        }
        // what the team has been told about them: somebody who is low or stuck in a generator is an opportunity
        if (target != null) {
            for (Player e : enemyTeamMembers(target)) {
                if (net.h2020.minestom.ai.ml.QuestionBook.belief(e, net.h2020.minestom.ai.ml.QuestionBook.LOW_HP) > 0.6
                        || net.h2020.minestom.ai.ml.QuestionBook.belief(e, net.h2020.minestom.ai.ml.QuestionBook.IN_GENERATOR) > 0.6) {
                    raidTarget = target;
                    break;
                }
            }
        }
        double sRush = 0;
        // late game / clutch: eight blocks are enough to reach a bed, holding back for a full stack is how a game is
        // lost; a bed that is already half dug out is a bed worth running at right now
        // how many blocks the trip actually needs: bridging the gap to that bed, not a fixed number. Rushing with eight
        // blocks at a base thirty blocks away just leaves the bot stranded on a half bridge in the void.
        int rushBlocks = target == null ? 64 : !view.bedAlive(target) ? 24 : blocksTo(target);
        int staged = Math.min(rushBlocks, 24);          // one stack and a bit is enough to go on from out there
        if (target != null && blocks >= staged) {
            switch (role) {
                case RUSHER: sRush = 1.0 + (ShopPlanner.swordTier(ctx.player) >= 2 ? 0.25 : 0); break;
                case FARMER: sRush = gsec > 150 ? 0.9 : 0.1; break;
                default: sRush = gsec > 300 || !bedAlive ? 0.6 : 0.05;
            }
            if (finalLife) sRush += 0.35;                 // our bed is gone: trading beds is the only way back in
            // farming has paid off or it has not: the longer the game, the more it is about beds
            sRush += AIMath.clamp((gsec - 180) / 600.0, 0, 0.5);
            BedDefense td = defenseOf(target);
            if (td != null && view.bedLocation(target) != null && td.integrity(ctx.world()) < 0.75) sRush += 0.25;
            if (teamIsAway(target)) sRush += 0.15;        // nobody home: free bed
            if (view.emeraldGenerators().size() >= 4 && !teamMode()) sRush += 0.15;   // duel on a solo map: rush is the plan
        }
        double sDia = 0;
        List<Location> dgens = view.diamondGenerators();
        if (!dgens.isEmpty() && blocks >= 12 && dia < 8) {
            // farmers head out as soon as they have blocks (and the bed has its first layer, see sDefend)
            if (role == Role.FARMER && gsec > 15) sDia = 1.15;   // the farmer's job outranks a second rush
            else if (role == Role.DEFENDER && !teamMode() && gsec > 60 && integrity >= 0.99) sDia = 0.6;
            else if (ctx.persona.tryhard && gsec > 90) sDia = 0.5;
            // diamonds are an early objective for everyone, not a farmer speciality: a team upgrade is worth more
            // than the second rush, and on short games the old 400 s gate meant nobody ever went
            else if (gsec > 45 && dia < 4) sDia = 0.4;
            else if (gsec > 400) sDia = 0.3;
            // enough for the next upgrade: carry them home instead of standing there for more
            if (dia >= 4 && upgradeWanted) sDia *= 0.4;
            if (gsec > 300) sDia *= 0.6;
        }
        double sEm = 0;
        if (!view.emeraldGenerators().isEmpty() && blocks >= 16 && ShopPlanner.emeralds(ctx.player) < 8) {
            // emeralds buy the whole mid game (potions, pearls, diamond armour, a bridge egg): a farmer goes as soon as
            // the first layer is up, the others once their diamonds and their bed are done
            if (role == Role.FARMER && gsec > 60) sEm = 0.95;
            // early emeralds are worth more than early diamonds when they buy the obsidian the bed has been missing
            if (role == Role.FARMER && gsec > 25 && gsec < 240 && bedAlive && integrity >= 0.99 && !bedHasObsidian()) {
                sEm = Math.max(sEm, 0.9);
            }
            else if (gsec > 120 && ShopPlanner.emeralds(ctx.player) < 4) sEm = 0.4;
            else if (ctx.persona.tryhard && gsec > 120) sEm = 0.7;
            else if (role == Role.RUSHER && gsec > 240 && integrity >= 0.9) sEm = 0.5;
            else if (gsec > 300) sEm = 0.4;
        }
        // A guard is a body doing nothing. It is the right choice only for a designated defender, and only while the
        // bed is actually at risk or there is nothing better to do: a farmer standing at base is a farmer not farming.
        double sGuard = 0;
        if (bedAlive) {
            if (role == Role.DEFENDER) sGuard = 0.55;
            else if (def != null && integrity < 0.75) sGuard = 0.25;      // hurt bed: worth watching, not idling
            else sGuard = 0.06;
        }
        double sShare = 0;
        Player needy = null;
        if (teamMode() && iron >= 32 && ctx.tick - lastShare > 1200) {
            needy = needyMate();
            if (needy != null) sShare = 0.7;
        }

        // depositing: resources go home while the team can still use them
        boolean solo = !teamMode() || aliveTeammates() <= 0;
        double sDeposit = 0;
        if (DepositTask.worthDepositing(this) && nearBase && ctx.tick - lastDeposit > 600
                && DepositTask.spot(this, solo) != null) {
            sDeposit = solo ? 0.45 : 0.6;
        }
        // the next-opponent model: somebody we expect to meet near our bed keeps us closer to it
        if (predictedOpponent != null && bedAlive) {
            Location bed = view.bedLocation(color);
            Sighting ps = ctx.perception.get(predictedOpponent);
            Location at = ps != null && ps.lastPos != null ? ps.estimate(ctx.tick) : predictedOpponent.getLocation();
            // a bot that just died is already in the lobby while its brain still holds game-world locations: measuring
            // across worlds throws, so compare only when both sides are in the same world
            if (bed != null && at != null && bed.getWorld() == at.getWorld() && at.distance(bed) < 40) sGuard += 0.15;
        }

        // Camping watch. A bot that falls back to GuardTask twice in a row stands at its bed for the rest of the game:
        // the replay of mini89A shows bots 50-90% stationary at their own base while one player walks the whole ring.
        // After 20 s of loitering with nobody within 24 blocks, defending stops scoring and pushing or a diamond run takes
        // over, which is what a real player does with a quiet base.
        boolean atHome = false;
        try {
            net.h2020.minestom.ai.compat.Location bed = color == null ? null : view.bedLocation(color);
            if (bed != null && ctx.player.getWorld() == bed.getWorld())
                atHome = ctx.player.getLocation().distance(bed) < 14;
        } catch (Throwable ignored) { }
        boolean enemyNear = nearestEnemyPlayer(24) != null;
        if (!ctx.perception.visibleEnemies().isEmpty()) lastEnemySeen = ctx.tick;
        boolean stale = lastEnemySeen > 0 && ctx.tick - lastEnemySeen > 20 * 30;
        if (atHome && !enemyNear) {
            if (campSince < 0) campSince = ctx.tick;
        } else campSince = -1;
        boolean camping = campSince > 0 && ctx.tick - campSince > 20 * 20;

        // hurt with somebody hunting: standing still in a corner is how bots die. Shop/heal or move, don't guard.
        boolean hurtAndHunted = ctx.health() <= 12 && nearestEnemyPlayer(25) != null && !finalLife;
        if (hurtAndHunted) {
            sGuard = 0;
            sDefend *= 0.5;
            if (canShop) sShop = Math.max(sShop, 1.0);
            if (sRush > 0) sRush *= 0.6;                       // do not start a push at 12 hp
            net.h2020.minestom.ai.api.stats.CombatStats.inc("state.hurt_hunted");
        }
        if (stale && gsec > 25 && bedAliveNow()) {
            sRush = Math.max(sRush, 0.9);
            sDia = Math.max(sDia, 0.75);
            sDefend *= 0.15;
            sGuard = 0;
            if (++campReports % 60 == 1) net.h2020.minestom.ai.api.stats.CombatStats.inc("state.rotate");
        }
        if (camping) {
            sGuard = 0;
            if (bedAliveNow()) sDefend *= 0.25;                // keep a token defence score only while the bed stands
            sRush = Math.max(sRush, 0.85);
            sDia = Math.max(sDia, 0.7);
            if (++campReports % 100 == 1) net.h2020.minestom.ai.api.stats.CombatStats.inc("state.anticamp");
        }
        if (role == Role.FARMER && gsec > 30 && gsec < 180) sRush *= 0.55;   // a farmer that rushes is a farmer not farming
        double[] sc = {sShop, sUpg, sIron, sDefend, sRush, sDia, sEm, sGuard, sShare, sDeposit};
        String[] taskNames = {"shop", "upgrades", "iron", "defend", "rush", "diamond", "emerald", "guard", "share", "deposit"};
        // the team's board first: the job this bot was given gets a real bonus, so four bots do not all pick the same
        // one, and nobody is left without a job
        int teamJob = TeamJobs.jobOf(this);
        int jobIdx = TeamJobs.scoreIndex(teamJob);
        // The team's job ENSTABLISHES a score, it does not merely reinforce one. Requiring sc[jobIdx] > 0.02 first meant a
        // job whose own score happened to be zero got no boost at all, and the bot ignored the job it had been given -
        // measured jobs.upgrade 8 with brain.task.upgrades 0. A body assigned to a job is the team saying "this needs
        // doing", which is exactly the case where the individual score has not noticed.
        if (jobIdx >= 0) sc[jobIdx] = Math.max(sc[jobIdx], 0.2) + 0.55;
        // a trip that was refused a moment ago is refused again, whoever asks for it
        if (cooling(RushTask.class)) sc[4] = 0;
        if (cooling(CollectTask.class)) { sc[5] = sc[6] = 0; if (!opening) sc[2] = 0; }
        if (ctx.tick < minedOutUntil) sc[5] = sc[6] = 0;
        // Whatever raised them, trips off the island start with the blocks for them: at home an empty bag means a walk
        // to the edge and back.
        if (ctx.tick < shopRetryAt) { sc[0] = 0; canShop = false; }
        if (ctx.tick < upgradeRetryAt) sc[1] = 0;
        if (nearBase && blocks < 12) {
            sc[4] = sc[5] = sc[6] = 0;
            if (!canShop) sc[2] = Math.max(sc[2], 1.0);
        } else if (nearBase && blocks < (gsec < 120 ? Math.min(rushBlocks, 48) : rushBlocks)) {
            // the bridge has to reach the other side: at home the missing wool is a few seconds away
            // (three stacks in the opening: there the islands on the way are still free to land on)
            if (sc[4] > 0 && target != null && !canShop) sc[2] = Math.max(sc[2], sc[4]);
            sc[4] = 0;
        }
        lastJob = TeamJobs.name(teamJob);
        lastScores = sc;
        lastCanShop = canShop;
        lastTarget = target;
        lastBlocks = blocks;
        lastGsec = gsec;
        for (int i = 0; i < sc.length; i++) if (sc[i] > 0) sc[i] += ctx.rng.nextGaussian() * 0.08;
        // the learned macro policy picks among them, with the hand-written scores as its prior
        double[] macroX = net.h2020.minestom.ai.ml.MacroPolicy.features(ctx, gsec, blocks, iron, dia,
                ShopPlanner.emeralds(ctx.player), bedAlive, roleIndex(), teammates().size(),
                target == null ? 100 : distanceToBed(target));
        int best = net.h2020.minestom.ai.ml.MacroPolicy.choose(ctx, sc, macroX);
        if (sc[best] <= 0.02) {
            net.h2020.minestom.ai.ml.MacroPolicy.reward(ctx.player, 0);   // nothing was even possible: no lesson
            return new GuardTask(this, 20 * 10);
        }
        justRespawned = false;
        net.h2020.minestom.ai.api.stats.CombatStats.inc("brain.task." + taskNames[best]);
        switch (best) {
            case 0: return new ShopTask(this, false);
            case 1: {
                // Team upgrades are paid from the bag, and diamonds get banked in the team chest - so the errand is
                // usually fetch-then-buy. Measured before this: shop.nothing 136, shop.upgrade 0, withdraw 0 - the bot
                // walked to the upgrades NPC, could not afford anything, and closed the window. It now fetches first,
                // and if the chest is empty it goes and mines instead of standing at a shop it cannot use.
                if (ShopPlanner.diamonds(ctx.player) < 2) {
                    if (WithdrawTask.chestWithDiamonds(this) != null) return new WithdrawTask(this);
                    // no diamonds banked either: the honest job is to go get some, not to re-visit the NPC
                    net.h2020.minestom.ai.compat.Location dgen = diamondOnOurSide(view.diamondGenerators());
                    if (dgen != null) return new CollectTask(this, dgen, CollectTask.Kind.DIAMOND,
                            ShopPlanner.diamonds(ctx.player) + 2, 20 * 40);
                }
                return new ShopTask(this, true);
            }
            case 2:
                if (teamMode() && blocks < 16) ctx.chat.callout("need iron", 0.06);
                return new CollectTask(this, gen, CollectTask.Kind.IRON, opening ? openingIron : Math.max(iron + 8, 24), 20 * 25);
            case 3: return new DefendTask(this, secondLayer);
            case 4: {
                if (view.bedAlive(target)) return new RushTask(this, target);
                // no bed left to break there: the players are the target
                Player left = nextHuntTarget(null);
                return left == null ? null : new HuntTask(this, left);
            }
            case 5: return new CollectTask(this, diamondOnOurSide(dgens), CollectTask.Kind.DIAMOND, dia + AIMath.range(ctx.rng, 2, 4), 20 * 45);
            case 6: return new CollectTask(this, bestEmerald(), CollectTask.Kind.EMERALD,
                    ShopPlanner.emeralds(ctx.player) + 2, 20 * 50);
            case 7: return new GuardTask(this, 20 * AIMath.range(ctx.rng, 8, 25));
            case 8: lastShare = ctx.tick; ctx.chat.callout("here", 0.2); return new ShareTask(this, needy, Material.IRON_INGOT, AIMath.range(ctx.rng, 4, 10));
            case 9: {
                lastDeposit = ctx.tick;
                net.h2020.minestom.ai.compat.block.Block chest = DepositTask.spot(this, solo);
                if (chest == null) return null;
                return new DepositTask(this, chest);
            }
            default: return null;
        }
    }

    /**
     * A human never stands still for long - the replay of a real player had a longest idle of six seconds. A bot with
     * a task that has stopped moving for two seconds is either waiting on something that will not come or is stuck,
     * and either way the next decision is better than the wait.
     */
    private void idleWatchdog() {
        double x = ctx.pos().getX(), z = ctx.pos().getZ();
        if (Double.isNaN(lastX)) { lastX = x; lastZ = z; lastMovedTick = ctx.tick; return; }
        if (Math.hypot(x - lastX, z - lastZ) > 0.12) {
            lastX = x; lastZ = z; lastMovedTick = ctx.tick;
            return;
        }
        if (ctx.tick - lastMovedTick < 45) return;          // two and a bit seconds
        if (task == null) return;
        boolean atCounter = task instanceof ShopTask && !task.interruptible();      // it has its own time limits
        if (ctx.combat.engaged() || ctx.nav.bridging() || ctx.c.containerOpen() || ctx.player.isSneaking() || atCounter) {
            lastMovedTick = ctx.tick;                        // standing is the job right now
            return;
        }
        String name = task.name();
        if (name.startsWith("rush") || name.startsWith("bed") || name.startsWith("break")) {
            // breaking a bed or a wall is stationary on purpose
            if (ctx.tick - lastMovedTick < 100) return;
        }
        net.h2020.minestom.ai.api.stats.CombatStats.inc("idle.break." + name);
        net.h2020.minestom.ai.api.stats.CombatStats.inc("idle.break");
        if (teamMode()) ctx.chat.callout("moving", 0.02);
        gaveUpWaiting = ctx.nav.active() && ctx.nav.path() == null;
        task.abort();
        task = null;
        nextDecision = ctx.tick;                             // decide again now
        lastMovedTick = ctx.tick;
    }

    /** Does our own bed already have obsidian on it? */
    private boolean bedHasObsidian() {
        if (color == null) return true;
        Location bed = view.bedLocation(color);
        if (bed == null) return true;
        BedDefense d = BedDefense.of(bed);
        for (int[] c : d.layer1) if (ctx.world().type(c[0], c[1], c[2]) == Material.OBSIDIAN) return true;
        for (int[] c : d.layer2) if (ctx.world().type(c[0], c[1], c[2]) == Material.OBSIDIAN) return true;
        return false;
    }

    private BedDefense defenseOf(TeamColor t) {
        if (t == null) return null;
        Location bed = view.bedLocation(t);
        return bed == null ? null : BedDefense.of(bed);
    }

    /**
     * Nobody we know of is within 10 blocks of that bed (free bed / they are all out rushing). Only what we have
     * actually seen counts - an unspotted defender at home does not exist as far as this decision goes.
     */
    private boolean teamIsAway(TeamColor t) {
        Location bed = view.bedLocation(t);
        if (bed == null) return false;
        for (Sighting s : ctx.perception.all()) {
            if (!s.known || s.ally) continue;
            Location e = s.estimate(ctx.tick);
            if (e != null && e.getWorld() == bed.getWorld() && e.distance(bed) < 10) return false;
        }
        return true;
    }

    /**
     * Not every fight should be started: somebody above us inside jump-fall-hit range, or a fight offered from a
     * one-wide line with the void behind, is a fight to walk away from - unless he is already hitting us.
     */
    private boolean declineEngagement() {
        Sighting best = ctx.perception.bestThreat();
        if (best == null) return false;
        // Two fights are never declined, whatever the gear says.
        //
        // The first is the one at our own bed: declining is only free when you have ground to give, and on your own
        // island you do not - a bot that walks away from an intruder is a bot whose bed is dug out behind it.
        //
        // The second is the one we are already winning: once the target is under eight health, leaving is how a
        // 20-health player survives a 2-health fight. Measured against a real player: bots got him to 2 hp and he
        // killed twenty-five of them anyway.
        if (color != null && view.bedAlive(color) && threatNearBed(best.player)) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.commit.bed");
            return false;
        }
        Player engaged = ctx.combat.target();
        if (engaged != null && !engaged.isDead() && engaged.getHealth() <= 8
                && engaged.getWorld() == ctx.player.getWorld()) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.commit.low");
            return false;
        }
        if (ctx.tick - best.lastHurtMeTick < 60) return false;
        Location e = best.estimate(ctx.tick);
        if (e == null) return false;
        Location me = ctx.pos();
        Player threat = best.player;
        // in the same hole, or right in front of the one this bot came for: there is no better place to wait for
        if (e.getWorld() == me.getWorld() && e.distance(me) < 3 && (task instanceof HuntTask || shutIn())) return false;
        // Scareshow #18 / #31 and his own play-by-play ("I don't have time pressure but blue does"): do not attack a
        // team that is more stacked than you when there is nothing to gain. Getting stacked is worth more than a
        // fight you are likely to lose, and a bot that trades at a gear deficit is how a team feeds a diamond sword.
        // Full health used to be enough to walk into that; it is not.
        if (threat != null && ctx.health() >= 14) {
            int ge = gearEdge(threat);
            // histogram the gap so the threshold is chosen from data, not guessed
            if (ge <= -2) net.h2020.minestom.ai.api.stats.CombatStats.inc("gear.gap.m2");
            if (ge <= -4) net.h2020.minestom.ai.api.stats.CombatStats.inc("gear.gap.m4");
            if (ge <= -6) net.h2020.minestom.ai.api.stats.CombatStats.inc("gear.gap.m6");
            boolean outStacked = ge <= -4;
            boolean noObjective = task == null || !(task instanceof RushTask)
                    || !((RushTask) task).committed();
            // "There is something better to do" means a diamond generator this bot can actually reach and farm, not
            // merely that diamonds exist. Requiring fewer than eight held made this true for the whole game and turned
            // the decline into a truce: 10323 refusals against 5 committed fights in one game.
            boolean canFarm = !outStacked ? false : view.diamondGenerators().stream()
                    .anyMatch(g -> g.getWorld() == ctx.player.getWorld()
                            && g.distance(ctx.player.getLocation()) < 24 && ShopPlanner.diamonds(ctx.player) < 8);
            if (outStacked && noObjective && canFarm && !threatNearBed(threat)) {
                net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.declined.stacked");
                return true;
            }
            // fall through: a full-health bot that is not out-stacked still gets the position check below, which it
            // never reached before
        }
        // out-geared and hurt: trading here is how a bot feeds a diamond sword
        if (threat != null && gearEdge(threat) <= -5 && ctx.health() < 12) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.declined.gear");
            return true;
        }
        // a pearl is a fight that is not a fight: he closes or leaves at will, so an even trade is not even. The gear
        // comparison cannot see it, and neither can health.
        if (threat != null && net.h2020.minestom.ai.ml.QuestionBook.belief(threat,
                net.h2020.minestom.ai.ml.QuestionBook.HAS_PEARL) > 0.6 && ctx.health() < 16) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.declined.pearl");
            return true;
        }
        // invisible: you cannot see him coming and he sees you. Do not start that fight on his terms.
        if (threat != null && net.h2020.minestom.ai.ml.QuestionBook.belief(threat,
                net.h2020.minestom.ai.ml.QuestionBook.INVISIBLE) > 0.6) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.declined.invis");
            return true;
        }
        // a tool in his hand means he is digging, not trading. That is the best moment to take the fight, so a
        // marginal decline flips to a commit rather than the other way round.
        if (threat != null && net.h2020.minestom.ai.ml.QuestionBook.belief(threat,
                net.h2020.minestom.ai.ml.QuestionBook.TOOL_IN_HAND) > 0.6) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.accepted.digging");
            return false;
        }
        boolean bad = net.h2020.minestom.ai.combat.PositionSense.badPosition(ctx, me, best.player, 0.4);
        if (bad) {
            // a bad stance that can be walked out of is not a reason to refuse the fight: take it and fix the ground
            if (net.h2020.minestom.ai.combat.PositionSense.correctSpot(ctx, me, best.player) != null) {
                net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.declined.avoidable");
                return false;
            }
            net.h2020.minestom.ai.api.stats.CombatStats.inc("fight.declined");
        }
        return bad;
    }

    /**
     * Is this threat close enough to our bed that fighting it is unavoidable? A stacked player standing on our island
     * is not something to decline - that fight is happening whether the model likes it or not.
     */
    private boolean threatNearBed(Player threat) {
        if (threat == null || color == null) return false;
        Location bed = view.bedLocation(color);
        if (bed == null || bed.getWorld() != threat.getWorld()) return false;
        return threat.getLocation().distanceSquared(bed) < 14.0 * 14.0;
    }

    /** Is a known enemy standing within `r` blocks of us (as far as our client can tell)? */
    private boolean threatWithin(double r) {
        Location me = ctx.pos();
        for (Sighting s : ctx.perception.visibleEnemies()) {
            Location e = s.estimate(ctx.tick);
            if (e != null && e.getWorld() == me.getWorld() && e.distance(me) < r) return true;
        }
        return false;
    }

    private boolean cooling(Class<?> c) {
        Long until = quickFailUntil.get(c);
        return until != null && ctx.tick < until;
    }

    private boolean teamHasDefender() {
        for (Player p : teammates()) {
            BaseBrain b = BotAI.brainOf(p);
            if (b instanceof BedwarsBrain && ((BedwarsBrain) b).role == Role.DEFENDER) return true;
        }
        return false;
    }

    private Player needyMate() {
        for (Player p : teammates()) {
            if (p.isDead() || view.isRespawning(p) || p.getLocation().distance(ctx.pos()) > 15) continue;
            if (Inv.count(p, Material.IRON_INGOT) < 8) return p;
        }
        return null;
    }

    /**
     * Which emerald island to run to. The nearest one is the instinct, but on maps like Airshow there are four of them
     * round the middle: the nearest is often the one the enemy team is sitting on, the one a teammate already stripped,
     * or the one we just left. Score by distance, danger, recency and crowding instead of distance alone.
     */
    private Location bestEmerald() {
        List<Location> islands = view.emeraldGenerators();
        if (islands == null || islands.isEmpty()) return null;
        Location me = ctx.pos();
        Location best = null;
        double bestScore = Double.MAX_VALUE;
        Location nearestIsland = nearest(islands);
        for (Location l : islands) {
            if (l.getWorld() != me.getWorld()) continue;
            double d = me.distance(l);
            double score = d * 0.02;
            // danger: an enemy standing on or near it
            for (Player e : me.getWorld().getPlayers()) {
                if (e == ctx.player || e.isDead() || sameTeam(e)) continue;
                if (e.getLocation().distance(l) < 9) { score += 8; break; }
            }
            // recency: we were just there and took what we came for
            Long last = emeraldVisit.get(l);
            if (last != null && ctx.tick - last < 20 * 90) score += 5;
            // crowding: a teammate is already working it
            for (Player mate : teammates()) {
                if (mate == ctx.player || mate.isDead() || mate.getWorld() != l.getWorld()) continue;
                if (mate.getLocation().distance(l) < 6) { score += 4; break; }
            }
            if (score < bestScore) { bestScore = score; best = l; }
        }
        if (best == null) return nearestIsland;
        if (nearestIsland != null && !best.equals(nearestIsland)) net.h2020.minestom.ai.api.stats.CombatStats.inc("emerald.far");
        emeraldVisit.put(best, ctx.tick);
        return best;
    }

    private boolean sameTeam(Player other) {
        net.h2020.minestom.ai.api.game.GameTeam a = game.teamOf(ctx.player), b = game.teamOf(other);
        return a != null && a == b;
    }

    private Location nearest(List<Location> ls) {
        Location me = ctx.pos();
        Location best = null;
        double bd = Double.MAX_VALUE;
        for (Location l : ls) {
            if (l.getWorld() != me.getWorld()) continue;
            double d = l.distanceSquared(me);
            if (d < bd) { bd = d; best = l; }
        }
        return best;
    }

    /**
     * Scareshow ("How I control every Bedwars game"): "only bridge to diamonds from your base - any bridge to your base
     * lets opponents attack or stall you from there". So among the diamond generators, prefer ones on our own side of
     * the map (same half as our spawn relative to mid), because reaching the far one means a second bridge into our
     * base and a side-base stalling route for everyone else.
     */
    private Location diamondOnOurSide(List<Location> dgens) {
        if (dgens == null || dgens.isEmpty()) return null;
        Location me = ctx.pos();
        Location home = color == null ? null : view.bedLocation(color);
        Location mid = view.mid();
        if (home == null || mid == null) return nearest(dgens);
        double hx = home.getX() - mid.getX(), hz = home.getZ() - mid.getZ();
        double hl = Math.sqrt(hx * hx + hz * hz);
        if (hl < 1e-6) return nearest(dgens);
        hx /= hl; hz /= hl;
        Location best = null;
        double bd = Double.MAX_VALUE;
        for (Location l : dgens) {
            if (l.getWorld() != me.getWorld()) continue;
            double dx = l.getX() - mid.getX(), dz = l.getZ() - mid.getZ();
            // our side: the generator is in the same half of the map as our base
            if (dx * hx + dz * hz <= 0) continue;
            double d = l.distanceSquared(me);
            if (d < bd) { bd = d; best = l; }
        }
        // none on our side (small maps / odd geometry): fall back rather than refusing to collect
        return best != null ? best : nearest(dgens);
    }

    /** Nearest enemy team with a bed (or players when all beds are gone). Team bots rush the same target. */
    /**
     * How many of that team the bots have actually seen near their own bed: what a scout can see, not what the server
     * knows. An empty base is the thing to punish, and this is the only honest way a bot can tell.
     */
    private int defendersHome(TeamColor t, Location bed) {
        if (bed == null) return 0;
        int n = 0;
        for (Sighting s : ctx.perception.all()) {
            if (!s.known || s.ally || s.lastPos == null || s.confidence(ctx.tick) < 0.3) continue;
            if (teamColorOf(s.player) != t) continue;
            Location at = s.estimate(ctx.tick);
            if (at != null && at.getWorld() == bed.getWorld() && at.distance(bed) < 16) n++;
        }
        return n;
    }

    /** Members still alive on that team: the tab list is public, so a short team is fair knowledge. */
    private static int aliveCount(GameTeam t) {
        int n = 0;
        for (Player p : t.members()) if (!p.isDead()) n++;
        return n;
    }

    /** A team colour by its chat name, or null. */
    private TeamColor colourFrom(String name) {
        if (name == null) return null;
        for (TeamColor c : TeamColor.values()) if (c.name().equalsIgnoreCase(name)) return c;
        return null;
    }

    private TeamColor chooseTarget() {
        // rush with the team: if a teammate is already on a bed, that is the bed (no split pushes)
        TeamColor together = TeamPlay.rushTargetOfTeam(this);
        if (together != null && view.bedAlive(together)) return together;
        Location from = view.teamSpawn(color);
        if (from == null) from = ctx.pos();
        TeamColor best = null;
        double bd = Double.MAX_VALUE;
        for (GameTeam t : game.teams()) {
            if (t.color() == color || !t.alive()) continue;
            boolean bed = view.bedAlive(t.color());
            Location b = view.bedLocation(t.color());
            if (b == null) continue;
            BedDefense td = bed ? BedDefense.of(b) : null;
            double integrity = td == null ? 1 : td.integrity(ctx.world());
            double d = ScoutModel.targetScore(game.world(), t.color(), b.distance(from), bed,
                    !t.members().isEmpty(), integrity,
                    defendersHome(t.color(), b), aliveCount(t));
            if (d < bd) { bd = d; best = t.color(); }
        }
        return best;
    }

    /**
     * Teammate callouts, understood the way a team understands them. Nobody reacts to everything (awareness decides
     * whether the line was even noticed), never while a bed is being broken, and never anything that would throw the
     * game (voiding with the bed gone).
     * @return true when it decided something for this tick
     */
    private boolean handleTeamTalk() {
        TeamTalk.Line line = TeamTalk.latest(talkVersion, ctx.player);
        if (line == null) return false;
        talkVersion = TeamTalk.version();
        // A plan question gets an answer even though it carries no intent: the team asked what the plan is, and a
        // bot that ignores it is the reason a team of bots never coordinates. Answer with what this bot is doing.
        if (line.main() == TeamTalk.Intent.NONE) {
            String raw = line.raw.toLowerCase(java.util.Locale.ROOT);
            if (raw.contains("rush") || raw.contains("going") || raw.contains("plan") || raw.contains("bed")) {
                if (task instanceof RushTask && ((RushTask) task).target != null
                        && view.bedAlive(((RushTask) task).target)) {
                    ctx.chat.planRush(((RushTask) task).target.name().toLowerCase(java.util.Locale.ROOT), 0.8);
                } else if (color != null && view.bedAlive(color)) {
                    ctx.chat.planDefend(0.25);
                }
            }
            return false;
        }
        Player from = net.h2020.minestom.ai.compat.Bukkit.getPlayerExact(line.sender);
        if (from == null || from.getWorld() != ctx.player.getWorld() || from.isDead()) return false;
        boolean fromMate = false;
        for (Player q : teammates()) if (q.getName().equalsIgnoreCase(line.sender)) { fromMate = true; break; }
        if (TeamTalk.debug()) net.h2020.minestom.ai.compat.Bukkit.getLogger().info("[tt] " + ctx.player.getName()
                + " hear=" + line.sender + " mate=" + fromMate + " intents=" + line.intents + " raw='" + line.raw + "'");
        if (!fromMate) {
            // Not a teammate. In a free-for-all (the arena, a solo queue) there are no teammates at all, and a plan
            // still has to be readable or the whole planning layer is dead outside team modes. Take it, but only when
            // there are genuinely no mates: in a team mode an enemy's "rush gray" is deception, not a plan, and taking
            // it means the whole lobby funnels into whichever colour the loudest bot happens to name.
            boolean hasMates = !teammates().isEmpty();
            boolean plan = !hasMates && (line.has(TeamTalk.Intent.RUSH) || line.has(TeamTalk.Intent.BED));
            if (!plan) {
                if (TeamTalk.debug()) net.h2020.minestom.ai.compat.Bukkit.getLogger().info("[tt] " + ctx.player.getName()
                        + " ignores " + line.sender + " (not a teammate)");
                return false;
            }
            if (TeamTalk.debug()) net.h2020.minestom.ai.compat.Bukkit.getLogger().info("[tt] " + ctx.player.getName()
                    + " hears a plan from " + line.sender + " in a free-for-all: '" + line.raw + "'");
        }
        if (ctx.rng.nextDouble() > 0.35 + 0.6 * ctx.persona.skill.awareness) {
            net.h2020.minestom.ai.compat.Bukkit.getLogger().info("[tt] " + ctx.player.getName() + " did not notice " + line.sender);
            return false;
        }
        switch (TeamTalk.intent(line.raw)) {
            case INC: {
                Location bed = color == null ? null : view.bedLocation(color);
                if (bed == null || !view.bedAlive(color)) return false;
                if (task instanceof GuardTask) return false;
                if (ctx.pos().distance(bed) > 48) return false;
                switchTo(new GuardTask(this, 20 * 20));
                ctx.chat.callout(ctx.rng.nextBoolean() ? "omw" : "im coming", 0.5);
                return true;
            }
            case VOID: {
                if (color == null || !view.bedAlive(color)) return false;   // no bed: that would be the final death
                if (task instanceof VoidTask) return false;
                // hand the valuables to whoever is close first, then void
                Player mate = nearbyMate(6);
                if (mate != null && GiftTask.carriesValuables(ctx.player)) { switchTo(new GiftTask(this, mate, true)); return true; }
                switchTo(new VoidTask(this));
                ctx.chat.callout("ok", 0.4);
                return true;
            }
            case DROP: {
                if (task instanceof GiftTask) return false;
                switchTo(new GiftTask(this, from, true));
                return true;
            }
            case SPLIT: {
                Location gen = color == null ? null : view.teamGenerator(color);
                if (gen == null) return false;
                switchTo(new CollectTask(this, gen, CollectTask.Kind.IRON, ShopPlanner.iron(ctx.player) + 8, 20 * 20));
                return true;
            }
            case RUSH: {
                // A teammate named a bed. Join it: the plan is worth more than whatever chore this bot was doing, and
                // a rush nobody joins is one bot feeding a 1v3. The colour has to still have a bed, or there is
                // nothing to rush.
                TeamColor want = colourFrom(line.colour);
                if (want == null || want == color || !view.bedAlive(want)) return false;
                if (task instanceof RushTask && ((RushTask) task).target == want) return false;
                if (task != null) task.abort();
                switchTo(new RushTask(this, want));
                if (TeamTalk.debug()) net.h2020.minestom.ai.compat.Bukkit.getLogger().info("[teamtalk] " + ctx.player.getName()
                        + " joins rush-" + want.name().toLowerCase(java.util.Locale.ROOT)
                        + " because " + line.sender + " said '" + line.raw + "'");
                ctx.chat.ack(0.5);
                return true;
            }
            case BED: {
                // Somebody claimed the bed. If this bot is already rushing that bed, cover the claimer instead of
                // racing them to the same block: two bodies on one bed is how a push loses its fight.
                if (!(task instanceof RushTask)) return false;
                TeamColor t = ((RushTask) task).target;
                if (t == null || !view.bedAlive(t)) return false;
                Player claimer = from;
                if (claimer == ctx.player) return false;
                if (ctx.combat.target() == null && ctx.pos().distance(claimer.getLocation()) < 14) {
                    ctx.combat.engage(claimer);     // stand with them: the fight is the cover
                    ctx.chat.ack(0.4);
                    return true;
                }
                return false;
            }
            case DEFEND: {
                if (color == null || !view.bedAlive(color)) return false;
                if (task instanceof GuardTask) return false;
                // someone is staying home: whoever is furthest from the bed keeps pushing, the nearest one turns back
                Location bed = view.bedLocation(color);
                if (bed == null) return false;
                if (ctx.pos().distance(bed) < 32) switchTo(new GuardTask(this, 20 * 25));
                else return false;
                ctx.chat.ack(0.45);
                return true;
            }
            case GG:
            case GL:
                ctx.chat.ack(0.35);
                return false;            // social: answered, never worth a task change
            default:
                return false;
        }
    }

    /**
     * "I am going to die here, and I am carrying the team's emeralds." The learned fight model says the fight is lost;
     * the bot first tries to hand the valuables to a teammate, then to chest them in the island's ender chest, and
     * only then throws them into the void so the kill loots nothing.
     */
    private boolean doomedItems() {
        if (ctx.tick - lastDoomTry < 200) return false;
        if (ctx.health() > 8 || !ctx.combat.engaged()) return false;
        if (ctx.combat.winProbability() > 0.22) return false;
        if (!GiftTask.carriesValuables(ctx.player)) return false;
        lastDoomTry = ctx.tick;
        Player mate = nearbyMate(8);
        ctx.combat.disengage();
        if (mate != null) { switchTo(new GiftTask(this, mate, true)); return true; }
        Location chest = EndChestTask.nearest(ctx, 16);
        if (chest != null) { switchTo(new EndChestTask(this, chest)); return true; }
        switchTo(new VoidItemsTask(this));
        return true;
    }

    /** A living teammate within `r` blocks. */
    private Player nearbyMate(double r) {
        Player best = null;
        double bd = r;
        for (Player p : teammates()) {
            if (p == ctx.player || p.isDead() || p.getWorld() != ctx.player.getWorld()) continue;
            double d = ctx.pos().distance(p.getLocation());
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    @Override
    public void onDeath(Player killer, boolean voidDeath) {
        super.onDeath(killer, voidDeath);
        // dying is the most expensive thing that can happen: blame the plan that was running when it did
        net.h2020.minestom.ai.ml.MacroPolicy.penalize(ctx.player, 1.0, voidDeath ? "void" : "death");
        if (task != null) { task.abort(); task = null; }
    }

    @Override
    protected void onStop() {
        if (task != null) task.abort();
        // shared by every bot of this game: only the last one to leave may take them down
        for (Player p : game.world().getPlayers()) {
            BaseBrain other = net.h2020.minestom.ai.BotAI.brainOf(p);
            if (other != this && other instanceof BedwarsBrain) return;
        }
        net.h2020.minestom.ai.api.game.PlacedRegistry.unregister(game.world());
        net.h2020.minestom.ai.api.game.GeneratorRegistry.clear(game.world());
        net.h2020.minestom.ai.brain.bedwars.ScoutModel.clear(game.world());
        TeamJobs.clear(game.world());
    }
}
