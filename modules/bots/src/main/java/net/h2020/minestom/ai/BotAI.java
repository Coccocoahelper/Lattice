package net.h2020.minestom.ai;

import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.api.H2020;
import net.h2020.minestom.Bot;
import net.h2020.minestom.BotBrain;
import net.h2020.minestom.ai.api.bot.BotService;
import net.h2020.minestom.ai.api.game.BedwarsView;
import net.h2020.minestom.ai.api.game.Game;
import net.h2020.minestom.ai.api.game.GameFamily;
import net.h2020.minestom.ai.api.game.GameManager;
import net.h2020.minestom.ai.api.game.SkywarsView;
import net.h2020.minestom.ai.brain.BaseBrain;
import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.brain.GameBrain;
import net.h2020.minestom.ai.brain.LobbyBrain;
import net.h2020.minestom.ai.brain.SkywarsBrain;
import net.h2020.minestom.ai.nav.PathService;
import net.h2020.minestom.ai.perception.SoundBus;
import net.h2020.minestom.ai.world.Raycast;
import net.h2020.minestom.ai.compat.Bukkit;
import net.h2020.minestom.ai.compat.configuration.ConfigurationSection;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.HandlerList;
import net.h2020.minestom.ai.compat.plugin.java.JavaPlugin;
import net.h2020.minestom.ai.compat.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Entry point of the bot AI (decision layer). Called once by BotsModule.enable() after BotService is registered.
 * Assigns a brain to every bot according to where it is (lobby, Bed Wars game, SkyWars game), runs the global
 * per-tick schedulers (path search budget, raycast budget, sound bus), and dispatches game events to brains.
 */
public final class BotAI {
    private static JavaPlugin plugin;
    private static BukkitTask task;
    private static AIListener listener;
    private static final Map<UUID, Persona> PERSONAS = new ConcurrentHashMap<>();
    private static final Map<UUID, BaseBrain> BRAINS = new ConcurrentHashMap<>();
    private static long ticks;
    /** Milliseconds of server ticks: team decisions keep their pace when the server runs slow or a check runs it fast. */
    public static long gameMillis() { return ticks * 50; }

    private BotAI() {}

    public static void install(JavaPlugin p) {
        plugin = p;
        FightStats.install(p);
        net.h2020.minestom.ai.ml.FightModel.install(p);
        net.h2020.minestom.ai.ml.PlacementPolicy.install(p);
        net.h2020.minestom.ai.ml.AimPolicy.install(p);
        net.h2020.minestom.ai.ml.FightFlow.install(p);
        net.h2020.minestom.ai.ml.DuelPolicy.install(p);
        net.h2020.minestom.ai.ml.NextOpponent.install(p);
        net.h2020.minestom.ai.ml.MacroPolicy.install(p);
        // the bookkeeping every learning model attributes through: whose decision, what it was made on, how it ended
        net.h2020.minestom.ai.ml.Attribution.install(p);
        net.h2020.minestom.ai.ml.BehaviourModel.install(p);
        net.h2020.minestom.ai.ml.QuestionBook.install(p);
        net.h2020.minestom.ai.ml.ServerQuestions.install(p);
        net.h2020.minestom.ai.ml.IntentModel.install(p);
        net.h2020.minestom.ai.ml.ClassicalChecks.install(p);
        net.h2020.minestom.ai.ml.MlSettings.install(p);
        net.h2020.minestom.ai.ml.Checkpoints.install(p.getDataFolder());
        net.h2020.minestom.ai.api.train.Replay.install(p);
        // models keep their own slower timers; this one is the guarantee that a crash costs seconds, not a session
        net.h2020.minestom.ai.ml.HumanPlacements.install(p);
        net.h2020.minestom.ai.ml.CombatArbiter.install(p);
        net.h2020.minestom.ai.ml.BotLabeler.install(p);
        net.h2020.minestom.ai.ml.ShopModel.install(p);
        net.h2020.minestom.ai.ml.RoleModel.install(p);
        net.h2020.minestom.ai.api.stats.CombatStats.install(p);
        applyPluginConfig(p);
        listener = new AIListener();
        Bukkit.getScheduler().runTaskTimer(p, new Runnable() {
            @Override public void run() { net.h2020.minestom.ai.ml.Attribution.sweep(System.currentTimeMillis()); }
        }, 200L, 20L);
        Bukkit.getPluginManager().registerEvents(listener, p);
        task = Bukkit.getScheduler().runTaskTimer(p, new Runnable() {
            @Override public void run() { tickAll(); }
        }, 1L, 1L);
    }

