package net.h2020.minestom;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reads every {@code maps/<family>/<map>/map.yml} into {@link MapInfo}s.
 *
 * <p>This is the first thing the port shares with the Bukkit server rather than replacing: the metadata is plain
 * YAML and the format is already right, so both read the same files. Only the world itself differs - the Bukkit
 * server pulls a slime copy, Minestom will load an Anvil region once that part exists.
 */
public final class MapCatalog {

    /**
     * Keyed by {@code family/name}, not by name alone.
     *
     * <p>A map name is not unique across families - seven are shared today (Lighthouse, Mirage, Rooftop, Grave,
     * Horizon, Frost, Agni Temple each exist in two families). Keying on the name let the second file silently
     * replace the first, so asking for Lighthouse returned the Duels one and Bed Wars Lighthouse became unreachable.
     * The Bukkit server keys on family/name for exactly this reason and the port follows it.
     */
    private final Map<String, MapInfo> byKey = new LinkedHashMap<>();

    public MapCatalog(Path mapsDir) {
        load(mapsDir);
    }

    private void load(Path mapsDir) {
        if (!Files.isDirectory(mapsDir)) return;
        try (Stream<Path> families = Files.list(mapsDir)) {
            families.filter(Files::isDirectory).forEach(familyDir -> {
                try (Stream<Path> maps = Files.list(familyDir)) {
                    maps.filter(Files::isDirectory).forEach(this::readOne);
                } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }

    @SuppressWarnings("unchecked")
    private void readOne(Path mapDir) {
        Path file = mapDir.resolve("map.yml");
        if (!Files.isRegularFile(file)) return;
        try {
            Object parsed = new Yaml().load(Files.newBufferedReader(file));
            if (!(parsed instanceof Map)) return;
            Map<String, Object> root = (Map<String, Object>) parsed;

            String name = String.valueOf(root.getOrDefault("name", mapDir.getFileName().toString()));
            String family = String.valueOf(root.getOrDefault("family", ""));
            List<Integer> teams = new ArrayList<>();
            Object teamsRaw = root.get("teams");
            if (teamsRaw instanceof List) for (Object o : (List<Object>) teamsRaw)
                if (o instanceof Number n) teams.add(n.intValue());

            Map<String, double[]> points = new LinkedHashMap<>();
            Map<String, List<double[]>> allPoints = new LinkedHashMap<>();
            Object pts = root.get("points");
            if (pts instanceof Map) {
                for (Map.Entry<String, Object> e : ((Map<String, Object>) pts).entrySet()) {
                    List<double[]> every = everyPoint(e.getValue());
                    if (!every.isEmpty()) {
                        points.put(e.getKey(), every.get(0));
                        allPoints.put(e.getKey(), every);
                    }
                }
            }

            String speed = root.get("generator-speed") == null ? null : String.valueOf(root.get("generator-speed"));
            List<String> tags = new ArrayList<String>();
            Object tagsRaw = root.get("tags");
            if (tagsRaw instanceof List) for (Object o : (List<Object>) tagsRaw)
                if (o != null) tags.add(String.valueOf(o).toLowerCase(Locale.ROOT));
            int limit = intOf(root.get("build-limit"), 0);
            int floor = intOf(root.get("build-floor"), 0);
            double[] bmin = null, bmax = null;
            Object bounds = root.get("bounds");
            if (bounds instanceof Map) {
                Map<String, Object> bm = (Map<String, Object>) bounds;
                bmin = corner(bm.get("min"));
                bmax = corner(bm.get("max"));
            }
            byKey.put(key(family, name),
                    new MapInfo(name, family, teams, speed, limit, floor, bmin, bmax, points, allPoints, tags));
        } catch (Exception ignored) {
            // a malformed file is skipped rather than taking the server down
        }
    }

    /** A point value is a list of {x,y,z,yaw} maps; keep every entry. */
    @SuppressWarnings("unchecked")
    private static List<double[]> everyPoint(Object value) {
        List<double[]> out = new ArrayList<double[]>();
        if (!(value instanceof List)) return out;
        for (Object o : (List<Object>) value) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            out.add(new double[]{dbl(m.get("x")), dbl(m.get("y")), dbl(m.get("z")), dbl(m.get("yaw"))});
        }
        return out;
    }

    private static double dbl(Object o) { return o instanceof Number n ? n.doubleValue() : 0; }
    private static int intOf(Object o, int fallback) { return o instanceof Number n ? n.intValue() : fallback; }
    private static double[] corner(Object o) {
        if (!(o instanceof Map)) return null;
        Map<?, ?> m = (Map<?, ?>) o;
        return new double[]{dbl(m.get("x")), dbl(m.get("y")), dbl(m.get("z"))};
    }

    /** family + "/" + lowercased name, the identity a map actually has. */
    private static String key(String family, String name) {
        return (family == null ? "" : family.toLowerCase(java.util.Locale.ROOT)) + "/"
                + (name == null ? "" : name.toLowerCase(java.util.Locale.ROOT));
    }

    /** True when one of the map's tags is switched off in config.yml maps.disabled-tags. */
    public static boolean disabled(MapInfo m) {
        if (m == null || m.tags() == null || m.tags().isEmpty()) return false;
        java.util.List<String> off = LatticeConfig.get().disabledTags;
        if (off == null || off.isEmpty()) return false;
        for (String tag : m.tags()) {
            if (tag == null) continue;
            if (off.contains(tag.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** A map by family and name, the unambiguous lookup. */
    public MapInfo byName(String family, String name) {
        MapInfo m = byKey.get(key(family, name));
        return disabled(m) ? null : m;
    }

    /**
     * A map by name alone.
     *
     * <p>Convenient when the name is unique. When it is not, the first family in iteration order wins, so callers
     * that care which one they mean should use {@link #byName(String, String)} - the command prints the family of
     * what it resolved so a surprise is visible.
     */
    public MapInfo byName(String name) {
        if (name == null) return null;
        String want = name.toLowerCase(java.util.Locale.ROOT);
        for (MapInfo m : byKey.values())
            if (!disabled(m) && m.name().toLowerCase(java.util.Locale.ROOT).equals(want)) return m;
        return null;
    }

    /**
     * Resolve a lookup string: {@code "bedwars/Lighthouse"} is unambiguous, {@code "Lighthouse"} resolves by name
     * alone (first family in iteration order when the name is shared).
     */
    public MapInfo resolve(String spec) {
        if (spec == null) return null;
        int slash = spec.indexOf('/');
        if (slash > 0) return byName(spec.substring(0, slash), spec.substring(slash + 1));
        return byName(spec);
    }

    public List<MapInfo> all() {
        List<MapInfo> out = new ArrayList<>();
        for (MapInfo m : byKey.values()) if (!disabled(m)) out.add(m);
        return out;
    }

    public int size() { return all().size(); }

    /** Maps of one family, excluding lobbies - the same rule the Bukkit selector applies. */
    public List<MapInfo> arenas(String family) {
        List<MapInfo> out = new ArrayList<MapInfo>();
        for (MapInfo m : byKey.values())
            if (!disabled(m) && m.family().equalsIgnoreCase(family) && !m.isLobby()) out.add(m);
        return out;
    }

    /** Every `lobby`-tagged map for a family, sorted case-insensitively (the /settings hub picker's list). */
    public List<String> lobbyChoices(String family) {
        String fam = family == null ? "main" : family.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<String>();
        for (MapInfo m : byKey.values()) {
            if (disabled(m)) continue;
            if (m.tags() == null || !m.tags().contains("lobby")) continue;
            if (!m.tags().contains(fam + "_lobby")) continue;
            out.add(m.name());
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }
}
