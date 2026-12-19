package net.h2020.api.stats;

import net.minestom.server.MinecraftServer;
import net.minestom.server.timer.TaskSchedule;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

/**
 * Always-on, cheap PvP telemetry for bots (/bot pvp stats): counters are kept per feature set (v1/v2).
 * Port of the Bukkit helper: the persisted YAML keeps the same keys, loaded via SnakeYAML.
 */
public final class CombatStats {
    public static volatile boolean v2 = true;
    public static volatile boolean debug = false;

    private static final Logger LOG = Logger.getLogger("Lattice");

    public static void log(String s) { if (debug) LOG.info("[pvpdebug] " + s); }

    private static final Map<String, double[]> C = new TreeMap<>();
    private static final long[] combatTicks = new long[2], gameTicks = new long[2];
    private static long since = System.currentTimeMillis();
    private static String mode = "v2";
    private static java.io.File file;

    private CombatStats() {}

    public static String mode() { return mode; }

    public static void setMode(String m) {
        mode = m;
        if (m.equals("v1")) v2 = false;
        else if (m.equals("v2")) v2 = true;
        else abTick();
    }

    private static void abTick() {
        if (mode.equals("ab")) v2 = (System.currentTimeMillis() / 120000L) % 2 == 0;
    }

    /** Load the saved counters/mode and keep saving them once a minute. */
    @SuppressWarnings("unchecked")
    public static void install(java.io.File dataFolder) {
        if (dataFolder == null) return;
        file = new java.io.File(dataFolder, "pvp-stats.yml");
        if (file.exists()) {
            try (InputStreamReader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                Object root = new Yaml().load(r);
                if (root instanceof Map) {
                    Map<String, Object> y = (Map<String, Object>) root;
                    setMode(String.valueOf(y.getOrDefault("mode", "v2")));
                    if (y.get("since") instanceof Number n) since = n.longValue();
                    for (int s = 0; s < 2; s++) {
                        if (y.get("game." + s) instanceof Number n) gameTicks[s] = n.longValue();
                        if (y.get("combat." + s) instanceof Number n) combatTicks[s] = n.longValue();
                    }
                    Object c = y.get("c");
                    if (c instanceof Map) {
                        for (Map.Entry<String, Object> e : ((Map<String, Object>) c).entrySet()) {
                            if (e.getValue() instanceof List) {
                                List<?> l = (List<?>) e.getValue();
                                if (l.size() == 2 && l.get(0) instanceof Number a && l.get(1) instanceof Number b)
                                    C.put(e.getKey().replace('~', '.'), new double[]{a.doubleValue(), b.doubleValue()});
                            }
                        }
                    }
                }
            } catch (Throwable t) { LOG.warning("[pvp] stats load: " + t); }
        }
        try {
            MinecraftServer.getSchedulerManager().buildTask(CombatStats::save)
                    .repeat(TaskSchedule.tick(1200)).schedule();
        } catch (Throwable ignored) { }
    }

    public static void save() {
        if (file == null) return;
        if (mode.equals("v2") && C.isEmpty()) { if (file.exists()) file.delete(); return; }
        try {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("mode", mode);
            y.put("since", since);
            for (int s = 0; s < 2; s++) { y.put("game." + s, gameTicks[s]); y.put("combat." + s, combatTicks[s]); }
            Map<String, Object> c = new LinkedHashMap<>();
            for (Map.Entry<String, double[]> e : C.entrySet())
                c.put(e.getKey().replace('.', '~'), Arrays.asList(e.getValue()[0], e.getValue()[1]));
            y.put("c", c);
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            String text = new Yaml().dump(y);
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {}
    }

    private static int seg() { return v2 ? 1 : 0; }

    public static void inc(String key) { add(key, 1); }

    public static double total(String key) {
        double[] v = C.get(key);
        return v == null ? 0 : v[0] + v[1];
    }

    public static List<String> dump() {
        List<String> out = new ArrayList<>();
        out.add("\u00a78=== counters");
        for (Map.Entry<String, double[]> e : C.entrySet()) {
            double v = e.getValue()[0] + e.getValue()[1];
            if (v != 0) out.add("\u00a77" + e.getKey() + "\u00a7f=" + (long) v);
        }
        return out;
    }

    public static void add(String key, double n) {
        double[] v = C.get(key);
        if (v == null) C.put(key, v = new double[2]);
        v[seg()] += n;
    }

    public static void tick(boolean engaged) {
        gameTicks[seg()]++;
        if (engaged) combatTicks[seg()]++;
    }

    public static void reset() {
        C.clear();
        combatTicks[0] = combatTicks[1] = gameTicks[0] = gameTicks[1] = 0;
        since = System.currentTimeMillis();
        if (file != null && file.exists()) file.delete();
        save();
    }

    private static double get(String k, int s) { double[] v = C.get(k); return v == null ? 0 : v[s]; }

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        out.add(String.format("\u00a76[pvp] \u00a7e%s\u00a77 active (mode %s); %.1f min sampled",
                v2 ? "v2" : "v1", mode, (System.currentTimeMillis() - since) / 60000.0));
        for (int s = 0; s < 2; s++) {
            double cm = combatTicks[s] / 1200.0, gm = gameTicks[s] / 1200.0;
            if (gm <= 0) continue;
            out.add(String.format("\u00a7e%s\u00a77: %.1f bot-min in games, %.1f bot-min fighting",
                    s == 0 ? "v1" : "v2", gm, cm));
            StringBuilder use = new StringBuilder();
            for (Map.Entry<String, double[]> e : C.entrySet()) {
                String k = e.getKey();
                double v = e.getValue()[s];
                if (v == 0 || k.startsWith("flag.") || k.startsWith("kb.") || k.startsWith("clutch.") || k.startsWith("fall.")) continue;
                use.append(String.format(" %s=%.0f(%.2f/m)", k, v, cm > 0 ? v / cm : 0));
            }
            if (use.length() > 0) out.add("\u00a77 use/fight-min:" + use);
            StringBuilder cl = new StringBuilder();
            for (String t : new String[]{"block", "water", "pearl"}) {
                double a = get("clutch." + t + ".try", s), ok = get("clutch." + t + ".ok", s);
                if (a > 0) cl.append(String.format(" %s %d/%d (%.0f%%)", t, (int) ok, (int) a, 100 * ok / a));
            }
            double falls = get("fall.void", s), saved = get("fall.saved", s), died = get("fall.died", s);
            out.add(String.format("\u00a77 void falls %d (%d after a knock): saved %d, died %d%s; clutch blocks placed %d",
                    (int) falls, (int) get("fall.void.knocked", s), (int) saved, (int) died,
                    cl.length() > 0 ? " | clutch" + cl : "", (int) get("clutch.block.place", s)));
            double n = get("kb.n", s), sum = get("kb.sum", s), jn = get("kb.jr.n", s), js = get("kb.jr.sum", s);
            if (n > 0) out.add(String.format("\u00a77 KB taken: %.2f blocks/hit over %d hits%s", sum / n, (int) n,
                    jn > 0 ? String.format(" (jump-reset %.2f over %d, others %.2f)", js / jn, (int) jn,
                            n - jn > 0 ? (sum - js) / (n - jn) : 0) : ""));
        }
        return out;
    }
}