    public static void shutdown() {
        net.h2020.minestom.ai.api.train.Replay.shutdown();
        if (task != null) { task.cancel(); task = null; }
        if (listener != null) { HandlerList.unregisterAll(listener); listener = null; }
        BotService svc = H2020.find(BotService.class);
        if (svc != null) {
            for (Bot b : new ArrayList<>(svc.bots())) {
                try { if (b.brain() instanceof BaseBrain) b.setBrain(null); } catch (Throwable ignored) {}
            }
        }
        PathService.clear();
        SoundBus.clear();
        BRAINS.clear();
    }

    public static Logger log() { return plugin != null ? plugin.getLogger() : Logger.getLogger("H2020"); }

    public static JavaPlugin plugin() { return plugin; }

    /** Apply the bots-ai.* tuning keys from config.yml (also called by the config reload listener). */
    public static void applyPluginConfig(JavaPlugin p) {
        if (p == null) return;
        ConfigurationSection cfg = p.getConfig() == null ? null : p.getConfig().getConfigurationSection("bots-ai");
        if (cfg != null) {
            PathService.setBudgetMicros(cfg.getLong("path-budget-micros", 4000));
            Raycast.setPerTick(cfg.getInt("raycasts-per-tick", 240));
        } else {
            PathService.setBudgetMicros(4000);
            Raycast.setPerTick(240);
        }
    }

    /** Re-read bots-ai.* after /h2020 reload or LatticeConfig.reload. */
    public static void reloadConfig() { applyPluginConfig(plugin); }

    static AIListener listener() { return listener; }

    private static void tickAll() {
        ticks++;
        Raycast.resetBudget();
        SoundBus.tick();
        net.h2020.minestom.ai.perception.ParticleBus.tick();
        net.h2020.minestom.ai.ml.HumanFights.tick();
        if (ticks % 10 == 0) sampleHumans();
        net.h2020.minestom.ai.perception.LagView.tick();
        try { PathService.tick(); } catch (Throwable t) { log().warning("[bots-ai] path service: " + t); }
        if (ticks % 20 == 0) reconcileAll();
        fallDiag();
        idleDiag();
        resistance();
    }

    private static final java.util.Map<java.util.UUID, double[]> IDLE = new java.util.HashMap<java.util.UUID, double[]>();
    private static final java.util.Map<String, Integer> IDLE_COUNT = new java.util.HashMap<String, Integer>();

