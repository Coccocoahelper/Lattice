package net.h2020.api.game;

import net.h2020.api.core.Colors;
import net.minestom.server.item.Material;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Every playable mode on this server, built-ins plus anything registered at runtime. */
public final class GameModes {
    private static final Map<String, GameMode> BY_ID = new LinkedHashMap<>();
    private static final Map<String, Map<String, Object>> MENU = new LinkedHashMap<>();
    private static boolean installed;

    private GameModes() {}

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        for (GameType t : GameType.values()) BY_ID.put(t.id().toLowerCase(Locale.ROOT), t);
    }

    public static synchronized void register(GameMode mode) {
        install();
        if (mode != null && mode.id() != null) BY_ID.put(mode.id().toLowerCase(Locale.ROOT), mode);
    }

    public static synchronized List<GameMode> all() {
        install();
        return new ArrayList<>(BY_ID.values());
    }

    public static synchronized List<GameMode> of(GameFamily family) {
        install();
        List<GameMode> out = new ArrayList<>();
        for (GameMode m : BY_ID.values()) if (m.family() == family) out.add(m);
        out.sort(Comparator.<GameMode>comparingInt(m -> display(m).order).thenComparing(GameMode::id));
        return out;
    }

    @SuppressWarnings("unchecked")
    public static synchronized void loadMenus(File dataFolder) {
        if (dataFolder == null) return;
        File f = new File(dataFolder, "menus.yml");
        if (!f.isFile()) return;
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            Object root = new Yaml().load(r);
            if (!(root instanceof Map)) return;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) root).entrySet()) {
                if (!(e.getValue() instanceof Map)) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                for (Map.Entry<String, Object> p : ((Map<String, Object>) e.getValue()).entrySet())
                    o.put(p.getKey(), p.getValue());
                MENU.put(e.getKey().toLowerCase(Locale.ROOT), o);
            }
        } catch (Throwable ignored) { }
    }

    public static ModeDisplay display(GameMode mode) {
        ModeDisplay d = new ModeDisplay(mode.icon(), mode.iconData(), mode.menuOrder(), mode.menuName(),
                mode.menuSubtitle(), mode.description());
        Map<String, Object> o = MENU.get(mode.id().toLowerCase(Locale.ROOT));
        if (o == null) return d;
        if (o.get("icon") instanceof String) {
            Material m = Material.fromKey("minecraft:" + ((String) o.get("icon")).toLowerCase(Locale.ROOT));
            if (m != null) d.icon = m;
        }
        if (o.get("data") instanceof Number) d.data = ((Number) o.get("data")).shortValue();
        if (o.get("order") instanceof Number) d.order = ((Number) o.get("order")).intValue();
        if (o.get("name") instanceof String) d.name = Colors.translate((String) o.get("name"));
        if (o.get("subtitle") instanceof String) d.subtitle = (String) o.get("subtitle");
        if (o.get("description") instanceof String) d.description = (String) o.get("description");
        if (o.get("lore") instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object line : (List<?>) o.get("lore")) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(line);
            }
            d.description = sb.toString();
        }
        return d;
    }

    public static synchronized GameMode byId(String id) {
        install();
        return id == null ? null : BY_ID.get(id.toLowerCase(Locale.ROOT));
    }

    public static synchronized GameMode first(GameFamily family) {
        List<GameMode> l = of(family);
        return l.isEmpty() ? null : l.get(0);
    }
}
