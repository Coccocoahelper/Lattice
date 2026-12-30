package net.h2020.minestom;

import net.h2020.minestom.ai.BotAI;
import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.brain.BaseBrain;
import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.nav.NavStats;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Plays whole bot-only Bed Wars and SkyWars games headless and measures what the bots did with them.
 *
 * <p>{@code -Dlattice.botgame=bedwars/Lighthouse[,bedwars/Airshow]} with {@code -Dlattice.manualticks=true} steps the
 * real server tick (games, bots, Polyp, scheduler) as fast as it runs, so nothing here is simulated. Options:
 * {@code lattice.botgame.mode} (a mode id), {@code .games} per map, {@code .minutes} of game time at most,
 * {@code .trace} a CSV file with one line per bot and second, {@code .falls=true} one line per fall into the void.
 */
public final class BotGameTrace {

    /** Blocks from the own spawn that count as having left the island. */
    private static final double AWAY = 30;

    private static final class Row {
        String name, team;
        int leftAt = -1, enemyBaseAt = -1;
        int seconds, atForge, still, away, frozen;
        double farthest;
        Pos last;
        Pos before;
        int hanging, hung, jumps, turns, ticks;
        final Map<String, Integer> tasks = new TreeMap<String, Integer>();
    }

    private static final class Summary {
        String map;
        int length, beds, kills, finals, deaths, bots, left, reached, placed;
        double firstLeave, medianLeave;
        double forgeShare, stillShare, awayShare;
        double tickMs;
        String ended;
    }

    private BotGameTrace() { }

    /** Runs when {@code lattice.botgame} is set; returns true when it did. */
    public static boolean run(MapCatalog catalog) {
        String maps = System.getProperty("lattice.botgame");
        if (maps == null || maps.isBlank()) return false;
        int games = Integer.getInteger("lattice.botgame.games", 1);
        int minutes = Integer.getInteger("lattice.botgame.minutes", 15);
        GameModes.Mode mode = GameModes.byId(System.getProperty("lattice.botgame.mode", "bedwars_eight_one"));
        List<Summary> all = new ArrayList<Summary>();
        PrintWriter csv = null;
        String trace = System.getProperty("lattice.botgame.trace");
        try {
            if (trace != null) {
                csv = new PrintWriter(Files.newBufferedWriter(Path.of(trace)));
                csv.println("game,second,bot,team,x,y,z,task,nav,iron,gold,blocks,hp,state");
            }
            for (String name : maps.split(",")) {
                MapInfo map = catalog.resolve(name.trim());
                if (map == null) { System.out.println("[botgame] no map " + name); continue; }
                if (mode.family().equals("DUELS")) {
                    for (int i = 0; i < games; i++) duel(map, mode, minutes, i);
                    continue;
                }
                for (int i = 0; i < games; i++) all.add(mode.family().equals("SKYWARS") ? skywars(map, mode, minutes, csv, all.size())
                        : play(map, mode, minutes, csv, all.size()));
            }
        } catch (IOException e) {
            System.out.println("[botgame] trace file: " + e);
        } finally {
            if (csv != null) csv.close();
        }
        System.out.println("[botgame] map | length s | end | bots | left island | first / median leave s | reached enemy base"
                + " | beds | kills (final) | deaths | blocks placed | at forge | standing still | away | ms/tick");
        for (Summary s : all)
            System.out.println(String.format(Locale.ROOT,
                    "[botgame] %s | %d | %s | %d | %d | %.0f / %.0f | %d | %d | %d (%d) | %d | %d | %.0f%% | %.0f%% | %.0f%% | %.2f",
                    s.map, s.length, s.ended, s.bots, s.left, s.firstLeave, s.medianLeave, s.reached, s.beds, s.kills,
                    s.finals, s.deaths, s.placed, 100 * s.forgeShare, 100 * s.stillShare, 100 * s.awayShare, s.tickMs));
        for (String line : NavStats.report()) System.out.println("[botgame] nav " + line);
        StringBuilder counters = new StringBuilder();
        for (String line : CombatStats.dump()) counters.append(line.replaceAll("\u00a7.", "")).append(' ');
        System.out.println("[botgame] counters " + counters);
        return true;
    }

    /** One real server tick. */
    static void step() { MinecraftServer.process().ticker().tick(System.nanoTime()); }

