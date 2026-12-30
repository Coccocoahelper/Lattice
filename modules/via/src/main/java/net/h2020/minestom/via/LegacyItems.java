package net.h2020.minestom.via;

import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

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
        w.writeShort(data(stack, item));
        CompoundBinaryTag nbt = buildNbt(stack);
        // 1.8 has no length field here: a lone zero byte, or the tag itself uncompressed
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (nbt != null && nbt.size() > 0) BinaryTagIO.writer().write(nbt, out);
        } catch (Exception e) {
            out.reset();
        }
        if (out.size() == 0) w.writeByte(0);
        else w.writeBytes(out.toByteArray());
    }

    /** Wear of a tool, colour of a potion, or the kind of an item: 1.8 has one number for all of them. */
    private static int data(ItemStack stack, LegacyBlocks.LegacyItem item) {
        Integer worn = stack.get(DataComponents.DAMAGE);
        if (worn != null && worn > 0) return worn;
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        if (item.id() != 373 || potion == null) return item.data();
        int kind = item.data() == 0 ? 0x2000 : 0x4000;
        if (!potion.customEffects().isEmpty()) {
            int id = potionKind(potion.customEffects().getFirst().id().key().value());
            return id == 0 ? kind | 7 : kind | id;
        }
        if (potion.potion() == null) return item.data();
        String name = potion.potion().key().value();
        int more = name.startsWith("long_") ? 0x40 : name.startsWith("strong_") ? 0x20 : 0;
        int id = potionKind(name.substring(name.indexOf(more == 0 ? "" : "_") + (more == 0 ? 0 : 1)));
        return id == 0 ? item.data() : kind | more | id;
    }

    private static int potionKind(String name) {
        return switch (name) {
            case "regeneration" -> 1;
            case "speed", "swiftness" -> 2;
            case "fire_resistance" -> 3;
            case "poison" -> 4;
            case "instant_health", "healing" -> 5;
            case "night_vision" -> 6;
            case "weakness" -> 8;
            case "strength" -> 9;
            case "slowness" -> 10;
            case "jump_boost", "leaping" -> 11;
            case "instant_damage", "harming" -> 12;
            case "water_breathing" -> 13;
            case "invisibility" -> 14;
            default -> 0;
        };
    }

    private static final Map<String, Integer> ENCHANTMENTS = Map.ofEntries(
            Map.entry("protection", 0), Map.entry("fire_protection", 1), Map.entry("feather_falling", 2),
            Map.entry("blast_protection", 3), Map.entry("projectile_protection", 4), Map.entry("respiration", 5),
            Map.entry("aqua_affinity", 6), Map.entry("thorns", 7), Map.entry("depth_strider", 8), Map.entry("sharpness", 16),
            Map.entry("smite", 17), Map.entry("bane_of_arthropods", 18), Map.entry("knockback", 19), Map.entry("fire_aspect", 20),
            Map.entry("looting", 21), Map.entry("efficiency", 32), Map.entry("silk_touch", 33), Map.entry("unbreaking", 34),
            Map.entry("fortune", 35), Map.entry("power", 48), Map.entry("punch", 49), Map.entry("flame", 50),
            Map.entry("infinity", 51), Map.entry("luck_of_the_sea", 61), Map.entry("lure", 62));

    /** The 1.8 number for an enchantment's place in the registry; what 1.8 does not have looks like unbreaking. */
    static int enchantment(int id) {
        var key = net.minestom.server.MinecraftServer.getEnchantmentRegistry().getKey(id);
        return key == null ? 34 : ENCHANTMENTS.getOrDefault(key.key().value(), 34);
    }

    private static ListBinaryTag enchantments(net.minestom.server.item.component.EnchantmentList of) {
        ListBinaryTag.Builder<CompoundBinaryTag> list = ListBinaryTag.builder(net.kyori.adventure.nbt.BinaryTagTypes.COMPOUND);
        for (var e : of.enchantments().entrySet()) {
            Integer id = ENCHANTMENTS.get(e.getKey().key().value());
            if (id != null) list.add(CompoundBinaryTag.builder().putShort("id", id.shortValue()).putShort("lvl", e.getValue().shortValue()).build());
        }
        return list.build();
    }

    /** Enchantments (they change how fast the client digs and swims), what the tooltip hides, potion effects, whose head it is. */
    private static boolean more(ItemStack stack, CompoundBinaryTag.Builder root) {
        boolean any = false;
        var worn = stack.get(DataComponents.ENCHANTMENTS);
        if (worn != null && !worn.enchantments().isEmpty()) { root.put("ench", enchantments(worn)); any = true; }
        else if (Boolean.TRUE.equals(stack.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE))) {
            root.put("ench", ListBinaryTag.empty());
            any = true;
        }
        var stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
        if (stored != null && !stored.enchantments().isEmpty()) { root.put("StoredEnchantments", enchantments(stored)); any = true; }
        if (stack.has(DataComponents.UNBREAKABLE)) { root.putByte("Unbreakable", (byte) 1); any = true; }
        var shown = stack.get(DataComponents.TOOLTIP_DISPLAY);
        if (shown != null) {
            var hidden = shown.hiddenComponents();
            int flags = shown.hideTooltip() ? 63 : (hidden.contains(DataComponents.ENCHANTMENTS) ? 1 : 0)
                    | (hidden.contains(DataComponents.ATTRIBUTE_MODIFIERS) ? 2 : 0)
                    | (hidden.contains(DataComponents.UNBREAKABLE) ? 4 : 0)
                    | (hidden.contains(DataComponents.POTION_CONTENTS) || hidden.contains(DataComponents.STORED_ENCHANTMENTS) ? 32 : 0);
            if (flags != 0) { root.putInt("HideFlags", flags); any = true; }
        }
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        if (potion != null && !potion.customEffects().isEmpty()) {
            ListBinaryTag.Builder<CompoundBinaryTag> list = ListBinaryTag.builder(net.kyori.adventure.nbt.BinaryTagTypes.COMPOUND);
            for (var e : potion.customEffects()) {
                int id = LegacyPlayS2C.legacyEffectId(e.id().key().value());
                if (id > 0) list.add(CompoundBinaryTag.builder().putByte("Id", (byte) id).putByte("Amplifier", (byte) e.amplifier())
                        .putInt("Duration", e.duration() < 0 ? 32767 : e.duration()).putByte("Ambient", (byte) (e.isAmbient() ? 1 : 0))
                        .putByte("ShowParticles", (byte) (e.showParticles() ? 1 : 0)).build());
            }
            root.put("CustomPotionEffects", list.build());
            any = true;
        }
        var head = stack.get(DataComponents.PROFILE);
        if (head != null && head.profile() instanceof net.minestom.server.utils.Either.Left<?, ?>(var value)
                && value instanceof net.minestom.server.network.player.GameProfile profile) {
            root.put("SkullOwner", owner(profile.uuid(), profile.name(), profile.properties()));
            any = true;
        } else if (head != null && head.profile() instanceof net.minestom.server.utils.Either.Right<?, ?>(var value)
                && value instanceof net.minestom.server.network.player.ResolvableProfile.Partial part) {
            root.put("SkullOwner", owner(part.uuid(), part.name(), part.properties()));
            any = true;
        }
        return any;
    }

    private static CompoundBinaryTag owner(java.util.UUID id, String name,
                                           List<net.minestom.server.network.player.GameProfile.Property> properties) {
        CompoundBinaryTag.Builder owner = CompoundBinaryTag.builder();
        if (name != null && !name.isEmpty()) owner.putString("Name", name);
        ListBinaryTag.Builder<CompoundBinaryTag> textures = ListBinaryTag.builder(net.kyori.adventure.nbt.BinaryTagTypes.COMPOUND);
        String key = "";
        for (var p : properties) {
            if (!p.name().equals("textures")) continue;
            key = p.value();
            CompoundBinaryTag.Builder t = CompoundBinaryTag.builder().putString("Value", p.value());
            if (p.signature() != null) t.putString("Signature", p.signature());
            textures.add(t.build());
        }
        // the client keeps skins by this id, so a head without one takes it from its picture
        if (id == null && !key.isEmpty()) id = java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (id != null) owner.putString("Id", id.toString());
        if (!key.isEmpty()) owner.put("Properties", CompoundBinaryTag.builder().put("textures", textures.build()).build());
        return owner.build();
    }

    private static CompoundBinaryTag buildNbt(ItemStack stack) {
        CompoundBinaryTag.Builder root = CompoundBinaryTag.builder();
        boolean any = false;
        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        List<Component> lore = stack.get(DataComponents.LORE);
        CompoundBinaryTag.Builder display = CompoundBinaryTag.builder();
        if (customName != null) {
            display.putString("Name", LegacyComponents.legacy(customName));
            any = true;
        }
        if (lore != null && !lore.isEmpty()) {
            ListBinaryTag.Builder list = ListBinaryTag.builder(net.kyori.adventure.nbt.BinaryTagTypes.STRING);
            for (Component line : lore) list.add(StringBinaryTag.stringBinaryTag(LegacyComponents.legacy(line)));
            display.put("Lore", list.build());
            any = true;
        }
        var dye = stack.get(DataComponents.DYED_COLOR);
        if (dye != null) {
            display.putInt("color", (dye.red() << 16) | (dye.green() << 8) | dye.blue());
            any = true;
        }
        if (any) root.put("display", display.build());
        if (more(stack, root)) any = true;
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
        CompoundBinaryTag nbt = null;
        if (r.peek() == 0) {
            r.readByte();
        } else {
            nbt = r.readTag();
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
