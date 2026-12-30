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
    /** family/name key -> map folder, so editing commands can write the same map.yml the catalogue read. */
    private final Map<String, Path> byKeyDir = new LinkedHashMap<>();
    /** Keys of maps without a world file; empty when the server runs without any world files. */
    private final java.util.Set<String> withoutWorld = new java.util.HashSet<>();
    private final Path mapsDir;

    public MapCatalog(Path mapsDir) {
        this.mapsDir = mapsDir;
        load(mapsDir);
    }

    public Path dir() { return mapsDir; }

    /** Re-read every map.yml (after a map editor or tag command wrote one). */
    public void reload() {
        byKey.clear();
        byKeyDir.clear();
        withoutWorld.clear();
        load(mapsDir);
    }

    private void load(Path mapsDir) {
        if (mapsDir == null || !Files.isDirectory(mapsDir)) return;
        try (Stream<Path> families = Files.list(mapsDir)) {
            families.filter(Files::isDirectory).forEach(familyDir -> {
                try (Stream<Path> maps = Files.list(familyDir)) {
                    maps.filter(Files::isDirectory).forEach(this::readOne);
                } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
        Path slime = Path.of(System.getProperty("lattice.slime", "slime_worlds"));
        if (!Files.isDirectory(slime)) return;
        for (Map.Entry<String, MapInfo> e : byKey.entrySet())
            if (SlimeWorldBuilder.slimeFile(slime, e.getValue().family(), e.getValue().name()) == null) withoutWorld.add(e.getKey());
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
            else if (teamsRaw instanceof Number n) teams.add(n.intValue());

            Map<String, double[]> points = new LinkedHashMap<>();
            Map<String, List<double[]>> allPoints = new LinkedHashMap<>();
            Object pts = root.get("points");
            if (pts instanceof Map) {
                readPoints((Map<String, Object>) pts, "", points, allPoints);
            }

            String speed = root.get("generator-speed") == null ? null : String.valueOf(root.get("generator-speed"));
            List<String> tags = new ArrayList<String>();
            Object tagsRaw = root.get("tags");
            if (tagsRaw instanceof List) for (Object o : (List<Object>) tagsRaw)
                if (o != null) addTag(tags, String.valueOf(o));
            else if (tagsRaw instanceof String ts) for (String part : ts.split(",")) addTag(tags, part);
            int limit = intOf(root.get("build-limit"), 0);
            int floor = intOf(root.get("build-floor"), 0);
            double[] bmin = null, bmax = null;
            Object bounds = root.get("bounds");
            if (bounds instanceof Map) {
                Map<String, Object> bm = (Map<String, Object>) bounds;
                bmin = corner(bm.get("min"));
                bmax = corner(bm.get("max"));
            }
            String k = key(family, name);
            // where nothing was measured the file has the ends of the number range, the wrong way round: that side is open
            if (bmin != null && bmax != null) for (int i = 0; i < 3; i++) {
                if (bmin[i] > 1e9) bmin[i] = -1e9;
                if (bmax[i] < -1e9) bmax[i] = 1e9;
            }
            int[] build = heights(family, limit, floor, allPoints);
            limit = build[0];
            floor = build[1];
            byKey.put(k, new MapInfo(name, family, teams, speed, limit, floor, bmin, bmax, points, allPoints, tags));
            byKeyDir.put(k, mapDir);
        } catch (Exception ignored) {
            // a malformed file is skipped rather than taking the server down
        }
    }

    /**
     * The heights players may build between. The published ones belong to a world that sometimes stands higher or lower
     * than ours, and where none is known the file says 96: both can lie under or over the place people start at. Then
     * they are taken from the starts, with the room other maps have (the middle one of all: 22 blocks over a Bed Wars
     * spawn and 8 under it, 15 over the highest SkyWars cage or chest).
     */
    static int[] heights(String family, int limit, int floor, Map<String, List<double[]>> points) {
        boolean beds = "BEDWARS".equals(family);
        if (!beds && !"SKYWARS".equals(family)) return new int[]{limit, floor};
        double top = Double.NEGATIVE_INFINITY, low = Double.POSITIVE_INFINITY;
        for (Map.Entry<String, List<double[]>> e : points.entrySet()) {
            if (beds ? !(e.getKey().startsWith("team.") && e.getKey().endsWith(".spawn")) : !e.getKey().startsWith("island.")) continue;
            for (double[] p : e.getValue()) { top = Math.max(top, p[1]); low = Math.min(low, p[1]); }
        }
        if (low > top) return new int[]{limit, floor};
        if (beds && floor > low - 3) {
            int right = (int) low - 8;
            // under the ground even: the whole world is moved, and the upper end with it
            if (floor > low && limit > 0) limit += right - floor;
            floor = right;
        }
        if (limit > 0 && limit < top + 8) limit = (int) top + (beds ? 22 : 15);
        return new int[]{limit, floor};
    }

    private static void addTag(List<String> out, String raw) {
        if (raw == null) return;
        String t = raw.trim().toLowerCase(Locale.ROOT);
        if (!t.isEmpty() && !out.contains(t)) out.add(t);
    }

    /** Flat point keys and nested point sections are both accepted, matching MapFiles on main. */
    @SuppressWarnings("unchecked")
    private static void readPoints(Map<String, Object> sec, String prefix,
                                   Map<String, double[]> points, Map<String, List<double[]>> allPoints) {
        for (Map.Entry<String, Object> e : sec.entrySet()) {
            String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
            Object v = e.getValue();
            if (v instanceof Map<?, ?> m) {
                Map<String, Object> mm = (Map<String, Object>) m;
                if (mm.containsKey("x") && (mm.containsKey("z") || mm.containsKey("y"))) {
                    List<double[]> every = everyPoint(java.util.List.of(mm));
                    if (!every.isEmpty()) { points.put(key, every.get(0)); allPoints.put(key, every); }
                } else {
                    readPoints(mm, key, points, allPoints);
                }
                continue;
            }
            List<double[]> every = everyPoint(v);
            if (!every.isEmpty()) {
                points.put(key, every.get(0));
                allPoints.put(key, every);
            }
        }
    }

    /** A point value is a list of {x,y,z,yaw} maps or "x,y,z[,yaw]" strings; keep every entry. */
    @SuppressWarnings("unchecked")
    private static List<double[]> everyPoint(Object value) {
        List<double[]> out = new ArrayList<double[]>();
        List<Object> entries = new ArrayList<Object>();
        if (value instanceof List) entries.addAll((List<Object>) value);
        else if (value != null) entries.add(value);
        for (Object o : entries) {
            if (o instanceof Map) {
                Map<String, Object> m = (Map<String, Object>) o;
                out.add(new double[]{dbl(m.get("x")), dbl(m.get("y")), dbl(m.get("z")), dbl(m.get("yaw"))});
            } else if (o instanceof String s) {
                String[] parts = s.trim().split("[,\\s]+");
                if (parts.length < 3) continue;
                try {
                    out.add(new double[]{Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                            Double.parseDouble(parts[2]), parts.length > 3 ? Double.parseDouble(parts[3]) : 0});
                } catch (NumberFormatException ignored) { }
            }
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

    /** Resolve ignoring disabled tags, matching main's MapService.byName for admin/map-editor lookups. */
    public MapInfo resolveAny(String spec) {
        if (spec == null) return null;
        int slash = spec.indexOf('/');
        if (slash > 0) return byKey.get(key(spec.substring(0, slash), spec.substring(slash + 1)));
        String want = spec.toLowerCase(Locale.ROOT);
        for (MapInfo m : byKey.values())
            if (m.name().toLowerCase(Locale.ROOT).equals(want)) return m;
        return null;
    }

    public List<MapInfo> all() {
        List<MapInfo> out = new ArrayList<>();
        for (MapInfo m : byKey.values()) if (!disabled(m)) out.add(m);
        return out;
    }

    /** The map folder for a map (family/name spec or name), ignoring disabled tags. Null when unknown. */
    public Path folderOf(String spec) {
        if (spec == null) return null;
        int slash = spec.indexOf('/');
        String key;
        if (slash > 0) key = key(spec.substring(0, slash), spec.substring(slash + 1));
        else {
            key = null;
            String want = spec.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, MapInfo> e : byKey.entrySet())
                if (e.getValue().name().toLowerCase(Locale.ROOT).equals(want)) { key = e.getKey(); break; }
        }
        return key == null ? null : byKeyDir.get(key);
    }

    /** The map folder for a loaded MapInfo. */
    public Path folderOf(MapInfo m) {
        if (m == null) return null;
        return byKeyDir.get(key(m.family(), m.name()));
    }

    /** Every map including ones switched off by a disabled tag, for tags/maplist admin views. */
    public List<MapInfo> allIncludingDisabled() {
        return new ArrayList<>(byKey.values());
    }

    /** tag -> {number of maps, disabled?1:0}, matching main's MapServiceImpl.tagSummary. */
    public Map<String, int[]> tagSummary() {
        Map<String, int[]> out = new java.util.TreeMap<>();
        List<String> off = LatticeConfig.get().disabledTags;
        for (MapInfo m : byKey.values()) {
            if (m.tags() == null) continue;
            for (String tag : m.tags()) {
                if (tag == null) continue;
                int[] v = out.computeIfAbsent(tag, k -> new int[2]);
                v[0]++;
                if (off != null && off.contains(tag.toLowerCase(Locale.ROOT))) v[1] = 1;
            }
        }
        return out;
    }

    public int size() { return all().size(); }

    /**
     * Maps of one family that can be offered or picked: no lobbies, the same rule the Bukkit selector applies, and none
     * without a world file, which would put the players on bare platforms. Asking for such a map by name still works.
     */
    /**
     * The maps a mode can be played on: of its family, for its number of teams and, for Duels, out of its pool. All Duels
     * maps have two teams, and without the pool a Sumo duel lands on a Bridge or Spleef map. A map without a pool tag
     * fits everywhere, so that a new one is not left out.
     */
    public List<MapInfo> arenas(GameModes.Mode mode) {
        String pool = mode.family().equalsIgnoreCase("DUELS") ? duelsPool(mode.id()) : null;
        List<MapInfo> out = new ArrayList<MapInfo>();
        for (MapInfo m : arenas(mode.family())) {
            if (!m.teams().isEmpty() && !m.teams().contains(mode.teams())) continue;
            if (pool != null && !m.tags().contains(pool) && m.tags().stream().anyMatch(DUELS_POOLS::contains)) continue;
            out.add(m);
        }
        return out;
    }

    private static final java.util.Set<String> DUELS_POOLS = java.util.Set.of("sumo", "bridge", "spleef", "bowspleef", "bedwars",
            "bedrush", "skywars", "quake", "parkour", "uhc", "classic");

    /** Boxing, NoDebuff, Combo, OP and Bow are all fought on the plain arenas. */
    private static String duelsPool(String mode) {
        return switch (mode.toLowerCase(java.util.Locale.ROOT)) {
            case "duels_sumo" -> "sumo";
            case "duels_uhc" -> "uhc";
            default -> "classic";
        };
    }

    public List<MapInfo> arenas(String family) {
        List<MapInfo> out = new ArrayList<MapInfo>();
        for (MapInfo m : byKey.values())
            if (!disabled(m) && m.family().equalsIgnoreCase(family) && !m.isLobby()
                    && !withoutWorld.contains(key(m.family(), m.name()))) out.add(m);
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
