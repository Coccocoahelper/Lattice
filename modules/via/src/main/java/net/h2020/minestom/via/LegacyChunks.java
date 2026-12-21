package net.h2020.minestom.via;

import net.minestom.server.network.NetworkBuffer;
import net.minestom.server.network.packet.server.play.ChunkDataPacket;
import net.minestom.server.network.packet.server.play.data.ChunkData;
import net.minestom.server.network.packet.server.play.data.LightData;
import net.minestom.server.registry.Registries;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts modern (26.4.1) chunk packets to protocol 47 (1.8) chunk data.
 * The 1.8 chunk layout follows ViaVersion's ChunkType1_8/ChunkSectionType1_8 (GPL-3.0).
 */
final class LegacyChunks {

    private LegacyChunks() { }

    private record Result(int mask, byte[] data) { }

    static void writeChunkPacket(Wire.Writer w, ChunkDataPacket packet, Registries registries, boolean hasSkyLight) {
        Result r = buildData(packet, registries, hasSkyLight);
        w.writeInt(packet.chunkX());
        w.writeInt(packet.chunkZ());
        w.writeBoolean(true);
        w.writeShort(r.mask());
        w.writeVarInt(r.data().length);
        w.writeBytes(r.data());
    }

    static void writeEmptyChunk(Wire.Writer w, int chunkX, int chunkZ) {
        w.writeInt(chunkX);
        w.writeInt(chunkZ);
        w.writeBoolean(true);
        w.writeShort(0);
        w.writeVarInt(0);
    }

    private static Result buildData(ChunkDataPacket packet, Registries registries, boolean hasSkyLight) {
        ChunkData chunk = packet.chunkData();
        LightData light = packet.lightData();
        List<ChunkData.Section> sections = decodeSections(chunk.data(), registries);
        int sectionCount = Math.min(16, sections.size());
        boolean[] present = new boolean[16];
        for (int i = 0; i < sectionCount; i++) {
            ChunkData.Section s = sections.get(i);
            if (s.blockCount() > 0) present[i] = true;
        }
        int mask = 0;
        for (int i = 0; i < 16; i++) if (present[i]) mask |= 1 << i;
        if (mask == 0) {
            mask = 1;
            present[0] = true;
        }

        Map<Integer, Integer> paletteCache = new HashMap<>();
        Wire.Writer out = new Wire.Writer();

        // 1. Block data: 4096 little-endian shorts per section, value = (id << 4) | meta.
        for (int sy = 0; sy < 16; sy++) {
            if (!present[sy]) continue;
            ChunkData.Section section = sy < sections.size() ? sections.get(sy) : null;
            if (section == null) {
                for (int idx = 0; idx < 4096; idx++) {
                    out.writeByte(0);
                    out.writeByte(0);
                }
                continue;
            }
            for (int idx = 0; idx < 4096; idx++) {
                int x = idx & 15;
                int z = (idx >> 4) & 15;
                int y = (idx >> 8) & 15;
                int modern = section.blockStates().get(x, y, z);
                int legacy = paletteCache.computeIfAbsent(modern, LegacyBlocks::legacyStateId);
                out.writeByte(legacy & 0xFF);
                out.writeByte((legacy >> 8) & 0xFF);
            }
        }
        // 2. Block light.
        for (int sy = 0; sy < 16; sy++) {
            if (!present[sy]) continue;
            out.writeBytes(sectionBlockLight(light, sy));
        }
        // 3. Sky light (overworld).
        for (int sy = 0; sy < 16; sy++) {
            if (!present[sy]) continue;
            out.writeBytes(sectionSkyLight(light, sy, hasSkyLight));
        }
        // 4. Biomes (plains = 1).
        byte[] biomes = new byte[256];
        java.util.Arrays.fill(biomes, (byte) 1);
        out.writeBytes(biomes);
        return new Result(mask, out.toByteArray());
    }

    private static List<ChunkData.Section> decodeSections(byte[] data, Registries registries) {
        List<ChunkData.Section> sections = new ArrayList<>();
        if (data == null || data.length == 0) return sections;
        try {
            NetworkBuffer buffer = NetworkBuffer.wrap(data, 0, data.length, registries);
            NetworkBuffer.Type<ChunkData.Section> type = ChunkData.Section.networkType(registries.biome().size());
            while (buffer.readableBytes() > 0) {
                sections.add(buffer.read(type));
            }
        } catch (Throwable ignored) {
        }
        return sections;
    }

    private static byte[] sectionSkyLight(LightData light, int sy, boolean hasSkyLight) {
        if (!hasSkyLight) return new byte[2048];
        byte[] found = lightArray(light.skyMask(), light.skyLight(), sy + 1);
        if (found != null && found.length == 2048) return found;
        byte[] full = new byte[2048];
        java.util.Arrays.fill(full, (byte) 0xFF);
        return full;
    }

    private static byte[] sectionBlockLight(LightData light, int sy) {
        byte[] found = lightArray(light.blockMask(), light.blockLight(), sy + 1);
        if (found != null && found.length == 2048) return found;
        return new byte[2048];
    }

    private static byte[] lightArray(BitSet mask, List<byte[]> arrays, int bit) {
        if (!mask.get(bit)) return null;
        int index = 0;
        for (int b = mask.nextSetBit(0); b >= 0 && b < bit; b = mask.nextSetBit(b + 1)) {
            index++;
        }
        if (index < arrays.size()) return arrays.get(index);
        return null;
    }
}
