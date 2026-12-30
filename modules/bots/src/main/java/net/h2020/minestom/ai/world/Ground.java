package net.h2020.minestom.ai.world;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.util.AIMath;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The floor around a body: every cell it can walk to with plain steps, one up or one down, nearest first. */
public final class Ground {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** A cell to stand in and the one it is reached from, null for the first. */
    public record Cell(int x, int y, int z, Cell from) {
        public Location center(Location in) { return new Location(in.getWorld(), x + 0.5, y, z + 0.5); }
    }

    private Ground() {}

    public static List<Cell> around(WorldView wv, Location at, int limit) {
        List<Cell> cells = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int x = at.getBlockX(), y = (int) Math.floor(at.getY() + 0.01), z = at.getBlockZ();
        // a body that hangs over the side stands on one of the cells next to it
        for (int r = 0; r <= 1 && cells.isEmpty(); r++) for (int dx = -r; dx <= r && cells.isEmpty(); dx++)
            for (int dz = -r; dz <= r && cells.isEmpty(); dz++) if (wv.standable(x + dx, y, z + dz)) {
                cells.add(new Cell(x + dx, y, z + dz, null));
                seen.add(AIMath.pack(x + dx, y, z + dz));
            }
        for (int i = 0; i < cells.size() && cells.size() < limit; i++) {
            Cell c = cells.get(i);
            for (int[] s : SIDES) for (int ny = c.y + 1; ny >= c.y - 1; ny--) {
                if (!wv.standable(c.x + s[0], ny, c.z + s[1])) continue;
                if (seen.add(AIMath.pack(c.x + s[0], ny, c.z + s[1]))) cells.add(new Cell(c.x + s[0], ny, c.z + s[1], c));
                break;
            }
        }
        return cells;
    }
}
