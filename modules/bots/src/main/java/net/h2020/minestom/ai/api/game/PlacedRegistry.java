package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;

import java.util.HashMap;
import java.util.Map;

public final class PlacedRegistry {
    private static final Map<World, BedwarsView> VIEWS = new HashMap<>();
    private PlacedRegistry() {}
    public static void register(World w, BedwarsView v) { if (w != null && v != null) VIEWS.put(w, v); }
    public static void unregister(World w) { if (w != null) VIEWS.remove(w); }
    public static boolean isPlaced(World w, int x, int y, int z) {
        BedwarsView v = VIEWS.get(w);
        if (v == null) return true;
        return v.isPlaced(new Location(w, x, y, z));
    }
    public static boolean managed(World w) { return VIEWS.containsKey(w); }
}