    /** A tick in which the paths are found as well: they are searched on another thread, which gets the 50 ms it has in a real tick. */
    private static void stepWithPaths() {
        step();
        long until = System.nanoTime() + 50_000_000L;
        while (System.nanoTime() < until && planning()) java.util.concurrent.locks.LockSupport.parkNanos(200_000L);
    }

    private static boolean planning() {
        for (Bot b : BotRegistry.all())
            if (b.brain() instanceof net.h2020.minestom.ai.brain.BaseBrain brain && brain.context() != null
                    && brain.context().nav.planning()) return true;
        return false;
    }

    private static Summary play(MapInfo map, GameModes.Mode mode, int minutes, PrintWriter csv, int index) {
        Summary s = new Summary();
        s.map = map.name();
        BedwarsGame game = (BedwarsGame) GameStart.create(Games.current(), map, mode);
        System.out.println("[botgame] " + map.name() + ": " + game.arena().loadReport());
        if (!game.arena().realWorld()) s.map += " (NO WORLD, platforms only)";
        final int[] beds = {0}, kills = {0}, finals = {0}, placed = {0};
        boolean[] live = {true};
        net.h2020.api.game.events.GameEvents.register(net.h2020.api.game.events.GameBedBreakEvent.class, e -> {
            if (!live[0]) return;
            beds[0]++;
            System.out.println("[botgame] " + game.elapsedSeconds() + "s bed broken: " + e.owner() + " by "
                    + (e.breaker() == null ? "-" : e.breaker().getUsername()));
        });
        net.h2020.api.game.events.GameEvents.register(net.h2020.api.game.events.GameKillEvent.class, e -> {
            if (!live[0]) return;
            if (e.killer() != null) kills[0]++;
            if (e.finalKill()) finals[0]++;
        });
        List<Bot> bots = BotQueueFiller.fillNow(game, game.maxPlayers());
        for (int i = 0; i < 40; i++) step();
        // pickup delays run on the wall clock, which these ticks outrun many times over
        game.arena().instance().eventNode().addListener(net.minestom.server.event.instance.AddEntityToInstanceEvent.class, e -> {
            if (e.getEntity() instanceof net.minestom.server.entity.ItemEntity item) {
                item.scheduler().scheduleNextTick(() -> item.setPickupDelay(java.time.Duration.ZERO));
            }
        });
        game.forceStart();
        Map<UUID, Row> rows = new LinkedHashMap<UUID, Row>();
        for (Bot b : bots) {
            Row r = new Row();
            r.name = b.name(); r.team = game.teamOf(b.uuid());
            rows.put(b.uuid(), r);
        }
        long started = System.nanoTime();
        FallTrace falls = new FallTrace(game);
        FightTrace fights = new FightTrace(index);
        int limit = minutes * 60 * 20, t = 0;
        for (; t < limit && game.state() == BedwarsGame.State.PLAYING; t++) {
            step();
            falls.tick(bots, t);
            fights.tick(bots, t, b -> game.teamOf(b.uuid()), b -> !game.isOut(b.uuid()) && !game.respawning(b.uuid()));
            for (Bot b : bots) body(b, rows.get(b.uuid()), t / 20, !game.isOut(b.uuid()) && !game.respawning(b.uuid())
                    && b.entity().getInstance() == game.arena().instance());
            if (t % 20 != 19) continue;
            int second = (t + 1) / 20;
            for (Bot b : bots) sample(game, b, rows.get(b.uuid()), second, csv, index);
        }
        bodies(rows);
        s.tickMs = (System.nanoTime() - started) / 1e6 / Math.max(1, t);
        s.length = t / 20;
        s.ended = game.state() == BedwarsGame.State.PLAYING ? "time limit" : "winner " + game.winner();
        falls.report();
        fights.close();
        placed[0] = game.placedBlockCount();
        List<Integer> leaves = new ArrayList<Integer>();
        double forge = 0, still = 0, away = 0, seconds = 0;
        for (Bot b : bots) {
            Row r = rows.get(b.uuid());
            s.deaths += game.stats(b.uuid())[BedwarsGame.DEATHS];
            if (r.leftAt >= 0) leaves.add(r.leftAt);
            if (r.enemyBaseAt >= 0) s.reached++;
            forge += r.atForge; still += r.still; away += r.away; seconds += r.seconds;
            System.out.println("[botgame] " + r.name + " (" + r.team + ") left=" + r.leftAt + "s enemyBase="
                    + r.enemyBaseAt + "s farthest=" + Math.round(r.farthest) + " forge=" + r.atForge + "s still="
                    + r.still + "s of " + r.seconds + "s tasks=" + r.tasks);
        }
        java.util.Collections.sort(leaves);
        s.bots = bots.size(); s.left = leaves.size();
        s.firstLeave = leaves.isEmpty() ? -1 : leaves.get(0);
        // bots that never left count as leaving at the end, so staying home cannot improve the median
        while (leaves.size() < bots.size()) leaves.add(s.length);
        s.medianLeave = leaves.isEmpty() ? -1 : leaves.get(leaves.size() / 2);
        s.beds = beds[0]; s.kills = kills[0]; s.finals = finals[0]; s.placed = placed[0];
        s.forgeShare = forge / Math.max(1, seconds);
        s.stillShare = still / Math.max(1, seconds);
        s.awayShare = away / Math.max(1, seconds);
        live[0] = false;
        for (Bot b : bots) BotRegistry.remove(b);
        game.stop();
        for (int i = 0; i < 5; i++) step();
        return s;
    }

