package net.h2020.minestom;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Persisted state for the server management commands: operators, bans, the whitelist and gamerule overrides.
 * Kept in the same small YAML style as profiles.yml so it can be edited by hand and survives a restart.
 */
public final class ManagementState {

    private static final Logger LOG = Logger.getLogger("Lattice");

    private record Ban(String name, String reason) { }

    private static Path file;
    private static final Map<UUID, String> OPS = new ConcurrentHashMap<UUID, String>();
    private static final Map<UUID, Ban> BANNED_IDS = new ConcurrentHashMap<UUID, Ban>();
    private static final Map<String, String> BANNED_NAMES = new ConcurrentHashMap<String, String>();
    private static final Set<String> WHITELIST = ConcurrentHashMap.newKeySet();
    private static volatile boolean whitelistEnabled;
    private static final Map<String, String> GAMERULES = new ConcurrentHashMap<String, String>();

    private ManagementState() { }

    public static synchronized void init(Path path) {
        file = path;
        OPS.clear();
        BANNED_IDS.clear();
        BANNED_NAMES.clear();
        WHITELIST.clear();
        GAMERULES.clear();
        whitelistEnabled = false;
        if (path != null && Files.isRegularFile(path)) {
            Map<?, ?> root = readRoot(path);
            if (root != null) load(root);
        }
    }

    public static Path file() { return file; }

    /** Reset all in-memory state for headless tests; does not write the file. */
    public static synchronized void clearForTest() {
        OPS.clear();
        BANNED_IDS.clear();
        BANNED_NAMES.clear();
        WHITELIST.clear();
        GAMERULES.clear();
        whitelistEnabled = false;
    }

    // ------------------------------------------------------------------ ops

    public static boolean isOp(UUID id) {
        return id != null && OPS.containsKey(id);
    }

    /** Fallback op match by stored username, for clients whose UUID does not match the op entry. */
    public static boolean isOpByName(String name) {
        if (name == null || name.isBlank()) return false;
        String trimmed = name.trim();
        for (String stored : OPS.values())
            if (stored != null && stored.trim().equalsIgnoreCase(trimmed)) return true;
        return false;
    }

    public static void op(UUID id, String name) {
        if (id == null) return;
        OPS.put(id, name == null ? "" : name);
        save();
    }

    public static boolean deop(UUID id, String name) {
        boolean removed = id != null && OPS.remove(id) != null;
        if (name != null) {
            String lower = name.toLowerCase(Locale.ROOT);
            removed |= OPS.entrySet().removeIf(e -> e.getValue() != null
                    && e.getValue().equalsIgnoreCase(lower));
        }
        if (removed) save();
        return removed;
    }

    public static Map<UUID, String> ops() { return new LinkedHashMap<UUID, String>(OPS); }

    // ------------------------------------------------------------------ bans

