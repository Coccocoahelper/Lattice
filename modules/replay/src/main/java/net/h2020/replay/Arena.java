package net.h2020.replay;

import net.h2020.minestom.BedwarsGame;
import net.h2020.minestom.Bot;
import net.h2020.minestom.BotRegistry;
import net.h2020.minestom.LatticeContext;
import net.h2020.minestom.MapInfo;
import net.h2020.minestom.ai.api.bot.BotSkill;
import net.minestom.server.MinecraftServer;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.item.Material;
import net.minestom.server.timer.TaskSchedule;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * The arena: games played by bots alone, on a loop, so the policies can train themselves without a human in the loop.
 * Training games run with the live policy files, then a snapshot becomes the challenger and evaluation games alternate
 * champion and challenger; the gate compares them on the holdout and keeps the better one.
 *
 * <p>Minestom port: games are created directly through the core Arena/BedwarsGame and bots through {@link BotRegistry};
 * the model-swap file paths are still the league folder (the bot runtime's own model directory is build/bot-ai, see
 * PORTING.md).
 */
public final class Arena {
    public enum Phase { IDLE, TRAIN, EVAL, DONE }

    private static final Logger LOG = Logger.getLogger("Lattice");
    private static final double[] BANDS = {0.32, 0.5, 0.68, 0.45, 0.58};
    private static LatticeContext CTX;
    private static File dataDir;
    private static Phase phase = Phase.IDLE;
    private static boolean alternator;

    private static int trainGames = 6, evalGames = 4, totalGames = 40;
    private static int gamesPlayed, gamesInPhase;
    private static BedwarsGame game;
    private static final List<Bot> gameBots = new ArrayList<Bot>();
    private static String gameSlot = "LIVE";
    private static double gameSkill;
    private static long gameStart;
    private static int kills0, deaths0, beds0, void0;
    private static long replay0;
    private static String lastGate = "-";
    private static int botCount = 15;

    private Arena() {}

    public static void install(LatticeContext ctx) {
        CTX = ctx;
        dataDir = new File(System.getProperty("lattice.replayDir", "run/plugins/lattice-replay"));
        loadState();
        MinecraftServer.getSchedulerManager().buildTask(Arena::tick)
                .delay(TaskSchedule.tick(200))
                .repeat(TaskSchedule.tick(40)).schedule();
    }

    public static boolean running() { return phase == Phase.TRAIN || phase == Phase.EVAL; }
    public static Phase phase() { return phase; }

    public static String start(int total, int train, int eval) {
        if (running()) return "already running (" + phase + ")";
        if (Trainer.active()) return "trainer is running - stop it first";
        totalGames = Math.max(2, total);
        trainGames = Math.max(1, train);
        evalGames = Math.max(2, eval);
        gamesPlayed = 0;
        gamesInPhase = 0;
        alternator = false;
        League.ensureChampion();
        League.snapshot(League.challengerDir());
        phase = Phase.TRAIN;
        saveState();
        return "starting: " + trainGames + " training games, then " + evalGames
                + " evaluation games per generation, " + totalGames + " games in total";
    }

    public static String stop() {
        if (!running()) return "not running";
        phase = Phase.DONE;
        if (game != null) {
            try { game.stop(); } catch (Throwable ignored) { }
            clearBots();
            game = null;
        }
        return "stopped after " + gamesPlayed + " games";
    }

    private static void clearBots() {
        for (Bot b : gameBots) BotRegistry.remove(b);
        gameBots.clear();
    }

