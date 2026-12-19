package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class GeneratorRegistry {
    private static final Map<World, List<Location>> BY_WORLD = new HashMap<>();
    private static final Map<World, List<Location>> ISLANDS = new HashMap<>();
    private static final Map<World, List<String>> ISLAND_NAMES = new HashMap<>();
    public static final int TEAM_GEN = 0, DIAMOND_GEN = 1, EMERALD_GEN = 2, SHOP = 3, BED = 4, TYPES = 5;
    private static final Map<World, List<Location>[]> POI = new HashMap<>();
    private GeneratorRegistry() {}

    public static void set(World w, List<Location> gens) { if (w != null) BY_WORLD.put(w, new ArrayList<>(gens)); }
    public static void clear(World w) {
        if (w == null) return;
        BY_WORLD.remove(w); ISLANDS.remove(w); POI.remove(w); ISLAND_NAMES.remove(w);
    }
    @SuppressWarnings("unchecked")
    public static void setPoints(World w, int type, List<Location> points) {
        if (w == null || type < 0 || type >= TYPES) return;
        List<Location>[] arr = POI.get(w);
        if (arr == null) { arr = new List[TYPES]; POI.put(w, arr); }
        arr[type] = new ArrayList<>(points);
    }
    public static Double nearest(World w, int type, Location at) {
        List<Location>[] arr = POI.get(w);
        if (arr == null || arr[type] == null || arr[type].isEmpty() || at == null) return null;
        double best = Double.MAX_VALUE;
        for (Location l : arr[type]) {
            if (l.getWorld() != at.getWorld()) continue;
            best = Math.min(best, l.distance(at));
        }
        return best == Double.MAX_VALUE ? null : best;
    }
    public static List<Location> points(World w, int type) {
        List<Location>[] arr = POI.get(w);
        if (arr == null || type < 0 || type >= TYPES || arr[type] == null) return java.util.Collections.emptyList();
        return arr[type];
    }
    public static boolean near(World w, int type, Location at, double radius) {
        Double d = nearest(w, type, at);
        return d != null && d <= radius;
    }
    public static void setIslands(World w, List<Location> islands) { setIslands(w, islands, null); }
    public static void setIslands(World w, List<Location> islands, List<String> names) {
        if (w == null) return;
        ISLANDS.put(w, new ArrayList<>(islands));
        if (names != null) ISLAND_NAMES.put(w, new ArrayList<>(names));
    }
    public static List<Location> islands(World w) {
        List<Location> l = ISLANDS.get(w);
        return l == null ? java.util.Collections.<Location>emptyList() : l;
    }
    public static String islandName(World w, int index) {
        List<String> names = ISLAND_NAMES.get(w);
        if (names == null || index < 0 || index >= names.size()) return null;
        return names.get(index);
    }
    public static int islandIndex(World w, Location at) {
        List<Location> islands = ISLANDS.get(w);
        if (islands == null || islands.isEmpty() || at == null) return 0;
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < islands.size(); i++) {
            Location l = islands.get(i);
            if (l.getWorld() != at.getWorld()) continue;
            double d = l.distanceSquared(at);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }
    public static Double nearest(World w, Location at) {
        List<Location> gens = BY_WORLD.get(w);
        if (gens == null || gens.isEmpty() || at == null) return null;
        double best = Double.MAX_VALUE;
        for (Location g : gens) {
            if (g.getWorld() != at.getWorld()) continue;
            best = Math.min(best, g.distance(at));
        }
        return best == Double.MAX_VALUE ? null : best;
    }
}
