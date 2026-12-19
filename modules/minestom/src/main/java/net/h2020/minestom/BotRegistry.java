package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The bots spawned by command - a roster so they can be counted and cleared. */
public final class BotRegistry {

    private static final List<Bot> ALL = new ArrayList<Bot>();
    private static final Random RND = new Random();

    private BotRegistry() { }

    /** Spawn a randomly named bot at a position and keep it on the roster. */
    public static Bot spawn(Instance instance, Pos at) {
        Bot b = Bot.random(RND);
        b.spawn(instance, at);
        b.setBrain(new WanderBrain(new Random(), 0.25, 20));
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
