package net.h2020.api.game;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;

import java.util.HashMap;
import java.util.Map;

/** Which blocks of a world are player-placed, for whatever asks (the pathfinder, the block tactics). */
public final class PlacedRegistry {
    private static final Map<Instance, BedwarsView> VIEWS = new HashMap<>();

    private PlacedRegistry() {}

    public static void register(Instance w, BedwarsView v) { if (w != null && v != null) VIEWS.put(w, v); }

    public static void unregister(Instance w) { if (w != null) VIEWS.remove(w); }

    public static boolean isPlaced(Instance w, int x, int y, int z) {
        BedwarsView v = VIEWS.get(w);
        if (v == null) return true;
        return v.isPlaced(new Pos(x, y, z));
    }

    public static boolean managed(Instance w) { return VIEWS.containsKey(w); }
}
