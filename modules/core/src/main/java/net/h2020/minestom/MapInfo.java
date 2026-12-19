package net.h2020.minestom;

import java.util.List;
import java.util.Map;

/**
 * One map's metadata, read from a {@code maps/<family>/<map>/map.yml}.
 *
 * <p>The port does not invent a new map format. These files are the same ones the Bukkit server reads, so both
 * platforms describe the same maps with the same numbers while the port is in progress and afterwards.
 *
 * <p>{@code points} is the first coordinate of each key (what a spawn or a pad uses); {@code allPoints} keeps every
 * coordinate of every key, because some of them are pairs - an island's bounds is a min and a max corner, and a bed is
 * two blocks.
 */
public record MapInfo(
        String name,
        String family,
        List<Integer> teams,
        String generatorSpeed,
        int buildLimit,
        int buildFloor,
        double[] boundsMin,
        double[] boundsMax,
        Map<String, double[]> points,
        Map<String, List<double[]>> allPoints,
        List<String> tags
) {
    /** Every coordinate stored under a key, possibly empty. */
    public List<double[]> pointsOf(String key) {
        List<double[]> l = allPoints == null ? null : allPoints.get(key);
        return l == null ? List.of() : l;
    }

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
