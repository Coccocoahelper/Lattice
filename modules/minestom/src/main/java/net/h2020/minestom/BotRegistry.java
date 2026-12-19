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

    private static final List<Bot> ALL = new ArrayList<Bot>();
    private static final Random RND = new Random();
    private static boolean serviceInstalled;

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
        installService();
        Bot b = Bot.random(RND);
        b.spawn(instance, at);
        b.setBrain(new net.h2020.minestom.ai.brain.LobbyBrain());
        ALL.add(b);
        return b;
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
