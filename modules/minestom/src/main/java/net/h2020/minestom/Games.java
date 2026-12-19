package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The games running on this process, keyed by the instance each one owns.
 *
 * <p>One map family, one game class: Bed Wars, SkyWars and Duels each run on their own instances, and a caller that
 * only has an {@link Instance} asks {@link #gameAt} and switches on what it gets back.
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

    private final Map<InstanceContainer, BedwarsGame> bedwars = new LinkedHashMap<InstanceContainer, BedwarsGame>();
    private final Map<InstanceContainer, SkywarsGame> skywars = new LinkedHashMap<InstanceContainer, SkywarsGame>();
    private final Map<InstanceContainer, DuelsGame> duels = new LinkedHashMap<InstanceContainer, DuelsGame>();
    private final Map<InstanceContainer, PracticeGame> practice = new LinkedHashMap<InstanceContainer, PracticeGame>();
    private final Path slimeRoot;

    public Games(Path slimeRoot) { this.slimeRoot = slimeRoot; }

    public BedwarsGame playBedwars(MapInfo map) {
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        BedwarsGame game = new BedwarsGame(new Arena(map, instance, slimeRoot));
        bedwars.put(instance, game);
        game.start();
        return game;
    }

    public SkywarsGame playSkywars(MapInfo map) { return playSkywars(map, false); }

    public SkywarsGame playSkywars(MapInfo map, boolean insane) {
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        SkywarsGame game = new SkywarsGame(new Arena(map, instance, slimeRoot), insane);
        skywars.put(instance, game);
        game.start();
        return game;
    }

    public DuelsGame playDuels(MapInfo map) {
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        DuelsGame game = new DuelsGame(new Arena(map, instance, slimeRoot));
        duels.put(instance, game);
        game.start();
        return game;
    }

    /** A practice session on a generated arena. */
    public PracticeGame playPractice(GameModes.Mode mode) {
        PracticeGame game = new PracticeGame(mode);
        practice.put(game.instance(), game);
        game.start();
        return game;
    }

    /** The Bed Wars game on this instance, or null. */
    public BedwarsGame byInstance(InstanceContainer instance) { return bedwars.get(instance); }
    public BedwarsGame byInstance(Instance instance) {
        return instance instanceof InstanceContainer c ? bedwars.get(c) : null;
    }

    /** Any game running on this instance, whichever family it belongs to. */
    public Object gameAt(Instance instance) {
        if (!(instance instanceof InstanceContainer c)) return null;
        BedwarsGame b = bedwars.get(c);
        if (b != null) return b;
        SkywarsGame s = skywars.get(c);
        if (s != null) return s;
        DuelsGame d = duels.get(c);
        if (d != null) return d;
        return practice.get(c);
    }

    public List<Object> all() {
        List<Object> out = new ArrayList<Object>();
        out.addAll(bedwars.values());
        out.addAll(skywars.values());
        out.addAll(duels.values());
        out.addAll(practice.values());
        return out;
    }

    public int size() { return bedwars.size() + skywars.size() + duels.size() + practice.size(); }
}
