package net.h2020.minestom.via;

import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Protocol 47 item stack encoding/decoding (short id, byte count, short damage, optional NBT).
 * Item mapping tables are adapted from ViaVersion/ViaRewind (GPL-3.0).
 */
final class LegacyItems {

    private static volatile Map<Integer, Material> reverse;

    private LegacyItems() { }

    static void writeSlot(Wire.Writer w, ItemStack stack) {
        if (stack == null || stack.isAir() || stack.amount() <= 0) {
            w.writeShort(-1);
            return;
        }
        LegacyBlocks.LegacyItem item = LegacyBlocks.materialItem(stack.material());
        if (item == null) {
            w.writeShort(-1);
            return;
        }
        int count = Math.max(1, Math.min(64, stack.amount()));
        w.writeShort(item.id());
        w.writeByte(count);
        w.writeShort(item.data());
        CompoundBinaryTag nbt = buildNbt(stack);
        if (nbt == null || nbt.size() == 0) {
            w.writeShort(-1);
        } else {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                BinaryTagIO.writer().write(nbt, out);
            } catch (Exception e) {
                w.writeShort(-1);
                return;
            }
            byte[] bytes = out.toByteArray();
            w.writeShort(bytes.length);
            w.writeBytes(bytes);
        }
    }

    private static CompoundBinaryTag buildNbt(ItemStack stack) {
        CompoundBinaryTag.Builder root = CompoundBinaryTag.builder();
        boolean any = false;
        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        List<Component> lore = stack.get(DataComponents.LORE);
        CompoundBinaryTag.Builder display = CompoundBinaryTag.builder();
        if (customName != null) {
            display.putString("Name", LegacyComponents.json(customName));
            any = true;
        }
        if (lore != null && !lore.isEmpty()) {
            ListBinaryTag.Builder list = ListBinaryTag.builder(net.kyori.adventure.nbt.BinaryTagTypes.STRING);
            for (Component line : lore) list.add(StringBinaryTag.stringBinaryTag(LegacyComponents.json(line)));
            display.put("Lore", list.build());
            any = true;
        }
        if (any) root.put("display", display.build());
        try {
            net.minestom.server.item.component.CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (custom != null && custom.nbt() != null && custom.nbt().size() > 0) {
                for (Map.Entry<String, ? extends net.kyori.adventure.nbt.BinaryTag> e : custom.nbt()) {
                    root.put(e.getKey(), e.getValue());
                    any = true;
                }
            }
        } catch (Throwable ignored) {
        }
        return any ? root.build() : null;
    }

    static ItemStack readSlot(Wire.Reader r) {
        int id = r.readShort();
        if (id < 0) return ItemStack.AIR;
        int count = r.readUnsignedByte();
        int data = r.readShort();
        int nbtLen = r.readShort();
        CompoundBinaryTag nbt = null;
        if (nbtLen > 0) {
            byte[] bytes = r.readBytes(nbtLen);
            try {
                nbt = BinaryTagIO.reader().read(new ByteArrayInputStream(bytes));
            } catch (Exception ignored) {
            }
        }
        Material material = fromLegacy(id, data & 0xFFFF);
        ItemStack stack = ItemStack.of(material, Math.max(1, count));
        if (nbt != null) {
            CompoundBinaryTag display = nbt.getCompound("display");
            if (display != null) {
                String name = display.getString("Name", null);
                if (name != null) {
                    Component c = LegacyComponents.fromJson(name);
                    if (c != null) stack = stack.withCustomName(c);
                }
                ListBinaryTag lore = display.getList("Lore");
                if (lore != null && lore.size() > 0) {
                    java.util.ArrayList<Component> lines = new java.util.ArrayList<>();
                    for (int i = 0; i < lore.size(); i++) {
                        String line = lore.getString(i, null);
                        if (line != null) {
                            Component c = LegacyComponents.fromJson(line);
                            if (c != null) lines.add(c);
                        }
                    }
                    if (!lines.isEmpty()) stack = stack.withLore(lines);
                }
            }
        }
        return stack;
    }

    static Material fromLegacy(int id, int data) {
        Map<Integer, Material> map = reverse;
        if (map == null) {
            synchronized (LegacyItems.class) {
                if (reverse == null) reverse = buildReverse();
                map = reverse;
            }
        }
        Material m = map.get((id << 16) | (data & 0xFFFF));
        if (m != null) return m;
        if (id > 0 && id <= 197) {
            m = blockMaterial(id, data);
            if (m != null) return m;
        }
        return Material.STONE;
    }

    private static Map<Integer, Material> buildReverse() {
        Map<Integer, Material> map = new HashMap<>();
        for (Material material : Material.values()) {
            try {
                LegacyBlocks.LegacyItem li = LegacyBlocks.materialItem(material);
                if (li != null) map.putIfAbsent((li.id() << 16) | (li.data() & 0xFFFF), material);
            } catch (Throwable ignored) {
            }
        }
        return map;
    }

    private static Material blockMaterial(int id, int data) {
        // A few common block ids whose modern material differs from the raw block id fallback.
        return switch (id) {
            case 35 -> Material.fromKey(colorName(data) + "_wool");
            case 95 -> Material.fromKey(colorName(data) + "_stained_glass");
            case 159 -> Material.fromKey(colorName(data) + "_terracotta");
            case 160 -> Material.fromKey(colorName(data) + "_stained_glass_pane");
            case 171 -> Material.fromKey(colorName(data) + "_carpet");
            default -> null;
        };
    }

    private static String colorName(int data) {
        return switch (data & 0xF) {
            case 0 -> "white";
            case 1 -> "orange";
            case 2 -> "magenta";
            case 3 -> "light_blue";
            case 4 -> "yellow";
            case 5 -> "lime";
            case 6 -> "pink";
            case 7 -> "gray";
            case 8 -> "light_gray";
            case 9 -> "cyan";
            case 10 -> "purple";
            case 11 -> "blue";
            case 12 -> "brown";
            case 13 -> "green";
            case 14 -> "red";
            default -> "black";
        };
    }
}
