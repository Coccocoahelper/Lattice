package net.h2020.api.core;

import net.h2020.minestom.LegacyBlocks;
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
        return new int[]{packed / 100, packed % 100};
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
            return 1_000_000;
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
            return m == null ? ItemStack.AIR : ItemStack.of(m);
        } catch (Throwable t) {
            return ItemStack.AIR;
        }
    }

    /** Convenience: a block item's material by legacy id+data. */
    public static Material materialFromLegacy(int id, int data) {
        Block b = blockFromLegacy(id, data);
        return b.air() ? null : b.registry().material();
    }
}
