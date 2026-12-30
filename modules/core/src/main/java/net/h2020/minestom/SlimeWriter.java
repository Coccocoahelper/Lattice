package net.h2020.minestom;

import com.github.luben.zstd.Zstd;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Writes block sections as the {@code .swofty} file {@link SlimeReader} reads. Blocks only: no entities or signs' text. */
public final class SlimeWriter {

    private SlimeWriter() { }

    public static void write(Path file, List<SlimeReader.Section> sections) throws IOException {
        if (sections.isEmpty()) throw new IOException("the world has no blocks");
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (SlimeReader.Section s : sections) {
            minX = Math.min(minX, s.worldChunkX); maxX = Math.max(maxX, s.worldChunkX);
            minZ = Math.min(minZ, s.worldChunkZ); maxZ = Math.max(maxZ, s.worldChunkZ);
        }
        int width = maxX - minX + 1, depth = maxZ - minZ + 1;
        Map<Integer, SlimeReader.Section[]> chunks = new TreeMap<Integer, SlimeReader.Section[]>();
        for (SlimeReader.Section s : sections)
            chunks.computeIfAbsent((s.worldChunkZ - minZ) * width + s.worldChunkX - minX,
                    k -> new SlimeReader.Section[16])[s.sectionY] = s;

        byte[] present = new byte[(width * depth + 7) / 8];
        ByteArrayOutputStream blocks = new ByteArrayOutputStream();
        for (Map.Entry<Integer, SlimeReader.Section[]> e : chunks.entrySet()) {
            present[e.getKey() >> 3] |= (byte) (1 << (e.getKey() & 7));
            blocks.write(new byte[1024 + 256]);                 // heightmap and biomes
            int mask = 0;
            for (int y = 0; y < 16; y++) if (e.getValue()[y] != null) mask |= 1 << y;
            blocks.write(mask);
            blocks.write(mask >> 8);
            for (SlimeReader.Section s : e.getValue()) {
                if (s == null) continue;
                blocks.write(0);                                // no block light
                for (int id : s.blocks) blocks.write(id);
                blocks.write(s.data);
                blocks.write(0);                                // no sky light
            }
        }

        Files.createDirectories(file.toAbsolutePath().getParent());
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeShort(0xB10B);
            out.writeByte(10);
            out.writeShort(minX);
            out.writeShort(minZ);
            out.writeShort(width);
            out.writeShort(depth);
            out.write(present);
            blob(out, blocks.toByteArray());
            blob(out, emptyList("tiles"));
            out.writeBoolean(false);                            // no entities
            blob(out, new byte[]{10, 0, 0, 0});                 // extra data: an empty compound
            blob(out, emptyList("maps"));
        }
    }

    private static void blob(DataOutputStream out, byte[] raw) throws IOException {
        byte[] packed = Zstd.compress(raw);
        out.writeInt(packed.length);
        out.writeInt(raw.length);
        out.write(packed);
    }

    /** An NBT compound that holds one empty list of compounds. */
    private static byte[] emptyList(String name) throws IOException {
        ByteArrayOutputStream nbt = new ByteArrayOutputStream();
        nbt.write(new byte[]{10, 0, 0, 9, 0, (byte) name.length()});
        nbt.write(name.getBytes(StandardCharsets.UTF_8));
        nbt.write(new byte[]{10, 0, 0, 0, 0, 0});
        return nbt.toByteArray();
    }
}
