package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.instance.InstanceContainer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The games running on this process, keyed by the instance each one owns. */
public final class Games {

    private final Map<InstanceContainer, BedwarsGame> byInstance = new LinkedHashMap<InstanceContainer, BedwarsGame>();
    private final java.nio.file.Path slimeRoot;

    public Games(java.nio.file.Path slimeRoot) { this.slimeRoot = slimeRoot; }

    /** Create a game on a fresh instance for this map. */
    public BedwarsGame play(MapInfo map) {
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        Arena arena = new Arena(map, instance, slimeRoot);
        BedwarsGame game = new BedwarsGame(arena);
        byInstance.put(instance, game);
        game.start();
        return game;
    }

    public BedwarsGame byInstance(InstanceContainer instance) { return byInstance.get(instance); }

    /** The game running on this instance, whatever concrete type the caller holds. */
    public BedwarsGame byInstance(net.minestom.server.instance.Instance instance) {
        return instance instanceof InstanceContainer c ? byInstance.get(c) : null;
    }

    public List<BedwarsGame> all() { return new ArrayList<BedwarsGame>(byInstance.values()); }

    public int size() { return byInstance.size(); }
}
