package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A playable arena: the map's real blocks when a slime capture exists, otherwise a platform at every team spawn.
 *
 * <p>The worlds were captured from 1.8.9 and live in the slime store as {@code .swofty} files. {@link SlimeReader}
 * reads that format and {@link SlimeWorldBuilder} places it, so with a slime root set the arena is the actual map -
 * terrain, islands, beds, everything the capture holds. A map with no capture falls back to the synthetic platforms
 * used before the loader existed, at the map's own spawn coordinates, so it is still walkable.
 */
public final class Arena {

    private final MapInfo map;
    private final InstanceContainer instance;
    private final List<Pos> teamSpawns = new ArrayList<Pos>();
    private final boolean realWorld;
    private final String loadReport;

    public Arena(MapInfo map, InstanceContainer instance) { this(map, instance, null); }

    public Arena(MapInfo map, InstanceContainer instance, Path slimeRoot) {
        this.map = map;
        this.instance = instance;
        String report = "synthetic platforms";
        boolean loaded = false;
        if (slimeRoot != null) {
            Path file = SlimeWorldBuilder.slimeFile(slimeRoot, map.family(), map.name());
            if (file != null) {
                try {
                    int unmappedBefore = LegacyBlocks.unknown;
                    List<SlimeReader.Section> sections = SlimeReader.read(file);
                    SlimeWorldBuilder.Stats st = SlimeWorldBuilder.place(instance, sections);
                    int unmapped = LegacyBlocks.unknown - unmappedBefore;
                    report = "slime " + sections.size() + " sections, " + st.blocks() + " blocks"
                            + (st.unknownNames() > 0 ? ", " + st.unknownNames() + " unknown names" : "")
                            + (unmapped > 0 ? ", " + unmapped + " unmapped legacy ids" : "");
                    loaded = true;
                } catch (Exception e) {
                    report = "slime load failed (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")";
                }
            } else {
                report = "no slime capture";
            }
        }
        this.realWorld = loaded;
        this.loadReport = report;
        collectSpawns();
        if (!loaded) syntheticPlatforms();
    }

    /** Team spawn positions, always from map.yml - the capture does not need to agree for these to be right. */
    private void collectSpawns() {
        for (String key : map.points().keySet()) {
            if (!key.startsWith("team.") || !key.endsWith(".spawn")) continue;
            double[] p = map.point(key);
            if (p == null) continue;
            teamSpawns.add(new Pos(p[0], p[1], p[2], (float) p[3], 0f));
        }
        if (teamSpawns.isEmpty()) {
            double[] c = map.point("mid");
            if (c != null) teamSpawns.add(new Pos(c[0], c[1], c[2], 0f, 0f));
        }
    }

    /** A platform per spawn, for a map with no captured world. */
    private void syntheticPlatforms() {
        for (String key : map.points().keySet()) {
            if (!key.startsWith("team.") || !key.endsWith(".spawn")) continue;
            double[] p = map.point(key);
            if (p == null) continue;
            int bx = (int) Math.floor(p[0]), by = (int) Math.floor(p[1]), bz = (int) Math.floor(p[2]);
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++)
                    instance.setBlock(bx + dx, by - 1, bz + dz, Block.STONE);
        }
        if (teamSpawns.isEmpty()) {
            int by = 64;
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -4; dz <= 4; dz++)
                    instance.setBlock(dx, by - 1, dz, Block.STONE);
            teamSpawns.add(new Pos(0.5, by, 0.5, 0f, 0f));
        }
    }

    public MapInfo map() { return map; }
    public InstanceContainer instance() { return instance; }

    /** True when the map's own blocks were loaded from a slime capture rather than synthesised. */
    public boolean realWorld() { return realWorld; }
    public String loadReport() { return loadReport; }

    /** One spawn per team, in the order the map declares them; the first is the fallback for a lone player. */
    public List<Pos> teamSpawns() { return teamSpawns; }

    public Pos defaultSpawn() { return teamSpawns.get(0); }
}