    /** A bot that has not moved for five seconds is not playing: say what it thinks it is doing. */
    private static void idleDiag() {
        if (ticks % 20 != 0) return;      // one-second samples: this is how a human judges "standing still"
        for (BaseBrain b : BRAINS.values()) {
            net.h2020.minestom.ai.compat.entity.Player p = b.player();
            if (p == null || !p.isOnline()) continue;
            net.h2020.minestom.ai.api.game.GameManager gm = H2020.find(net.h2020.minestom.ai.api.game.GameManager.class);
            net.h2020.minestom.ai.api.game.Game g = gm == null ? null : gm.gameOf(p);
            if (g == null || g.state() != net.h2020.minestom.ai.api.game.GameState.PLAYING) continue;
            double[] prev = IDLE.get(p.getUniqueId());
            net.h2020.minestom.ai.compat.Location now = p.getLocation();
            if (prev == null) { IDLE.put(p.getUniqueId(), new double[]{now.getX(), now.getY(), now.getZ()}); continue; }
            double moved = Math.hypot(now.getX() - prev[0], now.getZ() - prev[2]) + Math.abs(now.getY() - prev[1]);
            String task = b.taskName();
            if (moved < 0.5) {
                String src = b.taskName().startsWith("rush") ? "rush"
                        : b.taskName();
                if (b.context() != null && b.context().combat.engaged()) src = "combat";
                else if (b.context() != null && b.context().nav.bridging()) src = "bridge";
                net.h2020.minestom.ai.api.stats.CombatStats.inc("idle.src." + src);
                String key = p.getName() + "|" + task;
                int count = IDLE_COUNT.containsKey(key) ? IDLE_COUNT.get(key) : 0;
                IDLE_COUNT.put(key, count + 1);
                if (count % 3 == 0) {
                    net.h2020.minestom.ai.api.stats.CombatStats.inc("diag.idle." + task);
                    log().info("[idle] " + p.getName() + " task=" + task + " at " + Math.round(now.getX()) + ","
                            + Math.round(now.getY()) + "," + Math.round(now.getZ()) + " sneak=" + p.isSneaking()
                            + " hand=" + (p.getItemInHand() == null ? "-" : p.getItemInHand().getType()));
                }
            }
            IDLE.put(p.getUniqueId(), new double[]{now.getX(), now.getY(), now.getZ()});
        }
    }

    /** Demo switch: keep every bot under Resistance so combos can be watched instead of ending in three hits. */
    public static boolean resistanceOn() { return net.h2020.minestom.ai.api.core.DemoFlags.resistanceOn; }
    /** Demo: nobody retreats, so a fight runs long enough to show a full combo. */
    public static boolean sparMode() { return net.h2020.minestom.ai.api.core.DemoFlags.sparMode; }
    public static int resistanceAmp() { return net.h2020.minestom.ai.api.core.DemoFlags.resistanceAmp; }

    private static void resistance() {
        if (!resistanceOn()) return;
        for (BaseBrain b : BRAINS.values()) {
            net.h2020.minestom.ai.compat.entity.Player p = b.player();
            if (p == null || !p.isOnline() || p.isDead()) continue;
            if (!p.hasPotionEffect(net.h2020.minestom.ai.compat.potion.PotionEffectType.DAMAGE_RESISTANCE)) {
                p.addPotionEffect(new net.h2020.minestom.ai.compat.potion.PotionEffect(
                        net.h2020.minestom.ai.compat.potion.PotionEffectType.DAMAGE_RESISTANCE, 20 * 600, resistanceAmp(), true), true);
            }
        }
    }

    private static final java.util.Map<java.util.UUID, Double> LAST_Y = new java.util.HashMap<java.util.UUID, Double>();
    private static final java.util.Map<java.util.UUID, Long> FALL_AT = new java.util.HashMap<java.util.UUID, Long>();
    private static final java.util.Map<java.util.UUID, java.util.Deque<String>> HISTORY = new java.util.HashMap<java.util.UUID, java.util.Deque<String>>();

