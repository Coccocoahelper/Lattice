package net.h2020.minestom;

import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.BinaryTagTypes;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.minestom.server.instance.block.Block;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * The blocks of an ordinary Minecraft world folder ({@code region/*.mca}), of any version since 1.2, as 1.8 sections.
 *
 * <p>Worlds up to 1.12 store the ids as they are. Later ones store names, in a palette per section, which
 * {@link ModernBlocks} turns back into ids. A later world may also lie outside the 0 to 255 an arena has; it is moved
 * up or down as a whole if that makes it fit.
 */
public final class AnvilWorld {

    /** Bits of a value no longer continue in the next long from this data version (1.16) on. */
    private static final int WHOLE_LONGS = 2529;

    public final List<SlimeReader.Section> sections = new ArrayList<SlimeReader.Section>();
    /** Dye by {@code x,y,z} for every bed of a world that has coloured beds. */
    public final Map<String, Integer> bedDyes = new HashMap<String, Integer>();
    /** Blocks 1.8 does not have: name to how many were replaced. */
    public final Map<String, Integer> replaced = new TreeMap<String, Integer>();
    /** How far the world was moved up to fit. */
    public int movedUp;
    /** Blocks that did not fit even so. */
    public int cutOff;

    private record Raw(int x, int y, int z, int[] packed, Map<Integer, Integer> beds) { }

    private final List<Raw> raw = new ArrayList<Raw>();

    private AnvilWorld() { }

    /** @param limit only chunks within {minX, minZ, maxX, maxZ} blocks, or null for all of them */
    public static AnvilWorld read(Path world, int[] limit) throws IOException {
        Path regions = Files.isDirectory(world.resolve("region")) ? world.resolve("region")
                : Files.isDirectory(world.resolve("dimensions/minecraft/overworld/region"))
                ? world.resolve("dimensions/minecraft/overworld/region") : world;
        List<Path> files;
        try (Stream<Path> s = Files.list(regions)) {
            files = s.filter(p -> p.getFileName().toString().matches("r\\.-?\\d+\\.-?\\d+\\.mca")).sorted().toList();
        }
        if (files.isEmpty()) throw new IOException("no region files (r.*.mca) in " + world);
        AnvilWorld out = new AnvilWorld();
        for (Path f : files) {
            String[] n = f.getFileName().toString().split("\\.");
            out.region(f, Integer.parseInt(n[1]), Integer.parseInt(n[2]), limit);
        }
        if (out.raw.isEmpty()) throw new IOException("the world has no blocks" + (limit == null ? "" : " there"));
        out.fit();
        return out;
    }

    private void region(Path file, int rx, int rz, int[] limit) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length < 8192) return;
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        for (int i = 0; i < 1024; i++) {
            int at = (buf.getInt(i * 4) >>> 8) * 4096;
            int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
            if (at < 8192 || at + 5 > bytes.length) continue;
            if (limit != null && (cx * 16 + 15 < limit[0] || cx * 16 > limit[2]
                    || cz * 16 + 15 < limit[1] || cz * 16 > limit[3])) continue;
            int length = buf.getInt(at) - 1;
            int packing = bytes[at + 4] & 0xFF;
            if (length <= 0 || at + 5 + length > bytes.length) continue;
            InputStream in = new ByteArrayInputStream(bytes, at + 5, length);
            in = switch (packing) {
                case 1 -> new GZIPInputStream(in);
                case 2 -> new InflaterInputStream(in);
                case 3 -> in;
                default -> throw new IOException("chunk " + cx + "," + cz + " is stored in a way this cannot read ("
                        + packing + "); open the world in Minecraft with region-file-compression=deflate and save it");
            };
            try (InputStream data = in) {
                chunk(BinaryTagIO.unlimitedReader().read(data), cx, cz);
            }
        }
    }

    private void chunk(CompoundBinaryTag root, int cx, int cz) {
        CompoundBinaryTag level = root.get("Level") instanceof CompoundBinaryTag l ? l : root;
        ListBinaryTag list = level.getList(level.get("sections") != null ? "sections" : "Sections", BinaryTagTypes.COMPOUND);
        int version = root.getInt("DataVersion");
        for (BinaryTag tag : list) {
            CompoundBinaryTag s = (CompoundBinaryTag) tag;
            int[] packed = null;
            Map<Integer, Integer> beds = new HashMap<Integer, Integer>();
            if (s.get("Blocks") != null) {
                packed = numbered(s);
            } else if (s.get("Palette") != null) {
                packed = named(s.getList("Palette", BinaryTagTypes.COMPOUND), s.getLongArray("BlockStates"),
                        version >= WHOLE_LONGS, beds);
            } else if (s.get("block_states") instanceof CompoundBinaryTag states) {
                packed = named(states.getList("palette", BinaryTagTypes.COMPOUND), states.getLongArray("data"), true, beds);
            }
            if (packed == null) continue;
            boolean empty = true;
            for (int v : packed) if (v >> 4 != 0) { empty = false; break; }
            if (!empty) raw.add(new Raw(cx, s.getByte("Y"), cz, packed, beds));
        }
    }

    private static int[] numbered(CompoundBinaryTag s) {
        byte[] ids = s.getByteArray("Blocks"), data = s.getByteArray("Data");
        if (ids.length < 4096 || data.length < 2048) return null;
        int[] out = new int[4096];
        for (int i = 0; i < 4096; i++)
            out[i] = (ids[i] & 0xFF) << 4 | data[i >> 1] >> ((i & 1) * 4) & 15;
        return out;
    }

    private int[] named(ListBinaryTag palette, long[] states, boolean wholeLongs, Map<Integer, Integer> beds) {
        int size = palette.size();
        if (size == 0) return null;
        Block[] blocks = new Block[size];
        for (int i = 0; i < size; i++) blocks[i] = block(palette.getCompound(i));
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(size - 1));
        int[] used = new int[size];
        int[] index = new int[4096];
        for (int i = 0; i < 4096; i++) {
            int value = 0;
            if (states.length > 0) {
                int perLong = 64 / bits;
                int word = wholeLongs ? i / perLong : i * bits >> 6;
                int shift = wholeLongs ? i % perLong * bits : i * bits & 63;
                if (word >= states.length) return null;
                long v = states[word] >>> shift;
                if (!wholeLongs && shift + bits > 64 && word + 1 < states.length) v |= states[word + 1] << (64 - shift);
                value = (int) (v & (1L << bits) - 1);
            }
            index[i] = value < size ? value : 0;
            used[index[i]]++;
        }
        int[] legacy = new int[size], dye = new int[size];
        for (int i = 0; i < size; i++) {
            Map<String, Integer> missing = new HashMap<String, Integer>();
            legacy[i] = ModernBlocks.legacy(blocks[i], missing);
            dye[i] = ModernBlocks.bedDye(blocks[i]);
            if (used[i] > 0) for (String name : missing.keySet()) replaced.merge(name, used[i], Integer::sum);
        }
        int[] out = new int[4096];
        for (int i = 0; i < 4096; i++) {
            out[i] = legacy[index[i]];
            if (dye[index[i]] >= 0) beds.put(i, dye[index[i]]);
        }
        return out;
    }

    private static Block block(CompoundBinaryTag entry) {
        String name = entry.getString("Name");
        // renamed since the flattening
        name = switch (name) {
            case "minecraft:grass" -> "minecraft:short_grass";
            case "minecraft:grass_path" -> "minecraft:dirt_path";
            case "minecraft:sign" -> "minecraft:oak_sign";
            case "minecraft:wall_sign" -> "minecraft:oak_wall_sign";
            case "minecraft:chain" -> "minecraft:iron_chain";
            default -> name;
        };
        Block b = Block.fromKey(name);
        if (b == null) return Block.STONE;
        if (entry.get("Properties") instanceof CompoundBinaryTag properties)
            for (Map.Entry<String, ? extends BinaryTag> e : properties) {
                try { b = b.withProperty(e.getKey(), properties.getString(e.getKey())); }
                catch (RuntimeException ignored) { }        // a property this version of the block no longer has
            }
        return b;
    }

    private void fit() {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (Raw r : raw) { low = Math.min(low, r.y); high = Math.max(high, r.y); }
        int shift = low >= 0 && high <= 15 ? 0 : high - low <= 15 ? (low < 0 ? -low : 15 - high) : 0;
        movedUp = shift * 16;
        for (Raw r : raw) {
            int sy = r.y + shift;
            if (sy < 0 || sy > 15) {
                for (int v : r.packed) if (v >> 4 != 0) cutOff++;
                continue;
            }
            SlimeReader.Section s = new SlimeReader.Section(r.x, r.z, sy);
            for (int i = 0; i < 4096; i++) {
                s.blocks[i] = r.packed[i] >> 4;
                s.data[i >> 1] |= (byte) ((r.packed[i] & 15) << (i & 1) * 4);
            }
            for (Map.Entry<Integer, Integer> bed : r.beds.entrySet()) {
                int i = bed.getKey();
                bedDyes.put(r.x * 16 + (i & 15) + "," + (sy * 16 + (i >> 8)) + "," + (r.z * 16 + (i >> 4 & 15)), bed.getValue());
            }
            sections.add(s);
        }
        raw.clear();
    }
}
