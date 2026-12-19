package net.h2020.api.game;

import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/** What a family's matches allow, as data. */
public final class GameRules {
    public boolean build = true;
    public boolean breakBlocks = true;
    public boolean pvp = true;
    public boolean hunger = true;
    public boolean fallDamage = true;
    public int respawnSeconds = 5;
    public String winCondition = "last-standing";

    private static final Map<GameFamily, GameRules> MAP = new EnumMap<>(GameFamily.class);

    public static GameRules of(GameFamily family) {
        GameRules r = MAP.get(family);
        if (r == null) { r = new GameRules(); MAP.put(family, r); }
        return r;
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
                Object rulesObj = ((Map<String, Object>) e.getValue()).get("rules");
                if (!(rulesObj instanceof Map)) continue;
                Map<String, Object> rules = (Map<String, Object>) rulesObj;
                GameRules gr = of(family);
                if (rules.get("build") instanceof Boolean) gr.build = (Boolean) rules.get("build");
                if (rules.get("break-blocks") instanceof Boolean) gr.breakBlocks = (Boolean) rules.get("break-blocks");
                if (rules.get("pvp") instanceof Boolean) gr.pvp = (Boolean) rules.get("pvp");
                if (rules.get("hunger") instanceof Boolean) gr.hunger = (Boolean) rules.get("hunger");
                if (rules.get("fall-damage") instanceof Boolean) gr.fallDamage = (Boolean) rules.get("fall-damage");
                if (rules.get("respawn-seconds") instanceof Number) gr.respawnSeconds = ((Number) rules.get("respawn-seconds")).intValue();
                if (rules.get("win-condition") instanceof String) gr.winCondition = (String) rules.get("win-condition");
            }
        } catch (Throwable ignored) { }
    }
}
