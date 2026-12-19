package net.h2020.api.game;

import net.h2020.api.core.Colors;
import net.minestom.server.item.Material;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/** Per-family presentation, defaulted in code and overridable in network.yml under "families". */
public final class Families {
    private static final Map<GameFamily, FamilyProfile> MAP = new EnumMap<>(GameFamily.class);

    static {
        MAP.put(GameFamily.BEDWARS, new FamilyProfile(GameFamily.BEDWARS, "BED WARS", "Play Bed Wars", "BED WARS",
                Material.RED_BED));
        MAP.put(GameFamily.SKYWARS, new FamilyProfile(GameFamily.SKYWARS, "SKYWARS", "Play SkyWars", "SKYWARS",
                Material.ENDER_EYE));
        MAP.put(GameFamily.DUELS, new FamilyProfile(GameFamily.DUELS, "DUELS", "Play Duels", "DUELS",
                Material.IRON_SWORD));
    }

    private Families() {}

    public static FamilyProfile of(GameFamily family) {
        FamilyProfile p = MAP.get(family);
        if (p == null) {
            String n = family.name();
            p = new FamilyProfile(family, n, "Play " + n, n, Material.PAPER);
            MAP.put(family, p);
        }
        return p;
    }

    @SuppressWarnings("unchecked")
    public static void load(File dataFolder) {
        if (dataFolder == null) return;
        File f = new File(dataFolder, "network.yml");
        if (!f.isFile()) return;
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            Object root = new Yaml().load(r);
            if (!(root instanceof Map)) return;
            Object fam = ((Map<String, Object>) root).get("families");
            if (!(fam instanceof Map)) return;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) fam).entrySet()) {
                GameFamily family;
                try { family = GameFamily.valueOf(e.getKey().toUpperCase()); } catch (IllegalArgumentException ex) { continue; }
                if (!(e.getValue() instanceof Map)) continue;
                Map<String, Object> o = (Map<String, Object>) e.getValue();
                FamilyProfile p = of(family);
                if (o.get("display") instanceof String) p.displayName = Colors.translate((String) o.get("display"));
                if (o.get("menu-title") instanceof String) p.menuTitle = Colors.translate((String) o.get("menu-title"));
                if (o.get("sidebar-title") instanceof String) p.sidebarTitle = Colors.translate((String) o.get("sidebar-title"));
                if (o.get("icon") instanceof String) {
                    Material m = Material.fromKey("minecraft:" + ((String) o.get("icon")).toLowerCase());
                    if (m != null) p.icon = m;
                }
            }
        } catch (Throwable ignored) { }
    }
}
