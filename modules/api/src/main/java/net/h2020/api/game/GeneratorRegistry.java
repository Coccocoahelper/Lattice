package net.h2020.api.game;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Where the generators of a game world are, so anything outside the game module can ask "is somebody farming?". */
public final class GeneratorRegistry {
    private static final Map<Instance, List<Pos>> BY_WORLD = new HashMap<>();
    private static final Map<Instance, List<Pos>> ISLANDS = new HashMap<>();
    private static final Map<Instance, List<String>> ISLAND_NAMES = new HashMap<>();
    public static final int TEAM_GEN = 0, DIAMOND_GEN = 1, EMERALD_GEN = 2, SHOP = 3, BED = 4, TYPES = 5;
    private static final Map<Instance, List<Pos>[]> POI = new HashMap<>();

    private GeneratorRegistry() {}

    public static void set(Instance w, List<Pos> gens) {
        if (w == null) return;
        BY_WORLD.put(w, new ArrayList<Pos>(gens));
    }

    public static void clear(Instance w) {
        if (w == null) return;
        BY_WORLD.remove(w);
        ISLANDS.remove(w);
        POI.remove(w);
        ISLAND_NAMES.remove(w);
    }

    @SuppressWarnings("unchecked")
    public static void setPoints(Instance w, int type, List<Pos> points) {
        if (w == null || type < 0 || type >= TYPES) return;
        List<Pos>[] arr = POI.get(w);
        if (arr == null) { arr = new List[TYPES]; POI.put(w, arr); }
        arr[type] = new ArrayList<Pos>(points);
    }

    public static Double nearest(Instance w, int type, Pos at) {
        List<Pos>[] arr = POI.get(w);
        if (arr == null || arr[type] == null || arr[type].isEmpty() || at == null) return null;
        double best = Double.MAX_VALUE;
        for (Pos l : arr[type]) best = Math.min(best, l.distance(at));
        return best == Double.MAX_VALUE ? null : best;
    }

    public static List<Pos> points(Instance w, int type) {
        List<Pos>[] arr = POI.get(w);
        if (arr == null || type < 0 || type >= TYPES || arr[type] == null) return Collections.emptyList();
        return arr[type];
    }

    public static boolean near(Instance w, int type, Pos at, double radius) {
        Double d = nearest(w, type, at);
        return d != null && d <= radius;
    }

    public static void setIslands(Instance w, List<Pos> islands) { setIslands(w, islands, null); }

    public static void setIslands(Instance w, List<Pos> islands, List<String> names) {
        if (w == null) return;
        ISLANDS.put(w, new ArrayList<Pos>(islands));
        if (names != null) ISLAND_NAMES.put(w, new ArrayList<String>(names));
    }

    public static List<Pos> islands(Instance w) {
        List<Pos> l = ISLANDS.get(w);
        return l == null ? Collections.<Pos>emptyList() : l;
    }

    public static String islandName(Instance w, int index) {
        List<String> names = ISLAND_NAMES.get(w);
        if (names == null || index < 0 || index >= names.size()) return null;
        return names.get(index);
    }

    public static int islandIndex(Instance w, Pos at) {
        List<Pos> islands = ISLANDS.get(w);
        if (islands == null || islands.isEmpty() || at == null) return 0;
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < islands.size(); i++) {
            double d = islands.get(i).distanceSquared(at);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    public static Double nearest(Instance w, Pos at) {
        List<Pos> gens = BY_WORLD.get(w);
        if (gens == null || gens.isEmpty() || at == null) return null;
        double best = Double.MAX_VALUE;
        for (Pos g : gens) best = Math.min(best, g.distance(at));
        return best == Double.MAX_VALUE ? null : best;
    }
}
