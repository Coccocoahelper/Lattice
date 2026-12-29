package net.h2020.api.core;

import net.h2020.minestom.LegacyBlocks;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.component.DataComponents;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.HashMap;
import java.util.Map;

/**
 * Translation between the 1.8 numeric ids a replay recording stores and modern Minestom blocks/items.
 *
 * <p>Recordings from the Bukkit server encode blocks as {@code id + data} and items as {@code id*100 + data}
 * (leather armour as {@code 1_000_000 + RGB}). The port keeps that on-disk format so existing recordings still
 * play, and translates at the edge: blocks through core's {@link LegacyBlocks}, items through a small table of
 * the 1.8 ids the game actually uses.
 */
public final class LegacyIds {

    private static final Map<String, Integer> BLOCK_PACKED = new HashMap<>();
    private static final Map<Integer, String> ITEM_NAMES = new HashMap<>();

    static {
        // Reverse of core's legacy block table: modern name -> id*100 + data.
        int savedUnknown = LegacyBlocks.unknown;
        for (int id = 1; id < 256; id++) {
            for (int data = 0; data < 16; data++) {
                String name = LegacyBlocks.name(id, data);
                if (name != null) BLOCK_PACKED.putIfAbsent(name, id * 100 + data);
            }
        }
        LegacyBlocks.unknown = savedUnknown;

        ITEM_NAMES.put(267, "iron_sword");
        ITEM_NAMES.put(276, "diamond_sword");
        ITEM_NAMES.put(272, "stone_sword");
        ITEM_NAMES.put(268, "wooden_sword");
        ITEM_NAMES.put(283, "golden_sword");
        ITEM_NAMES.put(279, "diamond_axe");
        ITEM_NAMES.put(258, "iron_axe");
        ITEM_NAMES.put(275, "stone_axe");
        ITEM_NAMES.put(271, "wooden_axe");
        ITEM_NAMES.put(286, "golden_axe");
        ITEM_NAMES.put(278, "diamond_pickaxe");
        ITEM_NAMES.put(257, "iron_pickaxe");
        ITEM_NAMES.put(274, "stone_pickaxe");
        ITEM_NAMES.put(270, "wooden_pickaxe");
        ITEM_NAMES.put(285, "golden_pickaxe");
        ITEM_NAMES.put(359, "shears");
        ITEM_NAMES.put(261, "bow");
        ITEM_NAMES.put(262, "arrow");
        ITEM_NAMES.put(346, "fishing_rod");
        ITEM_NAMES.put(280, "stick");
        ITEM_NAMES.put(345, "compass");
        ITEM_NAMES.put(347, "clock");
        ITEM_NAMES.put(322, "golden_apple");
        ITEM_NAMES.put(260, "apple");
        ITEM_NAMES.put(297, "bread");
        ITEM_NAMES.put(364, "cooked_beef");
        ITEM_NAMES.put(373, "potion");
        ITEM_NAMES.put(368, "ender_pearl");
        ITEM_NAMES.put(344, "egg");
        ITEM_NAMES.put(332, "snowball");
        ITEM_NAMES.put(385, "fire_charge");
        ITEM_NAMES.put(298, "leather_helmet");
        ITEM_NAMES.put(299, "leather_chestplate");
        ITEM_NAMES.put(300, "leather_leggings");
        ITEM_NAMES.put(301, "leather_boots");
        ITEM_NAMES.put(302, "chainmail_helmet");
        ITEM_NAMES.put(303, "chainmail_chestplate");
        ITEM_NAMES.put(304, "chainmail_leggings");
        ITEM_NAMES.put(305, "chainmail_boots");
        ITEM_NAMES.put(306, "iron_helmet");
        ITEM_NAMES.put(307, "iron_chestplate");
        ITEM_NAMES.put(308, "iron_leggings");
        ITEM_NAMES.put(309, "iron_boots");
        ITEM_NAMES.put(310, "diamond_helmet");
        ITEM_NAMES.put(311, "diamond_chestplate");
        ITEM_NAMES.put(312, "diamond_leggings");
        ITEM_NAMES.put(313, "diamond_boots");
        ITEM_NAMES.put(314, "golden_helmet");
        ITEM_NAMES.put(315, "golden_chestplate");
        ITEM_NAMES.put(316, "golden_leggings");
        ITEM_NAMES.put(317, "golden_boots");
    }

