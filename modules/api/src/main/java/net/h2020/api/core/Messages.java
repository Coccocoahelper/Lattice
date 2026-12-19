package net.h2020.api.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.command.CommandSender;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.logging.Logger;

/**
 * Every message the modules send, in one editable file.
 *
 * <p>Port of the Bukkit helper: reads the same nested {@code messages.yml} and addresses keys by dotted path
 * ({@code replay.finished}). Placeholders are {@code {name}} and colour codes use {@code &}.
 */
public final class Messages {

    private static final Logger LOG = Logger.getLogger("Lattice");
    private static Map<String, Object> file = new LinkedHashMap<>();
    private static Map<String, Object> defaults = new LinkedHashMap<>();
    private static File target;
    private static final Set<String> warned = new HashSet<>();

    private Messages() { }

    /** Load the message file. Call once at module install. */
    public static void load(File where) {
        if (where == null) return;
        target = where;
        if (where.isFile()) {
            Map<String, Object> parsed = readFile(where);
            if (parsed != null) file = parsed;
        }
        if (defaults.isEmpty()) defaults = file;
    }

    /** Load defaults from a bundled file without overriding operator edits. */
    public static void load(File where, File defaultsFile) {
        load(where);
        if (defaultsFile != null && defaultsFile.isFile()) {
            Map<String, Object> d = readFile(defaultsFile);
            if (d != null) {
                Map<String, Object> merged = new LinkedHashMap<>(d);
                merged.putAll(file);
                defaults = d;
                file = merged;
            }
        }
    }

    private static Map<String, Object> readFile(File f) {
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            Object root = new Yaml().load(r);
            Map<String, Object> out = new LinkedHashMap<>();
            if (root instanceof Map) flatten("", (Map<?, ?>) root, out);
            return out;
        } catch (Throwable t) {
            LOG.warning("[messages] could not read " + f.getName() + ": " + t);
            return null;
        }
    }

    private static void flatten(String prefix, Map<?, ?> map, Map<String, Object> out) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "." + e.getKey();
            Object v = e.getValue();
            if (v instanceof Map) flatten(key, (Map<?, ?>) v, out);
            else out.put(key, v);
        }
    }

    public static void reload(File where) { load(where); }

    public static boolean has(String key) {
        return file.containsKey(key) || defaults.containsKey(key);
    }

    /** The message, colours translated and placeholders filled. Pairs of (name, value) follow the key. */
    public static String get(String key, Object... placeholders) {
        Object raw = file.containsKey(key) ? file.get(key) : defaults.get(key);
        if (raw == null) {
            if (warned.add(key)) LOG.warning("[messages] missing key: " + key);
            return "\u00a7c<missing: " + key + ">";
        }
        return Colors.translate(fill(String.valueOf(raw), placeholders));
    }

    /** The text without colour translation, for a component that sets its own colour. */
    public static String raw(String key, Object... placeholders) {
        Object v = file.containsKey(key) ? file.get(key) : defaults.get(key);
        if (v == null) { get(key); return "<missing: " + key + ">"; }
        return fill(String.valueOf(v), placeholders);
    }

    public static String get(String key) { return get(key, new Object[0]); }

    public static void send(CommandSender to, String key, Object... placeholders) {
        if (to != null) to.sendMessage(legacy(get(key, placeholders)));
    }

    public static Component component(String legacy) {
        return LegacyComponentSerializer.legacySection().deserialize(legacy == null ? "" : legacy);
    }

    private static Component legacy(String s) { return component(s); }

    /** Every default key, for a {@code /messages list} style dump or a test. */
    public static Map<String, String> defaults() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : defaults.entrySet()) out.put(e.getKey(), String.valueOf(e.getValue()));
        return out;
    }

    /** A list-valued key, for messages that are several lines. */
    public static List<String> lines(String key, Object... placeholders) {
        Object raw = file.containsKey(key) ? file.get(key) : defaults.get(key);
        List<String> out = new ArrayList<>();
        if (raw == null) { out.add(get(key, placeholders)); return out; }
        if (raw instanceof List) {
            for (Object line : (List<?>) raw) out.add(Colors.translate(fill(String.valueOf(line), placeholders)));
        } else {
            out.add(Colors.translate(fill(String.valueOf(raw), placeholders)));
        }
        return out;
    }

    private static String fill(String s, Object... placeholders) {
        if (s == null) return "";
        if (placeholders != null) {
            for (int i = 0; i + 1 < placeholders.length; i += 2) {
                if (placeholders[i] == null) continue;
                String name = String.valueOf(placeholders[i]);
                String value = placeholders[i + 1] == null ? "" : String.valueOf(placeholders[i + 1]);
                s = s.replace("{" + name + "}", value);
            }
        }
        return s;
    }

    /** Where the file lives. */
    public static String path() {
        return target == null ? "messages.yml" : target.getPath();
    }
}
