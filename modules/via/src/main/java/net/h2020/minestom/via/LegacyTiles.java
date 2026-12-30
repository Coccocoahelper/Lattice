package net.h2020.minestom.via;

import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.minestom.server.instance.block.Block;

import java.io.IOException;
import java.util.Map;

/** Heads and banners: their kind and turn are part of the block today, 1.8 wants them in a block entity of its own. */
final class LegacyTiles {

    private LegacyTiles() { }

    record At(int x, int y, int z, int state) { }

    static boolean has(int legacyId) {
        return legacyId == 144 || legacyId == 176 || legacyId == 177;
    }

    static void send(LegacySession s, int x, int y, int z, int modernState) throws IOException {
        Block block = Block.fromStateId(modernState);
        if (block == null) return;
        String name = block.key().value();
        Map<String, String> p = block.properties();
        CompoundBinaryTag.Builder tag = CompoundBinaryTag.builder().putInt("x", x).putInt("y", y).putInt("z", z);
        int action;
        if (name.endsWith("_banner")) {
            action = 6;
            tag.putString("id", "Banner").putInt("Base", LegacyBlocks.bannerDye(name));
        } else {
            action = 4;
            tag.putString("id", "Skull").putByte("SkullType", (byte) LegacyBlocks.skullType(name))
                    .putByte("Rot", (byte) Integer.parseInt(p.getOrDefault("rotation", "0")));
        }
        Wire.Writer w = new Wire.Writer();
        w.writePosition(x, y, z);
        w.writeByte(action);
        w.writeTag(tag.build());
        s.sendLegacy(0x35, w.toByteArray());
    }
}
