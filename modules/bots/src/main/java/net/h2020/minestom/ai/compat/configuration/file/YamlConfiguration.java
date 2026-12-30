package net.h2020.minestom.ai.compat.configuration.file;

import net.h2020.minestom.ai.compat.configuration.ConfigurationSection;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Flat dotted-key YAML config backed by SnakeYAML. */
public class YamlConfiguration implements ConfigurationSection {

    private final Map<String, Object> values = new LinkedHashMap<>();

    public YamlConfiguration() {}

    public static YamlConfiguration loadConfiguration(File f) {
        YamlConfiguration c = new YamlConfiguration();
        try {
            if (f != null && f.isFile()) {
                Yaml y = new Yaml();
                // closed again: Windows does not delete a file that is still open
                try (InputStreamReader in = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                    if (y.load(in) instanceof Map<?, ?> m) flatten("", m, c.values);
                }
            }
        } catch (Throwable ignored) { }
        return c;
    }

    public void load(File f) { values.clear(); values.putAll(loadConfiguration(f).values); }

    private static void flatten(String prefix, Map<?, ?> map, Map<String, Object> out) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String k = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "." + e.getKey();
            if (e.getValue() instanceof Map) flatten(k, (Map<?, ?>) e.getValue(), out);
            else out.put(k, e.getValue());
        }
    }

    @Override public String getString(String path, String def) { Object v = values.get(path); return v == null ? def : String.valueOf(v); }
    @Override public String getString(String path) { return getString(path, null); }
    @Override public int getInt(String path, int def) { Object v = values.get(path); return v instanceof Number ? ((Number) v).intValue() : def; }
    @Override public int getInt(String path) { return getInt(path, 0); }
    @Override public long getLong(String path, long def) { Object v = values.get(path); return v instanceof Number ? ((Number) v).longValue() : def; }
    @Override public long getLong(String path) { return getLong(path, 0L); }
    @Override public double getDouble(String path, double def) { Object v = values.get(path); return v instanceof Number ? ((Number) v).doubleValue() : def; }
    @Override public double getDouble(String path) { return getDouble(path, 0.0); }
    @Override public boolean getBoolean(String path, boolean def) { Object v = values.get(path); return v instanceof Boolean ? (Boolean) v : def; }
    @Override public boolean getBoolean(String path) { return getBoolean(path, false); }

    @Override public List<Double> getDoubleList(String path) {
        Object v = values.get(path);
        List<Double> out = new ArrayList<>();
        if (v instanceof List) for (Object o : (List<?>) v) if (o instanceof Number) out.add(((Number) o).doubleValue());
        return out;
    }

    @Override public List<String> getStringList(String path) {
        Object v = values.get(path);
        List<String> out = new ArrayList<>();
        if (v instanceof List) for (Object o : (List<?>) v) out.add(String.valueOf(o));
        return out;
    }

    @Override public ConfigurationSection getConfigurationSection(String path) {
        String pre = path + ".";
        boolean any = false;
        for (String k : values.keySet()) if (k.startsWith(pre)) { any = true; break; }
        if (!any) return null;
        final YamlConfiguration sub = new YamlConfiguration();
        for (Map.Entry<String, Object> e : values.entrySet()) {
            if (e.getKey().startsWith(pre)) sub.values.put(e.getKey().substring(pre.length()), e.getValue());
        }
        return sub;
    }

    @Override public Set<String> getKeys(boolean deep) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (deep) out.addAll(values.keySet());
        else for (String k : values.keySet()) out.add(k.contains(".") ? k.substring(0, k.indexOf('.')) : k);
        return out;
    }

    @Override public boolean contains(String path) { return values.containsKey(path) || getConfigurationSection(path) != null; }

    @Override public boolean isConfigurationSection(String path) {
        for (String k : values.keySet()) if (k.startsWith(path + ".")) return true;
        return false;
    }

    @Override public Object get(String path) { return values.get(path); }

    @Override public void set(String path, Object value) {
        if (value == null) values.remove(path); else values.put(path, value);
    }

    public void save(File f) throws java.io.IOException {
        if (f == null) return;
        if (f.getParentFile() != null && !f.getParentFile().isDirectory()) f.getParentFile().mkdirs();
        try (FileWriter w = new FileWriter(f)) { w.write(saveToString()); }
    }

    public String saveToString() {
        Map<String, Object> nested = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : values.entrySet()) putNested(nested, e.getKey().split("\\."), 0, e.getValue());
        return new Yaml().dump(nested);
    }

    @SuppressWarnings("unchecked")
    private static void putNested(Map<String, Object> map, String[] parts, int i, Object value) {
        if (i == parts.length - 1) { map.put(parts[i], value); return; }
        Object sub = map.get(parts[i]);
        if (!(sub instanceof Map)) { sub = new LinkedHashMap<String, Object>(); map.put(parts[i], sub); }
        putNested((Map<String, Object>) sub, parts, i + 1, value);
    }
}
