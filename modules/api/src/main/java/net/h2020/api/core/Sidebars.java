package net.h2020.api.core;

import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** Loads the configurable sidebars from {@code sidebar.yml}. PlaceholderAPI is not ported (returns text unchanged). */
public final class Sidebars {
    public static final String FILE = "sidebar.yml";
    private static final Logger LOG = Logger.getLogger("Lattice");

    private static File file;
    private static final Map<String, SidebarTemplate> BOARDS = new LinkedHashMap<String, SidebarTemplate>();
    private static final Set<String> ALL = new LinkedHashSet<String>();

    private Sidebars() {}

    public static synchronized void init(File dir) {
        if (dir == null) return;
        file = new File(dir, FILE);
        reload();
    }

    /** Re-reads the file from disk. A missing/invalid file simply leaves no boards behind. */
    @SuppressWarnings("unchecked")
    public static synchronized void reload() {
        BOARDS.clear();
        ALL.clear();
        if (file == null || !file.isFile()) return;
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            Object root = new Yaml().load(r);
            if (!(root instanceof Map)) return;
            Object boardsObj = ((Map<String, Object>) root).get("boards");
            if (!(boardsObj instanceof Map)) return;
            Map<String, Object> boards = (Map<String, Object>) boardsObj;
            for (String name : boards.keySet()) {
                ALL.add(name);
                Object boardObj = boards.get(name);
                if (!(boardObj instanceof Map)) continue;
                Map<String, Object> board = (Map<String, Object>) boardObj;
                Object enabled = board.get("enabled");
                if (enabled instanceof Boolean && !(Boolean) enabled) continue;
                String title = board.get("title") == null ? "" : String.valueOf(board.get("title"));
                List<SidebarTemplate.Line> lines = new ArrayList<SidebarTemplate.Line>();
                Object raw = board.get("lines");
                if (raw instanceof List) {
                    for (Object entry : (List<?>) raw) {
                        if (entry instanceof String) {
                            lines.add(new SidebarTemplate.Line((String) entry, Collections.<String>emptySet()));
                        } else if (entry instanceof Map) {
                            Map<?, ?> map = (Map<?, ?>) entry;
                            Object text = map.get("text");
                            Set<String> when = new LinkedHashSet<String>();
                            Object condition = map.get("when");
                            if (condition != null) {
                                for (String part : String.valueOf(condition).split(",")) {
                                    String flag = part.trim();
                                    if (!flag.isEmpty()) when.add(flag);
                                }
                            }
                            lines.add(new SidebarTemplate.Line(text == null ? "" : String.valueOf(text), when));
                        }
                    }
                }
                BOARDS.put(name, new SidebarTemplate(name, title, lines));
            }
        } catch (Throwable t) {
            LOG.warning("[sidebar.yml] " + t);
        }
    }

    public static synchronized SidebarTemplate get(String name) {
        return name == null ? null : BOARDS.get(name);
    }

    public static synchronized Set<String> names() {
        return new LinkedHashSet<String>(ALL);
    }

    /** Placeholder bridge: no PlaceholderAPI on Minestom, so the input is returned unchanged. */
    public static String apply(String text) { return text; }

    public static boolean placeholderApi() { return false; }
}
