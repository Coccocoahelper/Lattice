package net.h2020.minestom;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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

    private final Map<String, MapInfo> byName = new LinkedHashMap<>();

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
            Object pts = root.get("points");
            if (pts instanceof Map) {
                for (Map.Entry<String, Object> e : ((Map<String, Object>) pts).entrySet()) {
                    double[] p = firstPoint(e.getValue());
                    if (p != null) points.put(e.getKey(), p);
                }
            }

            String speed = root.get("generator-speed") == null ? null : String.valueOf(root.get("generator-speed"));
            int limit = intOf(root.get("build-limit"), 0);
            int floor = intOf(root.get("build-floor"), 0);
            byName.put(name.toLowerCase(java.util.Locale.ROOT),
                    new MapInfo(name, family, teams, speed, limit, floor, points));
        } catch (Exception ignored) {
            // a malformed file is skipped rather than taking the server down
        }
    }

    /** A point value is a list of {x,y,z,yaw} maps; take the first. */
    @SuppressWarnings("unchecked")
    private static double[] firstPoint(Object value) {
        if (!(value instanceof List)) return null;
        List<Object> list = (List<Object>) value;
        if (list.isEmpty()) return null;
        Object first = list.get(0);
        if (!(first instanceof Map)) return null;
        Map<String, Object> m = (Map<String, Object>) first;
        return new double[]{dbl(m.get("x")), dbl(m.get("y")), dbl(m.get("z")), dbl(m.get("yaw"))};
    }

    private static double dbl(Object o) { return o instanceof Number n ? n.doubleValue() : 0; }
    private static int intOf(Object o, int fallback) { return o instanceof Number n ? n.intValue() : fallback; }

    public MapInfo byName(String name) {
        return name == null ? null : byName.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    public List<MapInfo> all() { return new ArrayList<>(byName.values()); }

    public int size() { return byName.size(); }

    /** Maps of one family, excluding lobbies - the same rule the Bukkit selector applies. */
    public List<MapInfo> arenas(String family) {
        List<MapInfo> out = new ArrayList<>();
        for (MapInfo m : byName.values())
            if (m.family().equalsIgnoreCase(family) && !m.isLobby()) out.add(m);
        return out;
    }
}
