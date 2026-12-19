package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.util.ArrayList;
import java.util.List;

/**
 * A playable arena built from one map's metadata.
 *
 * <p>The world itself is not here yet - the original maps live in the slime store in a format Minestom cannot read
 * without a converter, and the Anvil copies under run/import have had their block sections stripped. So this builds
 * the smallest thing that is still a real arena: a platform at every team spawn the map declares, at the exact
 * coordinates and yaw from map.yml, so spawns, teams and points are the map's own numbers and only the terrain is
 * synthetic. When the world loader lands, the platforms are replaced by the real blocks and nothing that reads
 * {@link #teamSpawns()} changes.
 */
public final class Arena {

    private final MapInfo map;
    private final InstanceContainer instance;
    private final List<Pos> teamSpawns = new ArrayList<Pos>();

    public Arena(MapInfo map, InstanceContainer instance) {
        this.map = map;
        this.instance = instance;
        build();
    }

    private void build() {
        // one platform per team spawn, at the map's own coordinates
        for (String key : map.points().keySet()) {
            if (!key.startsWith("team.") || !key.endsWith(".spawn")) continue;
            double[] p = map.point(key);
            if (p == null) continue;
            int bx = (int) Math.floor(p[0]), by = (int) Math.floor(p[1]), bz = (int) Math.floor(p[2]);
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++)
                    instance.setBlock(bx + dx, by - 1, bz + dz, Block.STONE);
            teamSpawns.add(new Pos(p[0], p[1], p[2], (float) p[3], 0f));
        }
        // a map with no declared spawns still needs somewhere to stand
        if (teamSpawns.isEmpty()) {
            double[] c = map.point("mid");
            int bx = c == null ? 0 : (int) Math.floor(c[0]);
            int bz = c == null ? 0 : (int) Math.floor(c[2]);
            int by = 64;
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -4; dz <= 4; dz++)
                    instance.setBlock(bx + dx, by - 1, bz + dz, Block.STONE);
            teamSpawns.add(new Pos(bx + 0.5, by, bz + 0.5, 0f, 0f));
        }
    }

    public MapInfo map() { return map; }
    public InstanceContainer instance() { return instance; }

    /** One spawn per team, in the order the map declares them; the first is the fallback for a lone player. */
    public List<Pos> teamSpawns() { return teamSpawns; }

    public Pos defaultSpawn() { return teamSpawns.get(0); }
}
