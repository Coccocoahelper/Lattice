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
        for (SlimeReader.Section s : sections) {
            for (int i = 0; i < 4096; i++) {
                int id = s.blocks[i];
                if (id == 0) continue;
                int data = (s.data[i >> 1] >> ((i & 1) == 0 ? 0 : 4)) & 0xF;
                String name = LegacyBlocks.name(id, data);
                if (name == null) continue;
                Block b;
                try {
                    b = Block.fromKey("minecraft:" + name);
                } catch (Throwable t) {
                    b = null;
                }
                if (b == null) { unknown++; continue; }
                int x = (s.worldChunkX << 4) + (i & 15);
                int z = (s.worldChunkZ << 4) + ((i >> 4) & 15);
                int y = (s.sectionY << 4) + (i >> 8);
                instance.setBlock(x, y, z, b);
                placed++;
            }
        }
        return new Stats(placed, unknown, sections.size());
    }

    /** The slime file for a map, or null when this map has no captured world. */
    public static Path slimeFile(Path root, String family, String mapName) {
        String id = mapName.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        Path familyDir = root.resolve(family.toLowerCase(java.util.Locale.ROOT)).resolve(id + ".swofty");
        if (Files.isRegularFile(familyDir)) return familyDir;
        Path flat = root.resolve(id + ".swofty");
        return Files.isRegularFile(flat) ? flat : null;
    }
}