    /** Two bots in a duel, with one line about how it went. */
    private static void duel(MapInfo map, GameModes.Mode mode, int minutes, int index) {
        DuelsGame game = (DuelsGame) GameStart.create(Games.current(), map, mode);
        List<Bot> bots = BotQueueFiller.fillNow(game, game.maxPlayers());
        for (int i = 0; i < 40; i++) step();
        if (game.state() != DuelsGame.State.PLAYING) game.forceStart();
        Map<UUID, Row> rows = new LinkedHashMap<UUID, Row>();
        for (Bot b : bots) { rows.put(b.uuid(), new Row()); rows.get(b.uuid()).name = b.name(); }
        FightTrace fights = new FightTrace(index);
        double apart = 0, health = 0, lowest = 999;
        int limit = minutes * 60 * 20, t = 0, first = -1;
        for (; t < limit && game.state() == DuelsGame.State.PLAYING; t++) {
            stepWithPaths();
            fights.tick(bots, t, Bot::name, b -> true);
            for (Bot b : bots) { body(b, rows.get(b.uuid()), t / 20, true); lowest = Math.min(lowest, b.entity().getPosition().y()); }
            double d = bots.get(0).entity().getPosition().distance(bots.get(1).entity().getPosition());
            apart += d;
            if (first < 0 && d < 4) first = t;
        }
        fights.close();
        for (Bot b : bots) health = Math.max(health, b.entity().getHealth());
        System.out.println(String.format(Locale.ROOT, "[botgame] %s %s | %.0f s | %s | first within 4 blocks at %.1f s | %.1f blocks apart on"
                + " average | lowest y %.1f, start %.1f | hits %d and %d | the winner has %.1f health", mode.id(), map.name(), t / 20.0,
                game.winner() == null ? game.state() == DuelsGame.State.PLAYING ? "time limit" : "draw" : "won", first / 20.0, apart / Math.max(1, t), lowest, game.spawnA().y(),
                game.hits(bots.get(0).uuid()), game.hits(bots.get(1).uuid()), health));
        bodies(rows);
        for (Bot b : bots) BotRegistry.remove(b);
        game.stop();
        for (int i = 0; i < 5; i++) step();
    }

    private static void bodies(Map<UUID, Row> rows) {
        int ticks = 0, hung = 0, jumps = 0, turns = 0;
        for (Row r : rows.values()) { ticks += r.ticks; hung += r.hung; jumps += r.jumps; turns += r.turns; }
        System.out.println("[botgame] bodies: " + ticks + " bot ticks | hanging in the air " + hung + " | faster than a sprint jump "
                + jumps + " | turned over 90 degrees in a tick " + turns);
    }

