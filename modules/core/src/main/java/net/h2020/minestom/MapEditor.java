package net.h2020.minestom;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * In-place editing of one point in a map.yml, ported from main's {@code net.h2020.maps.MapEditor} to the same file
 * schema. A point is one entry of {@code points.<key>} and is stored as {@code {x, y, z, yaw}}, with the yaw rounded
 * to the nearest 15 degrees. Multiple entries per key are preserved (a bed is two points, generators repeat).
 *
 * <p>The YAML is read and written as a plain tree with SnakeYAML. Point keys keep their dots as a single key under
 * {@code points} (main uses YamlConfiguration's '/' path separator for exactly this), so files stay readable by both
 * the Bukkit branch and this port.
 */
public final class MapEditor {

    /** One point: position and yaw, matching the map.yml point schema. */
    public record Point(double x, double y, double z, float yaw) { }

    public static final String MAP_YML = "map.yml";

    private MapEditor() { }

    // ------------------------------------------------------------------ public writes

    public static boolean setPoint(Path mapDir, String key, double x, double y, double z, float yaw,
                                   boolean secondPoint) {
        return writePoint(mapDir, key, x, y, z, yaw, secondPoint, -1);
    }

    /** index -2 appends a new entry, >= 0 replaces that entry, -1 replaces the first. */
    public static boolean writePoint(Path mapDir, String key, double x, double y, double z, float yaw,
                                     boolean secondPoint, int index) {
        if (mapDir == null || !Files.isDirectory(mapDir)) return false;
        Path f = mapDir.resolve(MAP_YML);
        if (!Files.isRegularFile(f)) return false;
        Map<String, Object> root = load(f);
        if (root == null) return false;
        Map<String, Object> points = pointsMap(root, true);
        List<Map<String, Object>> list = pointEntries(points, key);
        Map<String, Object> p = point(x, y, z, yaw);
        if (index == -2) {
            list.add(p);
            points.put(key, list);
            return save(f, root);
        }
        if (index > 0 && index < list.size()) {
            list.set(index, p);
            points.put(key, list);
            return save(f, root);
        }
        if (list.isEmpty() || !secondPoint) {
            if (list.isEmpty()) list.add(p); else list.set(0, p);
        } else {
            // a bed is two blocks: the clicked one is the foot, the head sits beside it on the long axis
            list.set(0, p);
            boolean northSouth = yaw >= -45 && yaw < 45;
            boolean eastWest = Math.abs(yaw) >= 45 && Math.abs(yaw) < 135;
            double hx = x + (northSouth ? 1 : 0);
            double hz = z + (eastWest ? (yaw > 0 ? -1 : 1) : 0);
            Map<String, Object> head = point(hx, y, hz, yaw);
            if (list.size() > 1) list.set(1, head); else list.add(head);
        }
        points.put(key, list);
        return save(f, root);
    }

    /** Replace a key with exactly two points (a base box is two opposite corners, not a bed). */
    public static boolean setPair(Path mapDir, String key, Point first, Point second) {
        return writePointList(mapDir, key, java.util.Arrays.asList(first, second));
    }

    public static boolean writePointList(Path mapDir, String key, List<Point> pts) {
        if (mapDir == null || !Files.isDirectory(mapDir)) return false;
        Path f = mapDir.resolve(MAP_YML);
        if (!Files.isRegularFile(f)) return false;
        Map<String, Object> root = load(f);
        if (root == null) return false;
        Map<String, Object> points = pointsMap(root, true);
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (Point p : pts) list.add(point(p.x(), p.y(), p.z(), p.yaw()));
        if (list.isEmpty()) points.remove(key); else points.put(key, list);
        return save(f, root);
    }

    /** Set both halves of a bed from a clicked bed block, using its own facing rather than the player's yaw. */
    public static boolean setBed(Path mapDir, String key, int bx, int by, int bz, int legacyData) {
        boolean head = (legacyData & 0x8) != 0;
        int dirX = 0, dirZ = 0;
        switch (legacyData & 0x3) {
            case 0: dirZ = 1; break;      // south: head is +z
            case 1: dirX = -1; break;     // west
            case 2: dirZ = -1; break;     // north
            default: dirX = 1; break;     // east
        }
        int fx = head ? bx - dirX : bx;
        int fz = head ? bz - dirZ : bz;
        Point foot = new Point(fx + 0.5, by, fz + 0.5, 0f);
        Point top = new Point(fx + dirX + 0.5, by, fz + dirZ + 0.5, 0f);
        return writePointList(mapDir, key, java.util.Arrays.asList(foot, top));
    }

    /** Same as {@link #setBed(Path, String, int, int, int, int)} from modern block state names. */
    public static boolean setBed(Path mapDir, String key, int bx, int by, int bz, String facing, boolean head) {
        return setBed(mapDir, key, bx, by, bz, legacyBedData(facing, head));
    }

    public static int legacyBedData(String facing, boolean head) {
        int dir = switch (facing == null ? "south" : facing.toLowerCase(Locale.ROOT)) {
            case "west" -> 1;
            case "north" -> 2;
            case "east" -> 3;
            default -> 0;
        };
        return dir | (head ? 8 : 0);
    }

    /** Remove one entry of a multi-point key (a generator). */
    public static boolean removePoint(Path mapDir, String key, int index) {
        if (mapDir == null) return false;
        Path f = mapDir.resolve(MAP_YML);
        if (!Files.isRegularFile(f)) return false;
        Map<String, Object> root = load(f);
        if (root == null) return false;
        Map<String, Object> points = pointsMap(root, false);
        if (points == null) return false;
        Object raw = points.get(key);
        if (!(raw instanceof List<?> list)) return false;
        if (index < 0 || index >= list.size()) return false;
        List<Object> copy = new ArrayList<Object>(list);
        copy.remove(index);
        points.put(key, copy);
        return save(f, root);
    }

    /** Write a scalar setting: build-limit, or a string setting. Bounds are points; see setBounds. */
    public static boolean setScalar(Path mapDir, String key, String value) {
        if (mapDir == null) return false;
        Path f = mapDir.resolve(MAP_YML);
        if (!Files.isRegularFile(f)) return false;
        Map<String, Object> root = load(f);
        if (root == null) return false;
        if (key.equals("build-limit") || key.equals("build-floor")) {
            try { root.put(key, Integer.parseInt(value.trim())); } catch (NumberFormatException e) { return false; }
        } else if (key.startsWith("bounds.")) {
            return false;
        } else {
            root.put(key, value);
        }
        return save(f, root);
    }

    /** Bounds are two corners, stored as bounds.min and bounds.max, not as a points list. */
    public static boolean setBounds(Path mapDir, int x, int y, int z, boolean max) {
        if (mapDir == null) return false;
        Path f = mapDir.resolve(MAP_YML);
        if (!Files.isRegularFile(f)) return false;
        Map<String, Object> root = load(f);
        if (root == null) return false;
        Map<String, Object> bounds = child(root, "bounds");
        Map<String, Object> corner = child(bounds, max ? "max" : "min");
        corner.put("x", x);
        corner.put("y", y);
        corner.put("z", z);
        return save(f, root);
    }

    /** Keys a setup command accepts, for tab completion. */
    public static String[] keys() {
        List<String> out = new ArrayList<String>();
        for (String c : new String[]{"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"}) {
            for (String k : new String[]{"spawn", "bed", "generator", "shop", "upgrades"}) out.add("team." + c + "." + k);
        }
        out.add("waiting.spawn");
        out.add("spectator.spawn");
        return out.toArray(new String[0]);
    }

    public static String describe(Path mapDir, String key) {
        if (mapDir == null) return "no such map";
        Map<String, Object> root = load(mapDir.resolve(MAP_YML));
        if (root == null) return "unreadable";
        Map<String, Object> points = pointsMap(root, false);
        if (points == null || !points.containsKey(key)) return "not set";
        return "set";
    }

    // ------------------------------------------------------------------ reads / tags

    /** Every point set of a map, keyed by point key, in file order. */
    public static Map<String, List<Point>> readPoints(Path mapDir) {
        Map<String, List<Point>> out = new LinkedHashMap<String, List<Point>>();
        if (mapDir == null) return out;
        Map<String, Object> root = load(mapDir.resolve(MAP_YML));
        if (root == null) return out;
        Object pts = root.get("points");
        if (pts instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                List<Point> list = parsePoints(e.getValue());
                if (!list.isEmpty()) out.put(String.valueOf(e.getKey()), list);
            }
        }
        return out;
    }

    /** Tags of a map.yml, lower case, accepting a list or a comma-separated string. */
    public static List<String> readTags(Path mapDir) {
        List<String> out = new ArrayList<String>();
        if (mapDir == null) return out;
        Map<String, Object> root = load(mapDir.resolve(MAP_YML));
        if (root == null) return out;
        Object raw = root.get("tags");
        if (raw instanceof List<?> l) {
            for (Object o : l) addTag(out, String.valueOf(o));
        } else if (raw != null) {
            for (String s : String.valueOf(raw).split(",")) addTag(out, s);
        }
        return out;
    }

    private static void addTag(List<String> out, String raw) {
        String t = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!t.isEmpty() && !out.contains(t)) out.add(t);
    }

    /** Rewrite only the tags line of a map.yml, keeping every other line (and comment) exactly as it is. */
    public static void writeTags(Path dir, List<String> tags) throws IOException {
        Path f = dir.resolve(MAP_YML);
        List<String> lines = new ArrayList<String>();
        if (Files.isRegularFile(f)) lines.addAll(Files.readAllLines(f, StandardCharsets.UTF_8));
        StringBuilder tagLine = new StringBuilder("tags: [");
        for (int i = 0; i < tags.size(); i++) { if (i > 0) tagLine.append(", "); tagLine.append(tags.get(i)); }
        tagLine.append(']');
        boolean replaced = false;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("tags:")) {
                lines.set(i, tagLine.toString());
                // drop the old block-list entries under a dumped "tags:" key
                while (i + 1 < lines.size()) {
                    String next = lines.get(i + 1);
                    if (next.startsWith("- ") || next.startsWith("-") && next.trim().equals("-")
                            || next.startsWith("  - ")) lines.remove(i + 1);
                    else break;
                }
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            int at = lines.size();
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                if (l.startsWith("family:") || l.startsWith("teams:") || l.startsWith("build-limit:")
                        || l.startsWith("build-floor:") || l.startsWith("generator-speed:") || l.startsWith("added:")) at = i + 1;
            }
            lines.add(at, tagLine.toString());
        }
        Files.write(f, lines, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ yaml helpers

    @SuppressWarnings("unchecked")
    private static Map<String, Object> load(Path file) {
        if (file == null || !Files.isRegularFile(file)) return null;
        try {
            Object parsed = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            if (parsed instanceof Map<?, ?> m) {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
                return out;
            }
            return new LinkedHashMap<String, Object>();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean save(Path file, Map<String, Object> root) {
        try {
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            opts.setSplitLines(false);
            Files.writeString(file, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> pointsMap(Map<String, Object> root, boolean create) {
        Object raw = root.get("points");
        if (raw instanceof Map<?, ?> m) {
            Map<String, Object> out = (Map<String, Object>) m;
            if (!(out instanceof LinkedHashMap)) {
                Map<String, Object> conv = new LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> e : m.entrySet()) conv.put(String.valueOf(e.getKey()), e.getValue());
                root.put("points", conv);
                return conv;
            }
            return out;
        }
        if (!create) return null;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        root.put("points", out);
        return out;
    }

    private static Map<String, Object> child(Map<String, Object> parent, String key) {
        Object cur = parent.get(key);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (cur instanceof Map<?, ?> m)
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        parent.put(key, out);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> pointEntries(Map<String, Object> points, String key) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Object raw = points.get(key);
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    Map<String, Object> copy = new LinkedHashMap<String, Object>();
                    for (Map.Entry<?, ?> e : m.entrySet()) copy.put(String.valueOf(e.getKey()), e.getValue());
                    out.add(copy);
                } else if (o instanceof String s) {
                    Point p = parseString(s);
                    if (p != null) out.add(point(p.x(), p.y(), p.z(), p.yaw()));
                }
            }
        } else if (raw instanceof String s) {
            Point p = parseString(s);
            if (p != null) out.add(point(p.x(), p.y(), p.z(), p.yaw()));
        }
        return out;
    }

    private static List<Point> parsePoints(Object value) {
        List<Point> out = new ArrayList<Point>();
        if (value instanceof List<?> list) {
            for (Object o : list) addParsed(out, o);
        } else if (value != null) {
            addParsed(out, value);
        }
        return out;
    }

    private static void addParsed(List<Point> out, Object o) {
        if (o instanceof Map<?, ?> m) {
            Object x = m.get("x"), y = m.get("y"), z = m.get("z");
            if (!(x instanceof Number) || !(y instanceof Number) || !(z instanceof Number)) return;
            Object yawObj = m.get("yaw");
            double yaw = yawObj instanceof Number n ? n.doubleValue() : 0;
            out.add(new Point(((Number) x).doubleValue(), ((Number) y).doubleValue(),
                    ((Number) z).doubleValue(), (float) yaw));
        } else if (o instanceof String s) {
            Point p = parseString(s);
            if (p != null) out.add(p);
        }
    }

    private static Point parseString(String raw) {
        String[] parts = raw.trim().split("[,\\s]+");
        if (parts.length < 3) return null;
        try {
            double x = Double.parseDouble(parts[0]);
            double y = Double.parseDouble(parts[1]);
            double z = Double.parseDouble(parts[2]);
            float yaw = parts.length > 3 ? Float.parseFloat(parts[3]) : 0f;
            return new Point(x, y, z, yaw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static Map<String, Object> point(double x, double y, double z, float yaw) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("x", num(x));
        m.put("y", num(y));
        m.put("z", num(z));
        m.put("yaw", num(Math.round(yaw / 15f) * 15f));
        return m;
    }

    private static Object num(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e9) return (int) d;
        return Math.round(d * 1000.0) / 1000.0;
    }
}
