package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/**
 * One line per finished drill run, appended to {@code bed-defence-runs.jsonl} in the Lattice data folder. The
 * {@code kind} field separates player runs from bot runs; {@code drill} names beddefence or blockin.
 */
public final class RunLog {

    private static Path override;

    private RunLog() { }

    public static Path path() {
        if (override != null) return override;
        try {
            return LatticeConfig.dataDir().resolve("bed-defence-runs.jsonl");
        } catch (Throwable t) {
            return Path.of("run/plugins/Lattice/bed-defence-runs.jsonl");
        }
    }

    public static void setPathForTest(Path p) { override = p; }

    public static String record(Player p, String drill, int level, long ms, int blocks, int wasted, int cells) {
        if (p == null) return null;
        String kind = Lobby.isBot(p) ? "bot" : "player";
        String line = "{\"t\":" + System.currentTimeMillis()
                + ",\"drill\":\"" + esc(drill == null ? "beddefence" : drill) + "\""
                + ",\"player\":\"" + esc(p.getUsername()) + "\""
                + ",\"kind\":\"" + kind + "\""
                + ",\"level\":" + level
                + ",\"ms\":" + ms
                + ",\"blocks\":" + blocks
                + ",\"wasted\":" + wasted
                + ",\"cells\":" + cells
                + ",\"rate\":" + (ms > 0 ? String.format(Locale.ROOT, "%.2f", blocks * 1000.0 / ms) : "0")
                + "}";
        try {
            Path f = path();
            if (f.getParent() != null) Files.createDirectories(f.getParent());
            Files.writeString(f, line + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable ignored) { }
        return line;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
