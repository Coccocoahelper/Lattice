package net.h2020.minestom;

import net.h2020.minestom.ai.combat.CombatTuning;
import net.h2020.minestom.ai.motor.BridgeTuning;
import net.h2020.minestom.ai.perception.LagView;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

/** The bots module's own settings (config.yml "bots" section), mirroring main's BotSettings. */
public final class BotSettings {
    public static final double DEFAULT_SKILL = -1.0;
    private static final Logger LOG = Logger.getLogger("Lattice");

    private Path file;
    public double averageSkill = DEFAULT_SKILL;
    public boolean perceivedLatency = true;
    public boolean blockPlay = true;
    public boolean fireballPlay = true;
    public boolean bedRaid = true;
    public boolean diagonalStance = false;

    public BotSettings() {
        this(Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml")));
    }

    public BotSettings(Path file) {
        this.file = file;
        load();
    }

    public Path file() { return file; }

    public void setFile(Path file) {
        this.file = file;
        load();
    }

    @SuppressWarnings("unchecked")
    public void load() {
        Map<String, Object> root = readRoot();
        Object botsObj = root == null ? null : root.get("bots");
        if (!(botsObj instanceof Map<?, ?>)) { apply(); return; }
        Map<?, ?> c = (Map<?, ?>) botsObj;
        averageSkill = clamp(doubleVal(c.get("average-skill"), DEFAULT_SKILL));
        perceivedLatency = boolVal(c.get("perceived-latency"), true);
        blockPlay = boolVal(c.get("combat-block-play"), true);
        fireballPlay = boolVal(c.get("fireball-play"), true);
        bedRaid = boolVal(c.get("bed-raid"), true);
        diagonalStance = boolVal(c.get("diagonal-stance"), false);
        apply();
    }

    @SuppressWarnings("unchecked")
    public void save() {
        if (file == null) return;
        Map<String, Object> root = readRoot();
        if (root == null) root = new LinkedHashMap<String, Object>();
        Map<String, Object> bots = new LinkedHashMap<String, Object>();
        bots.put("average-skill", round(averageSkill));
        bots.put("perceived-latency", perceivedLatency);
        bots.put("combat-block-play", blockPlay);
        bots.put("fireball-play", fireballPlay);
        bots.put("bed-raid", bedRaid);
        bots.put("diagonal-stance", diagonalStance);
        root.put("bots", bots);
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(file, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOG.warning("[bots] could not save settings to " + file + ": " + e);
        }
    }

    /** Push the switches into the behaviour classes, the same fields main's settings drive. */
    public void apply() {
        LagView.enabled = perceivedLatency;
        CombatTuning.blockPlay = blockPlay;
        CombatTuning.fireballPlay = fireballPlay;
        CombatTuning.bedRaid = bedRaid;
        BridgeTuning.diagonalStance = diagonalStance;
    }

    public void reset() {
        averageSkill = DEFAULT_SKILL;
        perceivedLatency = true;
        blockPlay = true;
        fireballPlay = true;
        bedRaid = true;
        diagonalStance = false;
        save();
        apply();
    }

    public String skillLabel() {
        if (averageSkill < 0) return "2020 lobby mix";
        if (averageSkill < 0.25) return "beginners";
        if (averageSkill < 0.45) return "below average";
        if (averageSkill < 0.62) return "average";
        if (averageSkill < 0.8) return "good";
        return "sweats";
    }

    private Map<String, Object> readRoot() {
        try {
            if (file == null || !Files.isRegularFile(file)) return null;
            Object root = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            if (!(root instanceof Map<?, ?> m)) return null;
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        } catch (IOException | RuntimeException e) {
            LOG.warning("[bots] could not read settings from " + file + ": " + e);
            return null;
        }
    }

    private static double clamp(double v) {
        if (v < 0) return DEFAULT_SKILL;
        return Math.max(0.05, Math.min(0.97, v));
    }

    private static double round(double v) { return v < 0 ? -1 : Math.round(v * 100.0) / 100.0; }
    private static double doubleVal(Object v, double def) { return v instanceof Number n ? n.doubleValue() : def; }
    private static boolean boolVal(Object v, boolean def) {
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        return def;
    }
}
