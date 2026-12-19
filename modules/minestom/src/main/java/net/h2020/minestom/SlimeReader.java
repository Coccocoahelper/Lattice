package net.h2020.minestom;

import com.github.luben.zstd.Zstd;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a {@code .swofty} slime world file (Slime World Manager format 10) into raw block sections.
 *
 * <p>The format is documented in the Continued-Slime-World-Manager repository's {@code SLIME_FORMAT}: a 2-byte magic
 * (0xB10B), a format version, the chunk origin and size, a chunk presence bitmask, then zstd-compressed blobs for
 * chunks, tile entities, entities, "extra" and maps. Only the chunk blob is needed to stand the world up.
 *
 * <p>Each chunk is a custom layout: a 256-int heightmap, 256 biome bytes, a 16-bit section mask, then per section a
 * block-light flag and array, 4096 legacy block ids, 2048 data nibbles and a sky-light flag and array. The block ids
 * are 1.8 ids - the maps were captured from 1.8.9 - so {@link LegacyBlocks} translates them to modern block names.
 */
public final class SlimeReader {

    /** One 16x16x16 section of a chunk, still in 1.8 block ids. */
    public static final class Section {
        public final int worldChunkX, worldChunkZ, sectionY;
        public final int[] blocks = new int[4096];
        public final byte[] data = new byte[2048];

        Section(int cx, int cz, int sy) { this.worldChunkX = cx; this.worldChunkZ = cz; this.sectionY = sy; }
    }

    private SlimeReader() { }

    /** Parse a slime world file into its sections. */
    public static List<Section> read(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);

        if (bytes.length < 10 || buf.getShort() != (short) 0xB10B) throw new IOException("not a slime world");
        int version = buf.get() & 0xFF;
        if (version != 10) throw new IOException("slime format " + version + " not supported (this reads format 10)");
        int xPos = buf.getShort(), zPos = buf.getShort();
        int width = buf.getShort() & 0xFFFF, depth = buf.getShort() & 0xFFFF;

        int bitBytes = (width * depth + 7) / 8;
        byte[] bitmask = new byte[bitBytes];
        buf.get(bitmask);

        int compressed = buf.getInt(), uncompressed = buf.getInt();
        byte[] blob = new byte[compressed];
        buf.get(blob);
        byte[] raw = Zstd.decompress(blob, uncompressed);

        List<Section> out = new ArrayList<Section>();
        ByteBuffer c = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN);
        for (int idx = 0; idx < width * depth; idx++) {
            if ((bitmask[idx >> 3] & (1 << (idx & 7))) == 0) continue;
            int cx = xPos + (idx % width);
            int cz = zPos + (idx / width);
            c.position(c.position() + 1024 + 256);              // heightmap + biomes
            // section mask, lowest bit = lowest section (y=0). LITTLE endian: reading it big-endian puts the
            // sections at y=176+ instead of y=48+, so the whole arena ends up in the sky and the spawn is air.
            int mask = (c.get() & 0xFF) | ((c.get() & 0xFF) << 8);
            for (int sy = 0; sy < 16; sy++) {
                if ((mask & (1 << sy)) == 0) continue;
                Section s = new Section(cx, cz, sy);
                if (c.get() != 0) c.position(c.position() + 2048);   // block light
                // 4096 bytes, one legacy block id each (an unsigned byte, so ids above 127 need & 0xFF)
                for (int i = 0; i < 4096; i++) s.blocks[i] = c.get() & 0xFF;
                c.get(s.data, 0, 2048);                               // data nibbles
                if (c.get() != 0) c.position(c.position() + 2048);   // sky light
                out.add(s);
            }
        }
        return out;
    }
}
