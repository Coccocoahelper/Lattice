package net.h2020.api.bot;

import net.minestom.server.instance.Instance;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Lets a module own the brain for its own kind of world. */
public final class BrainSelector {
    public interface Factory {
        BotBrain create(Instance instance);
    }

    private static final List<Factory> FACTORIES = new CopyOnWriteArrayList<>();

    private BrainSelector() {}

    public static void register(Factory f) { if (f != null) FACTORIES.add(f); }

    public static BotBrain select(Instance instance) {
        if (instance == null) return null;
        for (Factory f : FACTORIES) {
            try {
                BotBrain b = f.create(instance);
                if (b != null) return b;
            } catch (Throwable ignored) { }
        }
        return null;
    }
}
