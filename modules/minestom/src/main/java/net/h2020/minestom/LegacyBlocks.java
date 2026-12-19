package net.h2020.minestom;

/**
 * Translates 1.8 numeric block ids + data nibbles into modern block names.
 *
 * <p>The slime maps are 1.8.9 captures: a section stores one byte per block (an id) plus a nibble (its data). Modern
 * Minecraft has no numeric ids at all - blocks are named - so every legacy id has to be named. This covers the ids the
 * Bed Wars captures actually use (the histogram over one arena: stone, quartz, stained clay, wool, stone bricks, clay,
 * slabs, stairs, leaves, glass, beds, chests and a few dozen more); anything else falls back to stone so a world still
 * stands up, and {@link #unknown} counts what was not covered so it is visible rather than silent.
 */
public final class LegacyBlocks {

    private static final String[] COLOURS = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"
    };

    /** Legacy ids that had no mapping, for a diagnostic. */
    public static int unknown;

    private LegacyBlocks() { }

    /**
     * The modern block name for a legacy id + data, or null for air.
     *
     * @param id   legacy block id (0-255)
     * @param data legacy data nibble (0-15)
     */
    public static String name(int id, int data) {
        int d = data & 0x0F;
        switch (id) {
            case 0: return null;                                    // air
            case 1: return stone(d);
            case 2: return "grass_block";
            case 3: return "dirt";
            case 4: return "cobblestone";
            case 5: return planks(d);
            case 15: return "iron_ore";
            case 16: return "coal_ore";
            case 17: return log(d);
            case 20: return "glass";
            case 18: return leaves(d, "oak_leaves");
            case 24: return sandstone(d);
            case 26: return "white_bed";                            // colour follows the team, not the capture
            case 31: return "short_grass";
            case 35: return COLOURS[d] + "_wool";
            case 41: return "gold_block";
            case 42: return "iron_block";
            case 43: return doubleSlab(d);
            case 44: return slab(d);
            case 45: return "bricks";
            case 48: return "mossy_cobblestone";
            case 49: return "obsidian";
            case 50: return "torch";
            case 53: return "oak_stairs";
            case 54: return "chest";
            case 56: return "diamond_ore";
            case 57: return "diamond_block";
            case 58: return "crafting_table";
            case 61: return "furnace";
            case 65: return "ladder";
            case 67: return "cobblestone_stairs";
            case 78: return "snow";
            case 79: return "ice";
            case 80: return "snow_block";
            case 81: return "cactus";
            case 82: return "clay";
            case 85: return "oak_fence";
            case 89: return "glowstone";
            case 95: return COLOURS[d] + "_stained_glass";
            case 98: return stoneBricks(d);
            case 106: return "vine";
            case 109: return "stone_brick_stairs";
            case 112: return "nether_bricks";
            case 116: return "enchanting_table";
            case 118: return "cauldron";
            case 120: return "end_portal_frame";
            case 121: return "end_stone";
            case 125: return planks(d);
            case 126: return woodSlab(d);
            case 128: return "sandstone_stairs";
            case 130: return "ender_chest";
            case 133: return "emerald_block";
            case 134: return "spruce_stairs";
            case 136: return "jungle_stairs";
            case 139: return "cobblestone_wall";
            case 145: return d == 1 ? "chipped_anvil" : d == 2 ? "damaged_anvil" : "anvil";
            case 152: return "redstone_block";
            case 153: return "quartz_ore";
            case 155: return quartz(d);
            case 156: return "quartz_stairs";
            case 159: return COLOURS[d] + "_terracotta";
            case 160: return COLOURS[d] + "_stained_glass_pane";
            case 161: return leaves(d, "acacia_leaves");
            case 166: return "barrier";
            case 168: return "prismarine";
            case 171: return COLOURS[d] + "_carpet";
            case 172: return "terracotta";
            case 173: return "coal_block";
            case 191: return "dark_oak_fence";
            case 251: return "white_wool";                          // stained wool alias
            default:
                unknown++;
                return "stone";
        }
    }

    private static String stone(int d) {
        switch (d) {
            case 1: return "granite";
            case 2: return "polished_granite";
            case 3: return "diorite";
            case 4: return "polished_diorite";
            case 5: return "andesite";
            case 6: return "polished_andesite";
            default: return "stone";
        }
    }

    private static String planks(int d) {
        switch (d & 7) {
            case 1: return "spruce_planks";
            case 2: return "birch_planks";
            case 3: return "jungle_planks";
            case 4: return "acacia_planks";
            case 5: return "dark_oak_planks";
            default: return "oak_planks";
        }
    }

    private static String log(int d) {
        switch (d & 3) {
            case 1: return "spruce_log";
            case 2: return "birch_log";
            case 3: return "jungle_log";
            default: return "oak_log";
        }
    }

    private static String leaves(int d, String fallback) {
        switch (d & 3) {
            case 1: return fallback.replace("oak_leaves", "spruce_leaves").replace("acacia_leaves", "dark_oak_leaves");
            case 2: return fallback.replace("oak_leaves", "birch_leaves").replace("acacia_leaves", "dark_oak_leaves");
            case 3: return fallback.replace("oak_leaves", "jungle_leaves").replace("acacia_leaves", "dark_oak_leaves");
            default: return fallback;
        }
    }

    private static String sandstone(int d) {
        switch (d & 7) {
            case 1: return "chiseled_sandstone";
            case 2: return "smooth_sandstone";
            default: return "sandstone";
        }
    }

    private static String slab(int d) {
        switch (d & 7) {
            case 1: return "sandstone_slab";
            case 2: return "petrified_oak_slab";
            case 3: return "cobblestone_slab";
            case 4: return "brick_slab";
            case 5: return "stone_brick_slab";
            case 6: return "nether_brick_slab";
            case 7: return "quartz_slab";
            default: return "smooth_stone_slab";
        }
    }

    private static String doubleSlab(int d) {
        switch (d & 7) {
            case 1: return "sandstone";
            case 2: return "oak_planks";
            case 3: return "cobblestone";
            case 4: return "bricks";
            case 5: return "stone_bricks";
            case 6: return "nether_bricks";
            case 7: return "quartz_block";
            default: return "smooth_stone";
        }
    }

    private static String woodSlab(int d) {
        switch (d & 7) {
            case 1: return "spruce_slab";
            case 2: return "birch_slab";
            case 3: return "jungle_slab";
            case 4: return "acacia_slab";
            case 5: return "dark_oak_slab";
            default: return "oak_slab";
        }
    }

    private static String stoneBricks(int d) {
        switch (d & 3) {
            case 1: return "mossy_stone_bricks";
            case 2: return "cracked_stone_bricks";
            case 3: return "chiseled_stone_bricks";
            default: return "stone_bricks";
        }
    }

    private static String quartz(int d) {
        switch (d & 3) {
            case 1: return "chiseled_quartz_block";
            case 2: return "quartz_pillar";
            default: return "quartz_block";
        }
    }
}