    /** Log what a bot was doing the moment it started falling: the task and the state that let it walk off. */
    private static void fallDiag() {
        for (BaseBrain b : BRAINS.values()) {
            net.h2020.minestom.ai.compat.entity.Player p = b.player();
            if (p == null || !p.isOnline()) continue;
            double y = p.getLocation().getY();
            java.util.Deque<String> buf = HISTORY.computeIfAbsent(p.getUniqueId(), k -> new java.util.ArrayDeque<String>());
            buf.addLast(Math.round(p.getLocation().getY()) + "@" + Math.round(p.getLocation().getX()) + ","
                    + Math.round(p.getLocation().getZ()) + " yaw" + Math.round(p.getLocation().getYaw())
                    + " pit" + Math.round(p.getLocation().getPitch())
                    + (p.isSneaking() ? " snk" : "") + (p.isSprinting() ? " spr" : "")
                    + " " + (p.getItemInHand() == null ? "-" : p.getItemInHand().getType().name()));
            while (buf.size() > 12) buf.removeFirst();
            Double last = LAST_Y.put(p.getUniqueId(), y);
            if (last == null) continue;
            // only a real in-game fall: the pre-game cage sits at y~62 and the lobby at 140, so both sides are bounded
            net.h2020.minestom.ai.api.game.GameManager gm = H2020.find(net.h2020.minestom.ai.api.game.GameManager.class);
            net.h2020.minestom.ai.api.game.Game g = gm == null ? null : gm.gameOf(p);
            if (g == null || g.state() != net.h2020.minestom.ai.api.game.GameState.PLAYING) continue;
            if (last - y < 3.0 || y > 58) continue;
            Long at = FALL_AT.get(p.getUniqueId());
            if (at != null && System.currentTimeMillis() - at < 4000) continue;
            FALL_AT.put(p.getUniqueId(), System.currentTimeMillis());
            String task = "?";
            try { task = b.taskName(); } catch (Throwable ignored) { }
            // the moment before the fall is what explains it: last 12 samples of position, look and inputs
            java.util.Deque<String> hist = HISTORY.get(p.getUniqueId());
            StringBuilder trail = new StringBuilder();
            if (hist != null) for (String h : hist) trail.append(" | ").append(h);
            net.h2020.minestom.ai.compat.inventory.ItemStack hand = p.getItemInHand();
            net.h2020.minestom.ai.api.stats.CombatStats.inc("diag.fall." + task);
            log().info("[fall] " + p.getName() + " task=" + task + " y=" + Math.round(y)
                    + " trail=" + trail
                    + " pitch=" + Math.round(p.getLocation().getPitch())
                    + " sneak=" + p.isSneaking() + " sprint=" + p.isSprinting()
                    + " hand=" + (hand == null ? "none" : hand.getType()) + " hp=" + Math.round(p.getHealth()));
        }
    }

    /** Keep a fresh observable-feature sample of every real player around, for the behaviour model. */
    private static void sampleHumans() {
        for (net.h2020.minestom.ai.compat.entity.Player p : Bukkit.getOnlinePlayers()) {
            if (p == null || !p.isOnline()) continue;
            if (isBotPlayer(p)) continue;
            try { net.h2020.minestom.ai.ml.BehaviourModel.sample(p, ticks); } catch (Throwable ignored) { }
        }
    }

    /** Stable personality for a bot. */
    public static Persona persona(Bot bot) {
        UUID id = bot.profile().uuid;
        Persona p = PERSONAS.get(id);
        if (p == null) { p = new Persona(bot.profile()); PERSONAS.put(id, p); }
        return p;
    }

    /** Bots get a fresh UUID per spawn; drop the persona when the bot leaves so the map does not grow forever. */
    static void forgetPersona(UUID id) { PERSONAS.remove(id); }

    public static void register(Player p, BaseBrain b) { BRAINS.put(p.getUniqueId(), b); }

    public static void unregister(Player p, BaseBrain b) { BRAINS.remove(p.getUniqueId(), b); }

    public static BaseBrain brainOf(Player p) { return p == null ? null : BRAINS.get(p.getUniqueId()); }

    /** Is this player one of our bots (a virtual client rather than a person)? */
    public static boolean isBotPlayer(Player p) {
        if (p == null) return false;
        // CoreUtil falls back to "has no real Netty channel" when the bot service is not reachable, which is what the
        // ML gates need: a bot that slips through here becomes training data for the human models
        return net.h2020.minestom.ai.api.core.Players.isBot(p);
    }

    public static Collection<BaseBrain> brains() { return BRAINS.values(); }

    // ------------------------------------------------------------------------------------------- brain assignment

    static void reconcileAll() {
        BotService svc = H2020.find(BotService.class);
        if (svc == null) return;
        for (Bot b : new ArrayList<>(svc.bots())) {
            try { reconcile(b); } catch (Throwable t) { log().warning("[bots-ai] reconcile " + t); }
        }
    }

    static void reconcile(Player p) {
        BotService svc = H2020.find(BotService.class);
        if (svc == null || p == null) return;
        Bot b = svc.bot(p);
        if (b != null) reconcile(b);
    }