    private LegacyIds() {}

    /** {id, data} for a Minestom block, falling back to stone when the 1.8 table has no name for it. */
    public static int[] blockPacked(Block block) {
        if (block == null || block.air()) return new int[]{0, 0};
        String name = block.name();
        if (name.startsWith("minecraft:")) name = name.substring("minecraft:".length());
        Integer packed = BLOCK_PACKED.get(name);
        if (packed == null) return new int[]{1, 0};
        int id = packed / 100;
        int data = legacyData(block, id, packed % 100);
        return new int[]{id, data};
    }

    /** The Minestom block for a recorded legacy id + data, including its orientation properties; air for 0/unknown. */
    public static Block blockFromLegacy(int id, int data) {
        if (id == 0) return Block.AIR;
        String name = LegacyBlocks.name(id, data);
        if (name == null) return Block.AIR;
        Block b = LegacyBlocks.block(id, data);
        if (!b.air()) return b;
        try {
            Block fallback = Block.fromKey("minecraft:" + name);
            return fallback == null ? Block.AIR : fallback;
        } catch (Throwable t) {
            return Block.AIR;
        }
    }

    /** Recorded item number for a Minestom stack: 0 empty, 1_000_000 leather, otherwise id*100 + data. */
    public static int packed(ItemStack stack) {
        if (stack == null || stack.isAir() || stack.amount() <= 0) return 0;
        Material m = stack.material();
        String key = m.key().value();
        if (key.startsWith("leather_") && (key.endsWith("_helmet") || key.endsWith("_chestplate")
                || key.endsWith("_leggings") || key.endsWith("_boots"))) {
            var dye = stack.get(DataComponents.DYED_COLOR);
            return 1_000_000 + (dye == null ? 0 : (dye.red() << 16) | (dye.green() << 8) | dye.blue());
        }
        Integer block = BLOCK_PACKED.get(key);
        if (block != null) return block;
        for (Map.Entry<Integer, String> e : ITEM_NAMES.entrySet()) {
            if (e.getValue().equals(key)) return e.getKey() * 100;
        }
        return 0;
    }

    /** The Minestom stack for a recorded item number; slot is 1 boots, 2 legs, 3 chest, 4 helmet for leather. */
    public static ItemStack itemFromPacked(int packed, int slot) {
        if (packed <= 0) return ItemStack.AIR;
        String name;
        if (packed >= 1_000_000) {
            String[] leather = {null, "leather_boots", "leather_leggings", "leather_chestplate", "leather_helmet"};
            name = slot >= 1 && slot <= 4 ? leather[slot] : "leather_chestplate";
        } else {
            int id = packed / 100, data = packed % 100;
            // Prefer the explicit item table: LegacyBlocks.name returns a fallback "stone" for ids it does not map.
            name = ITEM_NAMES.get(id);
            if (name == null) name = LegacyBlocks.name(id, data);
        }
        if (name == null) return ItemStack.AIR;
        try {
            Material m = Material.fromKey("minecraft:" + name);
            if (m == null) return ItemStack.AIR;
            ItemStack stack = ItemStack.of(m);
            return packed > 1_000_000 ? stack.with(DataComponents.DYED_COLOR, TextColor.color(packed - 1_000_000)) : stack;
        } catch (Throwable t) {
            return ItemStack.AIR;
        }
    }

    /** Convenience: a block item's material by legacy id+data. */
    public static Material materialFromLegacy(int id, int data) {
        Block b = blockFromLegacy(id, data);
        return b.air() ? null : b.registry().material();
    }

