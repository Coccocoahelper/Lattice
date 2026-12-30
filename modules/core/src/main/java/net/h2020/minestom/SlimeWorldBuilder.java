package net.h2020.minestom;

import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Puts a slime world's sections into a Minestom instance.
 *
 * <p>Index layout inside a section is the Minecraft one: {@code i = y*256 + z*16 + x}, so x is the low nibble, z the
 * next, y the top. Section coordinates are chunk coords, so world x = chunkX*16 + (i&15) and so on.
 */
public final class SlimeWorldBuilder {

    /** Result of one load, for a diagnostic. */
    public record Stats(int blocks, int unknownNames, int sections) { }

    private SlimeWorldBuilder() { }

    /** Place every non-air block of the world into the instance. */
    public static Stats place(InstanceContainer instance, List<SlimeReader.Section> sections) {
        int placed = 0, unknown = 0;
        // straight into the chunk: InstanceContainer.setBlock keeps a list of what changed this tick, which a whole map
        // grows to megabytes that every later change in this world has to clear again
        for (SlimeReader.Section s : sections) {
            net.minestom.server.instance.Chunk chunk = instance.loadChunk(s.worldChunkX, s.worldChunkZ).join();
            synchronized (chunk) { for (int i = 0; i < 4096; i++) {
                int id = s.blocks[i];
                if (id == 0) continue;
                int data = (s.data[i >> 1] >> ((i & 1) == 0 ? 0 : 4)) & 0xF;
                Block b = LegacyBlocks.block(id, data);
                if (b.air()) { unknown++; continue; }
                int x = (s.worldChunkX << 4) + (i & 15);
                int z = (s.worldChunkZ << 4) + ((i >> 4) & 15);
                int y = (s.sectionY << 4) + (i >> 8);
                chunk.setBlock(x, y, z, b);
                placed++;
            } }
        }
        // 1.8 stores a door's facing/open on the lower half only; modern doors repeat it on the upper half.
        for (SlimeReader.Section s : sections) {
            for (int i = 0; i < 4096; i++) {
                int id = s.blocks[i];
                if (id != 64 && id != 71 && id != 193 && id != 194 && id != 195 && id != 196 && id != 197) continue;
                int data = (s.data[i >> 1] >> ((i & 1) == 0 ? 0 : 4)) & 0xF;
                if ((data & 8) == 0) continue;
                int x = (s.worldChunkX << 4) + (i & 15);
                int z = (s.worldChunkZ << 4) + ((i >> 4) & 15);
                int y = (s.sectionY << 4) + (i >> 8);
                Block lower = instance.getBlock(x, y - 1, z);
                Block upper = instance.getBlock(x, y, z);
                if (!lower.name().equals(upper.name()) || !"lower".equals(lower.getProperty("half"))) continue;
                String facing = lower.getProperty("facing");
                String open = lower.getProperty("open");
                if (facing != null && upper.getProperty("facing") != null)
                    upper = upper.withProperty("facing", facing);
                if (open != null && upper.getProperty("open") != null)
                    upper = upper.withProperty("open", open);
                instance.setBlock(x, y, z, upper);
            }
        }
        return new Stats(placed, unknown, sections.size());
    }

    /**
     * Place only the chunks within {@code radius} of a chunk coord.
     *
     * <p>The main hub is 38x38 chunks (61 MB of section data), far more than a modest heap wants at boot. The part
     * anyone sees on join is the spawn, so the hub loads the chunks around it and leaves the rest of the world alone.
     */
    public static Stats placeWithin(InstanceContainer instance, List<SlimeReader.Section> sections,
                                    int centreChunkX, int centreChunkZ, int radius) {
        List<SlimeReader.Section> keep = new java.util.ArrayList<SlimeReader.Section>();
        for (SlimeReader.Section s : sections)
            if (Math.abs(s.worldChunkX - centreChunkX) <= radius && Math.abs(s.worldChunkZ - centreChunkZ) <= radius)
                keep.add(s);
        return place(instance, keep);
    }

    /** The slime file for a map, or null when this map has no captured world. */
    public static Path slimeFile(Path root, String family, String mapName) {
        Path familyDir = newSlimeFile(root, family, mapName);
        if (Files.isRegularFile(familyDir)) return familyDir;
        Path flat = root.resolve(id(mapName) + ".swofty");
        return Files.isRegularFile(flat) ? flat : null;
    }

    /** Where a new world for this map belongs. */
    public static Path newSlimeFile(Path root, String family, String mapName) {
        return root.resolve(family.toLowerCase(java.util.Locale.ROOT)).resolve(id(mapName) + ".swofty");
    }

    private static String id(String mapName) {
        return mapName.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
    }
}