    private static void saveState() {
        try {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("phase", phase.name());
            y.put("games", gamesPlayed);
            y.put("phaseGames", gamesInPhase);
            y.put("total", totalGames);
            y.put("train", trainGames);
            y.put("eval", evalGames);
            y.put("alternator", alternator);
            File f = new File(dataDir, "training/arena.yml");
            if (!f.getParentFile().exists()) f.getParentFile().mkdirs();
            Files.write(f.toPath(), new org.yaml.snakeyaml.Yaml().dump(y).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings("unchecked")
    private static void loadState() {
        try {
            File f = new File(dataDir, "training/arena.yml");
            if (!f.isFile()) return;
            Object root = new org.yaml.snakeyaml.Yaml().load(Files.newInputStream(f.toPath()));
            if (!(root instanceof Map)) return;
            Map<String, Object> y = (Map<String, Object>) root;
            gamesPlayed = intOf(y.get("games"), 0);
            gamesInPhase = intOf(y.get("phaseGames"), 0);
            totalGames = intOf(y.get("total"), 40);
            trainGames = intOf(y.get("train"), 6);
            evalGames = intOf(y.get("eval"), 4);
            alternator = Boolean.TRUE.equals(y.get("alternator"));
            String ph = y.get("phase") == null ? "IDLE" : String.valueOf(y.get("phase"));
            phase = "TRAIN".equals(ph) || "EVAL".equals(ph) ? Phase.valueOf(ph) : Phase.IDLE;
            if (running()) LOG.info("[train] resumed " + phase + " at game " + gamesPlayed + "/" + totalGames);
        } catch (Throwable ignored) { }
    }

    private static int intOf(Object o, int def) { return o instanceof Number n ? n.intValue() : def; }

    public static List<String> report() {
        List<String> out = new ArrayList<String>();
        out.add("\u00a76[train] \u00a7ephase \u00a7f" + phase + "\u00a77, games \u00a7f" + gamesPlayed + "/" + totalGames
                + "\u00a77, this phase \u00a7f" + gamesInPhase);
        double[] all = Ledger.totals(null);
        out.add(String.format(Locale.ROOT,
                "\u00a77online: \u00a7f%.0f\u00a77 games, \u00a7f%.0f\u00a77 kills, \u00a7f%.0f\u00a77 deaths (K/D \u00a7f%.2f\u00a77), \u00a7f%.1f\u00a77 beds per game,"
                        + " \u00a7f%.1f\u00a77 void falls per game, launch \u00a7f%.1f\u00a77 ticks",
                all[4], all[0], all[1], all[1] == 0 ? all[0] : all[0] / all[1],
                all[4] == 0 ? 0 : all[2] / all[4], all[4] == 0 ? 0 : all[3] / all[4],
                all[4] == 0 ? 0 : all[5] / all[4]));
        double[] champ = Ledger.totals("CHAMPION"), chal = Ledger.totals("CHALLENGER");
        if (champ[4] > 0 || chal[4] > 0) {
            out.add(String.format(Locale.ROOT,
                    "\u00a77evaluation: champion \u00a7f%.2f\u00a77 K/D over \u00a7f%.0f\u00a77 games, challenger \u00a7f%.2f\u00a77 over \u00a7f%.0f\u00a77",
                    champ[1] == 0 ? 0 : champ[0] / champ[1], champ[4],
                    chal[1] == 0 ? 0 : chal[0] / chal[1], chal[4]));
        }
        out.add("\u00a76[train] \u00a7elast gate: \u00a77" + lastGate);
        out.add(String.format(Locale.ROOT,
                "\u00a77replays: \u00a7f%d\u00a77 rows, holdout \u00a7f%d\u00a77 rows", Replay.rows(), Replay.holdoutRows()));
        out.add(Hindsight.reportLine());
        out.addAll(League.report());
        return out;
    }

    public static void noteKill() { if (running()) kills0++; }
    public static void noteDeath() { if (running()) deaths0++; }

    // ----------------------------------------------------------------------------------------------- scheduler

    private static void tick() {
        if (!running()) return;
        if (game == null) { startGame(); return; }
        if (ReplayGames.isEnding(game)) {
            endGame();
            return;
        }
        if (System.currentTimeMillis() - gameStart > 20L * 60L * 1000L) {
            LOG.warning("[train] game " + ReplayGames.idOf(game, null) + " has run for 20 minutes, stopping the run");
            game.stop();
            clearBots();
            game = null;
            phase = Phase.DONE;
        }
    }

    private static void startGame() {
        if (CTX == null) { phase = Phase.DONE; return; }
        List<MapInfo> templates = new ArrayList<MapInfo>();
        for (MapInfo m : CTX.catalog().arenas("BEDWARS")) if (m.teams().contains(4)) templates.add(m);
        if (templates.isEmpty()) for (MapInfo m : CTX.catalog().arenas("BEDWARS")) templates.add(m);
        if (templates.isEmpty()) { phase = Phase.DONE; return; }

        if (phase == Phase.TRAIN) {
            gameSlot = "LIVE";
        } else {
            gameSlot = alternator ? "CHALLENGER" : "CHAMPION";
            alternator = !alternator;
            if (gameSlot.equals("CHAMPION")) League.restore(League.championDir());
            else League.restore(League.challengerDir());
        }
        gameSkill = BANDS[gamesPlayed % BANDS.length];
        MapInfo map = templates.get(gamesPlayed % templates.size());
        try {
            InstanceContainer inst = MinecraftServer.getInstanceManager().createInstanceContainer();
            BedwarsGame g = new BedwarsGame(new net.h2020.minestom.Arena(map, inst, CTX.slimeRoot()));
            CTX.games().add(inst, g);
            g.start();
            game = g;
            gameStart = System.currentTimeMillis();
            kills0 = 0; deaths0 = 0;
            beds0 = (int) ReplayStats.total("bed.raid.ok");
            void0 = (int) ReplayStats.total("fall.void");
            replay0 = Replay.rows();
            clearBots();
            int want = Math.min(botCount, g.teams().size() * 4);
            BotSkill skill = skillFor(gameSkill);
            for (int i = 0; i < want; i++) {
                Bot b = BotRegistry.spawn(inst, g.arena().defaultSpawn(), skill);
                if (b == null) continue;
                if (g.join(b.entity()) == null) { BotRegistry.remove(b); continue; }
                gameBots.add(b);
            }
            g.forceStart();
            LOG.info("[train] arena game " + ReplayGames.idOf(g, inst) + " (" + map.name() + ") slot=" + gameSlot
                    + " skill=" + String.format(Locale.ROOT, "%.2f", gameSkill));
        } catch (Throwable t) {
            LOG.warning("[train] could not start arena game on " + map.name() + ": " + t);
            phase = Phase.DONE;
        }
    }

    private static BotSkill skillFor(double skill) {
        return new BotSkill(skill, skill, (int) Math.max(120, 300 - 120 * skill), 6.5 + 5 * skill, 0.6f,
                BotSkill.BridgeStyle.SHIFT, skill, 0.6, 0.3);
    }

    private static void endGame() {
        BedwarsGame g = game;
        if (g != null) g.stop();
        clearBots();
        game = null;
        String id = g == null ? "-" : ReplayGames.idOf(g, null);
        int beds = (int) Math.max(0, ReplayStats.total("bed.raid.ok") - beds0);
        int falls = (int) Math.max(0, ReplayStats.total("fall.void") - void0);
        double launch = net.h2020.minestom.ai.motor.Bridger.averageLaunchTicks();
        Ledger.row(gameSlot, gameSkill, id, kills0, deaths0, beds, falls, launch, phase.name());
        LOG.info("[train] game " + id + " done: " + kills0 + "/" + deaths0 + " K/D, " + beds + " beds, "
                + falls + " void falls, " + (Replay.rows() - replay0) + " replay rows");
        gamesPlayed++;
        gamesInPhase++;

        if (phase == Phase.TRAIN && gamesInPhase >= trainGames) {
            League.snapshot(League.challengerDir());
            phase = Phase.EVAL;
            gamesInPhase = 0;
            alternator = false;
            saveState();
            LOG.info("[train] training phase done, challenger snapshotted, starting evaluation");
            return;
        }
        if (phase == Phase.EVAL && gamesInPhase >= evalGames) {
            Gate.Result r = Gate.evaluate();
            lastGate = r.line().replaceAll("\u00a7.", "");
            phase = Phase.TRAIN;
            gamesInPhase = 0;
            saveState();
            League.snapshot(League.challengerDir());
            if (gamesPlayed >= totalGames) { phase = Phase.DONE; saveState(); LOG.info("[train] run finished"); }
        }
    }
}