    private static int legacyData(Block block, int id, int base) {
        String n = block.name();
        if (n.startsWith("minecraft:")) n = n.substring("minecraft:".length());
        switch (id) {
            case 53: case 67: case 108: case 109: case 114: case 128:
            case 134: case 135: case 136: case 156: case 163: case 164: case 180: {
                int d = facingIndex(block, new String[]{"east", "west", "south", "north"});
                if ("top".equals(block.getProperty("half"))) d |= 4;
                return d;
            }
            case 44: case 126: case 182:
                return (base & 7) | ("top".equals(block.getProperty("type")) ? 8 : 0);
            case 17: case 162: {
                if ((base & 12) == 12) return base;
                String axis = block.getProperty("axis");
                if ("x".equals(axis)) return (base & 3) | 4;
                if ("z".equals(axis)) return (base & 3) | 8;
                return base & 3;
            }
            case 18: case 161:
                return base | ("true".equals(block.getProperty("persistent")) ? 4 : 0);
            case 50: case 75: case 76:
                if (n.endsWith("wall_torch")) return facingIndex(block, new String[]{"east", "west", "south", "north"}) + 1;
                return 5;
            case 63: case 176:
                return parseInt(block.getProperty("rotation"), 0) & 15;
            case 68: case 177:
                return wallFacing(block);
            case 26: {
                int d = facingIndex(block, new String[]{"south", "west", "north", "east"});
                if ("head".equals(block.getProperty("part"))) {
                    d |= 8;
                    if ("true".equals(block.getProperty("occupied"))) d |= 4;
                }
                return d;
            }
            case 54: case 61: case 62: case 130: case 146:
                return chestFacing(block);
            case 65:
                return facingIndex(block, new String[]{"north", "south", "west", "east"}) + 2;
            case 86: case 91: case 145:
                return facingIndex(block, new String[]{"south", "west", "north", "east"});
            case 96: case 167: {
                int d = facingIndex(block, new String[]{"north", "south", "west", "east"});
                if ("true".equals(block.getProperty("open"))) d |= 4;
                if ("top".equals(block.getProperty("half"))) d |= 8;
                return d;
            }
            case 107: case 183: case 184: case 185: case 186: case 187: {
                int d = facingIndex(block, new String[]{"south", "west", "north", "east"});
                if ("true".equals(block.getProperty("open"))) d |= 4;
                if ("true".equals(block.getProperty("powered"))) d |= 8;
                return d;
            }
            case 64: case 71: case 193: case 194: case 195: case 196: case 197: {
                if ("upper".equals(block.getProperty("half"))) {
                    int d = 8;
                    if ("right".equals(block.getProperty("hinge"))) d |= 1;
                    if ("true".equals(block.getProperty("powered"))) d |= 2;
                    return d;
                }
                int d = facingIndex(block, new String[]{"east", "south", "west", "north"});
                if ("true".equals(block.getProperty("open"))) d |= 4;
                return d;
            }
            case 106: {
                int d = 0;
                if ("true".equals(block.getProperty("south"))) d |= 1;
                if ("true".equals(block.getProperty("west"))) d |= 2;
                if ("true".equals(block.getProperty("north"))) d |= 4;
                if ("true".equals(block.getProperty("east"))) d |= 8;
                return d;
            }
            default:
                return base;
        }
    }

    private static int chestFacing(Block block) {
        String f = block.getProperty("facing");
        if (f == null) return 2;
        switch (f) {
            case "south": return 3;
            case "west": return 4;
            case "east": return 5;
            default: return 2;
        }
    }

    private static int wallFacing(Block block) {
        String f = block.getProperty("facing");
        if (f == null) return 2;
        switch (f) {
            case "south": return 3;
            case "west": return 4;
            case "east": return 5;
            default: return 2;
        }
    }

    private static int facingIndex(Block block, String[] order) {
        String f = block.getProperty("facing");
        for (int i = 0; i < order.length; i++) if (order[i].equals(f)) return i;
        return 0;
    }

    private static int parseInt(String s, int fallback) {
        try { return s == null ? fallback : Integer.parseInt(s); }
        catch (NumberFormatException e) { return fallback; }
    }
}
