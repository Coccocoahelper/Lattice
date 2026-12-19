package net.h2020.minestom;

import java.util.List;
import java.util.Map;

/**
 * One map's metadata, read from a {@code maps/<family>/<map>/map.yml}.
 *
 * <p>The port does not invent a new map format. These files are the same ones the Bukkit server reads, so both
 * platforms describe the same maps with the same numbers while the port is in progress and afterwards.
 *
 * <p>Only the fields the port needs so far are carried. Points are kept as an id to the first coordinate, which is
 * what a spawn or an NPC pad uses; a map's team beds and generators have several and that comes later.
 */
public record MapInfo(
        String name,
        String family,
        List<Integer> teams,
        String generatorSpeed,
        int buildLimit,
        int buildFloor,
        Map<String, double[]> points
) {
    /** The first coordinate of a point key, or null. Each entry is {x, y, z, yaw}. */
    public double[] point(String key) {
        return points.get(key);
    }

    /** The Bed Wars team spawn of a colour, e.g. "red" -> team.red.spawn. */
    public double[] teamSpawn(String colour) {
        return points.get("team." + colour + ".spawn");
    }

    public boolean isLobby() {
        return name != null && (name.toLowerCase(java.util.Locale.ROOT).contains(" lobby")
                || name.toLowerCase(java.util.Locale.ROOT).startsWith("lobby"));
    }
}
