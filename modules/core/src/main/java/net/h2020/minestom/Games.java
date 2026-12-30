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
    private static volatile Games current;

    public Games(Path slimeRoot) { this.slimeRoot = slimeRoot; current = this; }

    public Path slimeRoot() { return slimeRoot; }

    /** The Games registry created at boot, for commands and selftests. */
    public static Games current() { return current; }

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

    /** Look up a running game by its admin id. */
    public Object byId(String id) {
        if (id == null) return null;
        for (Object g : running.values()) {
            if (g instanceof LatticeGame lg && id.equalsIgnoreCase(lg.gameId())) return g;
        }
        return null;
    }

    /** Remove a finished game from the running map; its world goes once nobody stands in it. */
    public void remove(Object game) {
        if (game == null) return;
        running.entrySet().removeIf(e -> {
            if (e.getValue() == game) {
                synchronized (LIVE) { LIVE.remove(e.getKey()); }
                closing.put(e.getKey(), game);
                return true;
            }
            return false;
        });
    }

    /** Worlds of removed games that somebody may still be leaving, with their game. */
    private final Map<InstanceContainer, Object> closing = new java.util.IdentityHashMap<InstanceContainer, Object>();
    /** Sweeps each ended game has been empty for. */
    private final Map<Object, Integer> empty = new java.util.IdentityHashMap<Object, Integer>();
    private final java.util.List<java.util.function.BiConsumer<Instance, Object>> closed = new ArrayList<>();

    /** Called with the world and the game when both are gone for good, to drop what is kept about them. */
    public void onClosed(java.util.function.BiConsumer<Instance, Object> hook) { closed.add(hook); }

    /** Every few seconds: games that are over and empty are removed, and their worlds unloaded. */
    void sweep() {
        for (Map.Entry<InstanceContainer, Object> e : entries().entrySet()) {
            Object game = e.getValue();
            boolean over = game instanceof LatticeGame lg && "ENDING".equals(lg.gameState());
            if (!over || !e.getKey().getPlayers().isEmpty()) { empty.remove(game); continue; }
            if (empty.merge(game, 1, Integer::sum) < 3) continue;
            empty.remove(game);
            try { ((LatticeGame) game).shutdown(); } catch (Throwable t) { t.printStackTrace(); }
            remove(game);
        }
        closing.entrySet().removeIf(e -> {
            InstanceContainer world = e.getKey();
            if (!world.getPlayers().isEmpty()) return false;
            for (java.util.function.BiConsumer<Instance, Object> hook : closed) {
                try { hook.accept(world, e.getValue()); } catch (Throwable t) { t.printStackTrace(); }
            }
            net.minestom.server.MinecraftServer.getInstanceManager().unregisterInstance(world);
            return true;
        });
    }

    /** Snapshot of instance -> game, for modules that need the world and the game together (replay recording). */
    public Map<InstanceContainer, Object> entries() { return new LinkedHashMap<InstanceContainer, Object>(running); }

    public int size() { return running.size(); }
}
