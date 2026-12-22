package net.h2020.minestom;

import net.h2020.minestom.ai.api.H2020;
import net.h2020.minestom.ai.api.bot.BotService;
import net.h2020.minestom.ai.compat.entity.Player;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;

/** The bots spawned by command - a roster so they can be counted and cleared. */
public final class BotRegistry {

    private static final List<Bot> ALL = new java.util.concurrent.CopyOnWriteArrayList<Bot>();
    private static final Random RND = new Random();
    private static boolean serviceInstalled;
    /** -1 keeps the 2020 lobby mix; 0..1 centres the skill curve (/lattice bot skill and settings menu). */
    private static volatile double averageSkill = -1;

    public static void setAverageSkill(double v) { averageSkill = v; }
    public static double averageSkill() { return averageSkill; }

    private BotRegistry() { }

    /** Wire the roster into the AI's service locator once. */
    public static synchronized void installService() {
        if (serviceInstalled) return;
        serviceInstalled = true;
        H2020.register(BotService.class, new BotService() {
            @Override public Collection<Bot> bots() { return new ArrayList<>(ALL); }
            @Override public boolean isBot(Player p) { return p != null && p.bot() instanceof Bot; }
            @Override public Bot bot(Player p) { return p != null && p.bot() instanceof Bot ? (Bot) p.bot() : null; }
        });
    }

    /** Spawn a randomly named bot at a position and keep it on the roster. */
    public static Bot spawn(Instance instance, Pos at) {
        return spawn(instance, at, null);
    }

    /** Spawn a bot with a chosen skill personality (training harness skill bands). */
    public static Bot spawn(Instance instance, Pos at, net.h2020.minestom.ai.api.bot.BotSkill skill) {
        installService();
        if (instance == null || at == null) return null;
        net.h2020.minestom.ai.api.bot.BotSkill rolled = skill != null ? skill
                : net.h2020.minestom.ai.api.bot.BotSkill.roll(averageSkill, RND);
        Bot b = Bot.random(RND, rolled);
        b.spawn(instance, at);
        b.setBrain(new net.h2020.minestom.ai.brain.LobbyBrain());
        ALL.add(b);
        return b;
    }

    /** Spawn a bot with an explicit username (3-16 letters/digits/underscore) and optional cheat profile. */
    public static Bot spawnNamed(Instance instance, Pos at, String name, String cheat) {
        installService();
        if (name == null || !name.matches("^[A-Za-z0-9_]{3,16}$")) return null;
        for (Bot b : ALL) if (b.name().equalsIgnoreCase(name)) return null;
        for (net.minestom.server.entity.Player p : net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUsername().equalsIgnoreCase(name)) return null;
        Bot b = new Bot(name, net.h2020.minestom.ai.api.bot.BotSkill.roll(averageSkill, RND));
        b.setCheat(cheat == null ? "NONE" : cheat.toUpperCase(java.util.Locale.ROOT));
        if (instance == null || at == null) return null;
        b.spawn(instance, at);
        b.setBrain(new net.h2020.minestom.ai.brain.LobbyBrain());
        ALL.add(b);
        return b;
    }

    public static Bot byName(String name) {
        if (name == null) return null;
        for (Bot b : ALL) if (b.name().equalsIgnoreCase(name)) return b;
        return null;
    }

    public static List<Bot> all() { return new ArrayList<>(ALL); }

    /** Add a bot built elsewhere to the roster so it is ticked and counted like any other. */
    public static void adopt(Bot b) {
        if (b != null && !ALL.contains(b)) { installService(); ALL.add(b); }
    }

    /** Remove one bot from the entity world and the roster. */
    public static void remove(Bot b) {
        if (b == null) return;
        b.remove();
        ALL.remove(b);
    }

    public static int count() { return ALL.size(); }

    /** One tick of every rosted bot's brain. */
    public static void tickAll() {
        for (Bot b : new ArrayList<Bot>(ALL)) {
            if (b.removed()) { ALL.remove(b); continue; }
            b.tickBrain();
        }
    }

    /** Remove every rosted bot and empty the roster. */
    public static void clear() {
        for (Bot b : ALL) b.remove();
        ALL.clear();
    }
}