    /** The same for SkyWars, from the cages to the last one standing. */
    private static Summary skywars(MapInfo map, GameModes.Mode mode, int minutes, PrintWriter csv, int index) {
        Summary s = new Summary();
        s.map = map.name();
        SkywarsGame game = (SkywarsGame) GameStart.create(Games.current(), map, mode);
        List<Bot> bots = BotQueueFiller.fillNow(game, game.maxPlayers());
        for (int i = 0; i < 40; i++) step();
        game.forceStart();
        Map<UUID, Row> rows = new LinkedHashMap<UUID, Row>();
        Map<UUID, Pos> start = new LinkedHashMap<UUID, Pos>();
        for (Bot b : bots) {
            Row r = new Row();
            r.name = b.name(); r.team = String.valueOf(game.teamIndex(b.uuid()));
            rows.put(b.uuid(), r);
            start.put(b.uuid(), b.entity().getPosition());
        }
        long started = System.nanoTime();
        int limit = minutes * 60 * 20, t = 0;
        double still = 0, seconds = 0;
        FightTrace fights = new FightTrace(index);
        for (; t < limit && game.state() != SkywarsGame.State.ENDING; t++) {
            step();
            for (Bot b : bots) body(b, rows.get(b.uuid()), t / 20, game.isAlive(b.uuid()) && game.cagesOpen());
            if (game.cagesOpen()) fights.tick(bots, t, b -> String.valueOf(game.teamIndex(b.uuid())), b -> game.isAlive(b.uuid()));
            if (t % 20 != 19 || !game.cagesOpen()) continue;
            int second = (t + 1) / 20;
            for (Bot b : bots) {
                Row r = rows.get(b.uuid());
                if (b.isRemoved() || !game.isAlive(b.uuid())) { r.last = null; continue; }
                Pos at = b.entity().getPosition();
                BaseBrain brain = BotAI.brainOf(b.player());
                String task = brain == null ? "nobrain" : brain.taskName(), nav = "-", why = "";
                if (brain != null && brain.context() != null) {
                    nav = brain.context().nav.bridging() ? "bridge" : brain.context().nav.active() ? "walk" : "idle";
                    why = brain.context().nav.describe().replace(',', ';');
                    if (brain.context().combat.engaged()) task = task + "+fight";
                }
                r.seconds++;
                r.tasks.merge(task, 1, Integer::sum);
                Pos home = start.get(b.uuid());
                if (Math.hypot(at.x() - home.x(), at.z() - home.z()) > AWAY) { r.away++; if (r.leftAt < 0) r.leftAt = second; }
                if (r.last != null && r.last.distance(at) < 0.5) r.still++;
                r.last = at;
                int blocks = 0;
                for (net.minestom.server.item.ItemStack it : ((Player) b.entity()).getInventory().getItemStacks())
                    if (it.material().block() != null && !it.isAir()) blocks += it.amount();
                if (csv != null) csv.println(index + "," + second + "," + b.name() + "," + r.team + "," + Math.round(at.x() * 10) / 10.0 + ","
                        + Math.round(at.y() * 10) / 10.0 + "," + Math.round(at.z() * 10) / 10.0 + "," + task + "," + nav + ",0,0,"
                        + blocks + "," + Math.round(b.entity().getHealth()) + "," + why);
            }
        }
        s.tickMs = (System.nanoTime() - started) / 1e6 / Math.max(1, t);
        s.length = t / 20;
        s.ended = game.state() == SkywarsGame.State.ENDING ? "over" : "time limit";
        s.bots = bots.size();
        bodies(rows);
        for (Bot b : bots) {
            Row r = rows.get(b.uuid());
            s.kills += game.kills(b.uuid());
            if (r.leftAt >= 0) s.left++;
            if (!game.isAlive(b.uuid())) s.deaths++;
            s.awayShare += r.away; still += r.still; seconds += r.seconds;
            System.out.println("[botgame] " + r.name + " (" + r.team + ") left=" + r.leftAt + "s still=" + r.still + "s of " + r.seconds
                    + "s tasks=" + r.tasks);
        }
        s.stillShare = still / Math.max(1, seconds);
        s.awayShare /= Math.max(1, seconds);
        for (Bot b : bots) BotRegistry.remove(b);
        fights.close();
        game.stop();
        for (int i = 0; i < 5; i++) step();
        return s;
    }

    /** What a body cannot do: stay at one height with nothing under it, or go farther in a tick than legs and knockback carry. */
    private static void body(Bot b, Row r, int second, boolean playing) {
        if (b.isRemoved() || !playing) {
            r.before = null;
            return;
        }
        Pos at = b.entity().getPosition(), was = r.before;
        r.before = at;
        if (was == null) return;
        r.ticks++;
        boolean held = false;
        for (double dx = -0.3; dx <= 0.3; dx += 0.3) for (double dz = -0.3; dz <= 0.3; dz += 0.3) for (double dy = 0; dy <= 0.6; dy += 0.55) {
            net.minestom.server.instance.block.Block in = b.entity().getInstance().getBlock(at.add(dx, -dy, dz));
            if (!in.air()) held = true;
        }
        r.hanging = !held && Math.abs(at.y() - was.y()) < 0.001 ? r.hanging + 1 : 0;
        if (r.hanging >= 4) r.hung++;
        if (r.hanging == 20) System.out.println("[botgame] " + second + "s " + r.name + " hangs in the air at " + at);
        if (Math.hypot(at.x() - was.x(), at.z() - was.z()) > 1.5) {
            r.jumps++;
            System.out.println("[botgame] " + second + "s " + r.name + " went from " + was + " to " + at + " in a tick");
        }
        double turn = Math.abs(at.yaw() - was.yaw()) % 360;
        if (Math.min(turn, 360 - turn) > 90) r.turns++;
    }

