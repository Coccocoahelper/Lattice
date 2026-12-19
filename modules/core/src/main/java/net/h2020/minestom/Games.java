package net.h2020.minestom;

import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The games running on this process, keyed by the instance each one owns.
 *
 * <p>The core does not know the concrete game classes; each game module registers its running game against its
 * instance. A caller that only has an {@link Instance} asks {@link #gameAt} and switches on what it gets back.
 */
public final class Games {

    private static final Map<Instance, Object> LIVE = new java.util.WeakHashMap<Instance, Object>();

    /** Bind a running game to its instance, for lookups that only have an Instance (container clicks, menus). */
    public static void register(Instance instance, Object game) {
        if (instance == null || game == null) return;
        synchronized (LIVE) { LIVE.put(instance, game); }
    }

    /** The game running on an instance, whichever family, or null. */
    public static Object gameAtInstance(Instance instance) {
        if (instance == null) return null;
        synchronized (LIVE) { return LIVE.get(instance); }
    }

    private final Map<InstanceContainer, Object> running = new LinkedHashMap<InstanceContainer, Object>();
    private final Path slimeRoot;

    public Games(Path slimeRoot) { this.slimeRoot = slimeRoot; }

    public Path slimeRoot() { return slimeRoot; }

    /** Record a running game on its instance. */
    public void add(InstanceContainer instance, Object game) {
        if (instance == null || game == null) return;
        running.put(instance, game);
        register(instance, game);
    }

    /** Any game running on this instance, whichever family it belongs to. */
    public Object gameAt(Instance instance) {
        if (instance instanceof InstanceContainer c) {
            Object g = running.get(c);
            if (g != null) return g;
        }
        return gameAtInstance(instance);
    }

    public Collection<Object> all() { return new ArrayList<Object>(running.values()); }

    /** Snapshot of instance -> game, for modules that need the world and the game together (replay recording). */
    public Map<InstanceContainer, Object> entries() { return new LinkedHashMap<InstanceContainer, Object>(running); }

    public int size() { return running.size(); }
}
