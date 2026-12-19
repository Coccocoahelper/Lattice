package net.h2020.minestom;

import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Bed Wars module defaults (Hypixel 2020 values) with optional overrides from the {@code bedwars:} section of
 * {@code config.yml}, mirroring the Bukkit {@code BedwarsSettings}.
 */
public final class BedwarsSettings {

    private static volatile BedwarsSettings current;

    public int minPlayers = 0;
    public int countdown = 20;
    public int fullCountdown = 10;
    public int respawnSeconds = 5;
    public int endSeconds = 10;
    public double timelineScale = 1.0;
    public int islandRadius = 12;
    public boolean sprint;
    /** The fake 2020 scoreboard date from core.date, or today's MM/dd/yy when unset. */
    public String coreDate = "";

    public String dateText() {
        if (coreDate != null && !coreDate.trim().isEmpty() && !coreDate.trim().equalsIgnoreCase("today"))
            return coreDate.trim();
        return new java.text.SimpleDateFormat("MM/dd/yy").format(new java.util.Date());
    }

    public void applySprint(boolean on) { sprint = on; }
    public int efCountdown() { return sprint ? 2 : countdown; }
    public int efFullCountdown() { return sprint ? 1 : fullCountdown; }
    public int efRespawnSeconds() { return sprint ? 1 : respawnSeconds; }
    public int efEndSeconds() { return sprint ? 2 : endSeconds; }
    public double efTimelineScale() { return sprint ? 0.08 : timelineScale; }

    /** The loaded settings, read once from the server config (main matches the Bukkit loader). */
    public static BedwarsSettings get() {
        BedwarsSettings s = current;
        if (s == null) {
            s = load();
            current = s;
        }
        return s;
    }

    /** Re-read the config file (used by the admin reload hook). */
    public static void reload() {
        current = load();
    }

    private static BedwarsSettings load() {
        BedwarsSettings s = new BedwarsSettings();
        Path config = Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
        if (!Files.isRegularFile(config)) return s;
        try {
            Object root = new Yaml().load(Files.newBufferedReader(config));
            if (!(root instanceof Map<?, ?> m)) return s;
            if (m.get("core") instanceof Map<?, ?> core && core.get("date") != null)
                s.coreDate = String.valueOf(core.get("date"));
            if (!(m.get("bedwars") instanceof Map<?, ?> c)) return s;
            s.minPlayers = Math.max(0, intVal(c.get("min-players"), s.minPlayers));
            s.countdown = Math.max(1, intVal(c.get("countdown"), s.countdown));
            s.fullCountdown = Math.max(1, intVal(c.get("full-countdown"), s.fullCountdown));
            s.respawnSeconds = Math.max(1, intVal(c.get("respawn-seconds"), s.respawnSeconds));
            s.endSeconds = Math.max(3, intVal(c.get("end-seconds"), s.endSeconds));
            s.timelineScale = Math.max(0.01, doubleVal(c.get("timeline-scale"), s.timelineScale));
            s.islandRadius = Math.max(4, intVal(c.get("island-radius"), s.islandRadius));
        } catch (Exception ignored) {
            // a broken config must not stop games; defaults stand
        }
        return s;
    }

    private static int intVal(Object v, int def) {
        return v instanceof Number n ? n.intValue() : def;
    }

    private static double doubleVal(Object v, double def) {
        return v instanceof Number n ? n.doubleValue() : def;
    }
}