    private static void sample(BedwarsGame game, Bot b, Row r, int second, PrintWriter csv, int index) {
        if (b.isRemoved() || game.isOut(b.uuid()) || b.entity().getInstance() != game.arena().instance()) return;
        boolean ghost = game.respawning(b.uuid());
        Pos at = b.entity().getPosition();
        BaseBrain brain = BotAI.brainOf(b.player());
        String task = brain == null ? "nobrain" : brain.taskName();
        String nav = "-";
        if (brain != null && brain.context() != null) {
            nav = brain.context().nav.bridging() ? "bridge" : brain.context().nav.active() ? "walk" : "idle";
            if (brain.context().combat.engaged()) task = task + "+fight";
        }
        if (!ghost) {
            r.seconds++;
            r.tasks.merge(task.startsWith("rush-") ? "rush" : task, 1, Integer::sum);
            Pos home = game.teamSpawn(r.team);
            double d = Math.hypot(at.x() - home.x(), at.z() - home.z());
            r.farthest = Math.max(r.farthest, d);
            if (d > AWAY) { r.away++; if (r.leftAt < 0) r.leftAt = second; }
            double[] f = game.arena().map().point("team." + r.team + ".generator");
            if (f != null && Math.hypot(at.x() - f[0], at.z() - f[2]) < 4) r.atForge++;
            if (r.last != null && r.last.distance(at) < 0.5) r.still++;
            // pinned: the brain wants to go somewhere and the body has not moved for ten seconds
            boolean frozen = r.last != null && r.last.distance(at) < 0.05;
            r.frozen = frozen ? r.frozen + 1 : 0;
            if (r.frozen == 10) {
                Player raw = (Player) b.entity();
                System.out.println("[botgame] " + second + "s " + r.name + " pinned at " + at + " task=" + task + " nav=" + nav
                        + " dead=" + raw.isDead() + " hp=" + raw.getHealth() + " mode=" + raw.getGameMode()
                        + " in=" + raw.getInstance().getBlock(at).key().value()
                        + " on=" + raw.getInstance().getBlock(at.sub(0, 0.6, 0)).key().value()
                        + " ground=" + raw.isOnGround() + " window=" + (raw.getOpenInventory() != null)
                        + (brain == null || brain.context() == null ? "" : " " + brain.context().nav.describe()));
                NavStats.trace = r.name;
            } else if (r.frozen == 13 && r.name.equals(NavStats.trace)) NavStats.trace = null;
            r.last = at;
            for (String team : game.teams().keySet())
                if (r.enemyBaseAt < 0 && !team.equals(r.team) && game.inBase(team, at)) r.enemyBaseAt = second;
        } else r.last = null;
        if (csv == null) return;
        int iron = 0, gold = 0, blocks = 0;
        for (net.minestom.server.item.ItemStack it : ((Player) b.entity()).getInventory().getItemStacks()) {
            if (it.material() == net.minestom.server.item.Material.IRON_INGOT) iron += it.amount();
            else if (it.material() == net.minestom.server.item.Material.GOLD_INGOT) gold += it.amount();
            else if (it.material().block() != null && !it.isAir()) blocks += it.amount();
        }
        String why = brain instanceof BedwarsBrain bw && second % 5 == 0 ? bw.whyString().replace(',', ';') : "";
        csv.println(index + "," + second + "," + b.name() + "," + r.team + "," + Math.round(at.x() * 10) / 10.0 + ","
                + Math.round(at.y() * 10) / 10.0 + "," + Math.round(at.z() * 10) / 10.0 + "," + task + "," + nav + ","
                + iron + "," + gold + "," + blocks + "," + Math.round(b.entity().getHealth()) + ","
                + (ghost ? "dead" : why));
    }
}
