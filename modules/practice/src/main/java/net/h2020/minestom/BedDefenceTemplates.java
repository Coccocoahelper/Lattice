package net.h2020.minestom;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Custom Bed Defence templates stored in practice-beddefence-templates.yml (main's BedDefenceTemplates). */
public final class BedDefenceTemplates {

    private static final Map<String, List<String>> TEMPLATES = new LinkedHashMap<String, List<String>>();
    private static String active;
    private static boolean loaded;

    private BedDefenceTemplates() { }

    public static synchronized void load() {
        loaded = true;
        TEMPLATES.clear();
        active = null;
        Path f = path();
        if (f == null || !Files.isRegularFile(f)) return;
        try {
            Object rootObj = new Yaml().load(Files.readString(f, StandardCharsets.UTF_8));
            if (!(rootObj instanceof Map<?, ?> root)) return;
            Object act = root.get("active");
            if (act != null) active = String.valueOf(act).toLowerCase(Locale.ROOT);
            Object t = root.get("templates");
            if (t instanceof Map<?, ?> tm) {
                for (Map.Entry<?, ?> e : tm.entrySet()) {
                    if (!(e.getValue() instanceof List<?> list)) continue;
                    List<String> cells = new ArrayList<String>();
                    for (Object o : list) if (o != null) cells.add(String.valueOf(o));
                    TEMPLATES.put(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), cells);
                }
            }
        } catch (Throwable ignored) { }
    }

    private static void ensure() { if (!loaded) load(); }

    public static Path path() {
        try {
            return LatticeConfig.dataDir().resolve("practice-beddefence-templates.yml");
        } catch (Throwable t) {
            return Path.of("run/plugins/Lattice/practice-beddefence-templates.yml");
        }
    }

    public static synchronized boolean save() {
        Path f = path();
        try {
            if (f.getParent() != null) Files.createDirectories(f.getParent());
            Map<String, Object> root = new LinkedHashMap<String, Object>();
            if (active != null) root.put("active", active);
            Map<String, Object> ts = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, List<String>> e : TEMPLATES.entrySet())
                ts.put(e.getKey(), new ArrayList<String>(e.getValue()));
            root.put("templates", ts);
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(f, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static synchronized int count() { ensure(); return TEMPLATES.size(); }
    public static synchronized List<String> ids() { ensure(); return new ArrayList<String>(TEMPLATES.keySet()); }
    public static synchronized boolean has(String id) {
        ensure();
        return id != null && TEMPLATES.containsKey(id.toLowerCase(Locale.ROOT));
    }
    public static synchronized List<String> cells(String id) {
        ensure();
        if (id == null) return null;
        List<String> c = TEMPLATES.get(id.toLowerCase(Locale.ROOT));
        return c == null ? null : new ArrayList<String>(c);
    }
    public static synchronized List<String> activeCells() {
        ensure();
        if (active == null) return null;
        List<String> c = TEMPLATES.get(active);
        return c == null ? null : new ArrayList<String>(c);
    }
    public static synchronized String activeId() { ensure(); return active; }
    public static synchronized void active(String id) {
        ensure();
        active = id == null ? null : id.toLowerCase(Locale.ROOT);
    }
    public static synchronized void put(String id, List<String> cells) {
        ensure();
        if (id == null) return;
        TEMPLATES.put(id.toLowerCase(Locale.ROOT), new ArrayList<String>(cells));
    }
    public static synchronized boolean remove(String id) {
        ensure();
        if (id == null) return false;
        boolean had = TEMPLATES.remove(id.toLowerCase(Locale.ROOT)) != null;
        if (had && active != null && active.equalsIgnoreCase(id)) active = null;
        return had;
    }
    public static synchronized void clearForTest() { loaded = true; TEMPLATES.clear(); active = null; }

    /** Encode a placed block as a template cell material token. */
    public static String encodeMaterial(String blockName) {
        String n = blockName == null ? "" : blockName.toLowerCase(Locale.ROOT);
        if (n.startsWith("minecraft:")) n = n.substring("minecraft:".length());
        if (n.equals("red_wool") || n.equals("wool")) return "WOOL";
        if (n.equals("oak_planks") || n.equals("wood")) return "WOOD";
        if (n.equals("end_stone")) return "ENDER_STONE";
        return n.toUpperCase(Locale.ROOT);
    }
}