    private static String cleanName(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT);
        return n.isEmpty() ? null : n;
    }

    public static void ban(UUID id, String name, String reason) {
        String r = reason == null || reason.isBlank() ? "Banned by an operator." : reason;
        String n = name == null ? "" : name.trim();
        if (id != null) BANNED_IDS.put(id, new Ban(n, r));
        String key = cleanName(n);
        if (key != null) BANNED_NAMES.put(key, r);
        save();
    }

    public static boolean isBanned(UUID id, String name) {
        if (id != null && BANNED_IDS.containsKey(id)) return true;
        String key = cleanName(name);
        return key != null && BANNED_NAMES.containsKey(key);
    }

    public static String banReason(UUID id, String name) {
        Ban b = id == null ? null : BANNED_IDS.get(id);
        if (b != null) return b.reason;
        String key = cleanName(name);
        return key == null ? null : BANNED_NAMES.get(key);
    }

    public static boolean pardon(String name, UUID id) {
        boolean removed = false;
        String key = cleanName(name);
        if (key != null) removed |= BANNED_NAMES.remove(key) != null;
        if (id != null) removed |= BANNED_IDS.remove(id) != null;
        if (key != null) {
            for (Map.Entry<UUID, Ban> e : BANNED_IDS.entrySet()) {
                if (e.getValue().name != null && e.getValue().name.equalsIgnoreCase(key)) {
                    BANNED_IDS.remove(e.getKey());
                    removed = true;
                }
            }
        }
        if (removed) save();
        return removed;
    }

    // ------------------------------------------------------------------ whitelist

    public static boolean whitelistEnabled() { return whitelistEnabled; }

    public static void setWhitelistEnabled(boolean enabled) {
        whitelistEnabled = enabled;
        save();
    }

    public static boolean isWhitelisted(String name) {
        String key = cleanName(name);
        return key != null && WHITELIST.contains(key);
    }

    public static void whitelistAdd(String name) {
        String key = cleanName(name);
        if (key == null) return;
        WHITELIST.add(key);
        save();
    }

    public static void whitelistRemove(String name) {
        String key = cleanName(name);
        if (key == null) return;
        WHITELIST.remove(key);
        save();
    }

    public static Set<String> whitelistNames() {
        return new LinkedHashSet<String>(WHITELIST);
    }

    // ------------------------------------------------------------------ gamerules

    public static String gamerule(String key) {
        return key == null ? null : GAMERULES.get(key);
    }

    public static void setGamerule(String key, String value) {
        if (key == null) return;
        if (value == null) GAMERULES.remove(key);
        else GAMERULES.put(key, value);
        save();
    }

    public static Map<String, String> gamerules() {
        return new LinkedHashMap<String, String>(GAMERULES);
    }

    // ------------------------------------------------------------------ yaml

    public static synchronized void save() {
        if (file == null) return;
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        Map<String, Object> ops = new LinkedHashMap<String, Object>();
        for (Map.Entry<UUID, String> e : OPS.entrySet()) ops.put(e.getKey().toString(), e.getValue());
        root.put("ops", ops);

        List<Map<String, Object>> bans = new ArrayList<Map<String, Object>>();
        Set<String> writtenNames = new LinkedHashSet<String>();
        for (Map.Entry<UUID, Ban> e : BANNED_IDS.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("uuid", e.getKey().toString());
            row.put("name", e.getValue().name == null ? "" : e.getValue().name);
            row.put("reason", e.getValue().reason == null ? "" : e.getValue().reason);
            bans.add(row);
            String key = cleanName(e.getValue().name);
            if (key != null) writtenNames.add(key);
        }
        for (Map.Entry<String, String> e : BANNED_NAMES.entrySet()) {
            if (writtenNames.contains(e.getKey())) continue;
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("name", e.getKey());
            row.put("reason", e.getValue() == null ? "" : e.getValue());
            bans.add(row);
        }
        root.put("bans", bans);

        Map<String, Object> wl = new LinkedHashMap<String, Object>();
        wl.put("enabled", whitelistEnabled);
        wl.put("names", new ArrayList<String>(new java.util.TreeSet<String>(WHITELIST)));
        root.put("whitelist", wl);

        Map<String, Object> rules = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, String> e : GAMERULES.entrySet()) rules.put(e.getKey(), e.getValue());
        root.put("gamerules", rules);

        writeRoot(root, file);
    }

    public static synchronized void saveTo(Path target) {
        Path previous = file;
        file = target;
        try { save(); } finally { file = previous; }
    }

    private static void load(Map<?, ?> root) {
        if (root.get("ops") instanceof Map<?, ?> ops) {
            for (Map.Entry<?, ?> e : ops.entrySet()) {
                try {
                    OPS.put(UUID.fromString(String.valueOf(e.getKey())),
                            e.getValue() == null ? "" : String.valueOf(e.getValue()));
                } catch (IllegalArgumentException ignored) { }
            }
        }
        if (root.get("bans") instanceof List<?> bans) {
            for (Object rowObject : bans) {
                if (!(rowObject instanceof Map<?, ?> row)) continue;
                String name = row.get("name") == null ? "" : String.valueOf(row.get("name"));
                String reason = row.get("reason") == null ? "Banned by an operator." : String.valueOf(row.get("reason"));
                String uuidRaw = row.get("uuid") == null ? null : String.valueOf(row.get("uuid"));
                if (uuidRaw != null && !uuidRaw.isBlank()) {
                    try { BANNED_IDS.put(UUID.fromString(uuidRaw), new Ban(name, reason)); }
                    catch (IllegalArgumentException ignored) { }
                }
                String key = cleanName(name);
                if (key != null) BANNED_NAMES.put(key, reason);
            }
        }
        if (root.get("whitelist") instanceof Map<?, ?> wl) {
            Object enabled = wl.get("enabled");
            whitelistEnabled = enabled instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(enabled));
            if (wl.get("names") instanceof List<?> names) {
                for (Object o : names) {
                    String key = cleanName(String.valueOf(o));
                    if (key != null) WHITELIST.add(key);
                }
            }
        }
        if (root.get("gamerules") instanceof Map<?, ?> rules) {
            for (Map.Entry<?, ?> e : rules.entrySet()) {
                String key = cleanName(String.valueOf(e.getKey()));
                if (key != null) GAMERULES.put(key, e.getValue() == null ? "" : String.valueOf(e.getValue()));
            }
        }
    }

    private static Map<?, ?> readRoot(Path path) {
        try {
            if (!Files.isRegularFile(path)) return null;
            Object loaded = new Yaml().load(Files.readString(path, StandardCharsets.UTF_8));
            return loaded instanceof Map<?, ?> m ? m : null;
        } catch (IOException | RuntimeException e) {
            LOG.warning("[management] could not read " + path + ": " + e);
            return null;
        }
    }

    private static void writeRoot(Map<String, Object> root, Path target) {
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(target, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOG.warning("[management] could not save " + target + ": " + e);
        }
    }
}