    static void reconcile(Bot b) {
        if (b.isRemoved() || b.player() == null || !b.player().isOnline()) return;
        if (b.entity().getInstance() == null || b.player().getWorld() == null) return;
        BotBrain cur = b.brain();
        if (cur != null && !(cur instanceof BaseBrain)) return; // someone else (e.g. a command) drives this bot

        // A drill assigns its own brain (a bridging run, say) and means it: reconcile must not swap it for a lobby
        // brain a second later, which is exactly what happened the first time this was wired up.
        // A drill's brain is assigned by the practice plugin itself and must never be replaced, whoever
        // assigned it: reconcile's job is to keep idle bots busy, not to overrule a session that is running a test.
        if (cur instanceof net.h2020.minestom.ai.brain.ClutchBrain
                || cur instanceof net.h2020.minestom.ai.brain.DefenceBrain
                || cur instanceof net.h2020.minestom.ai.brain.BlockInBrain
                || cur instanceof net.h2020.minestom.ai.brain.BridgeBrain) return;
        GameManager gm = H2020.find(GameManager.class);
        Game g = gm == null ? null : gm.gameOf(b.player());
        if (g != null && g.type().family() == GameFamily.PRACTICE) return;
        if (g != null) {
            if (cur instanceof GameBrain && ((GameBrain) cur).game() == g) return;
            BotBrain nb = null;
            if (g.type().family() == GameFamily.BEDWARS && g instanceof BedwarsView) nb = new BedwarsBrain((BedwarsView) g);
            else if (g.type().family() == GameFamily.SKYWARS && g instanceof SkywarsView) nb = new SkywarsBrain((SkywarsView) g);
            // a duel is a fight with nothing else in it, which is the arena brain exactly: no bed, no chore, no
            // objective, just the nearest other fighter. Without this branch a duels bot was handed a LobbyBrain and
            // stood at its spawn pad for the whole round.
            // (kept once it has one: a new brain every pass forgets the path and the fight)
            else if (g.type().family() == GameFamily.DUELS) {
                if (cur instanceof net.h2020.minestom.ai.brain.ArenaBrain) return;
                net.h2020.minestom.ai.brain.ArenaBrain arena = new net.h2020.minestom.ai.brain.ArenaBrain();
                nb = "duels_bow".equals(g.type().id()) ? arena.rangedOnly() : arena;
            }
            if (nb != null) { b.setBrain(nb); return; }
            if (cur instanceof LobbyBrain) return;
            b.setBrain(new LobbyBrain());
            return;
        }
        // a plugin-registered brain wins over the built-ins (a practice server, another minigame, an event world)
        net.h2020.minestom.BotBrain custom = net.h2020.minestom.ai.api.bot.BrainSelector.select(b.player().getWorld());
        if (custom != null) {
            if (cur != custom) b.setBrain(custom);
            return;
        }
        if (net.h2020.minestom.ai.api.core.Worlds.isArena(b.player().getWorld())) {
            // A brain the trainer installed explicitly - an adversarial punisher - must survive this. Only fall back to
            // the arena's default when nothing more specific is in place; otherwise this line silently replaced the
            // punisher with a plain ArenaBrain a tick after it was set, and every duel was trainee-vs-trainee.
            if (cur instanceof net.h2020.minestom.ai.brain.AdversarialBrain) return;
            if (!(cur instanceof net.h2020.minestom.ai.brain.ArenaBrain)) b.setBrain(new net.h2020.minestom.ai.brain.ArenaBrain());
            return;
        }
        if (cur instanceof LobbyBrain) return;
        b.setBrain(new LobbyBrain());
    }

    /** Reconcile on the next tick (after the game finished moving the player). */
    static void reconcileSoon(final Player p) {
        if (plugin == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override public void run() { reconcile(p); }
        }, 2L);
    }

    static void reconcileGame(final Game g) {
        if (plugin == null) return;
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override public void run() {
                List<Player> ps = new ArrayList<>(g.players());
                for (Player p : ps) reconcile(p);
            }
        });
    }
}
