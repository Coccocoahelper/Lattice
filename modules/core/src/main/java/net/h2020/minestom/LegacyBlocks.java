package net.h2020.minestom;

import net.minestom.server.instance.block.Block;

/**
 * Translates 1.8 numeric block ids + data nibbles into modern Minestom blocks, including the block-state properties
 * that live in the nibble: stairs facing/half, slab half, log axis, torch wall facing, bed half/facing, door
 * facing/hinge, wool colour, and the rest of the legacy metadata table.
 *
 * <p>The slime maps are 1.8.9 captures: a section stores one byte per block (an id) plus a nibble (its data). Modern
 * Minecraft has no numeric ids at all - blocks are named - so every legacy id has to be named, and every data value
 * the maps actually use has to be converted into modern properties. Anything else falls back to stone so a world
 * still stands up, and {@link #unknown} counts what was not covered so it is visible rather than silent.
 */
public final class LegacyBlocks {

    private static final String[] COLOURS = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"
    };
    private static final String[] WOODS = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak"};
    private static final String[] FACING_4 = {"east", "west", "south", "north"};       // stairs data 0..3
    private static final String[] DOOR_4 = {"east", "south", "west", "north"};         // door data 0..3
    private static final String[] BED_4 = {"south", "west", "north", "east"};          // bed data 0..3
    private static final String[] CHEST_6 = {"north", "north", "north", "south", "west", "east"};
    private static final String[] DIR_6 = {"down", "up", "north", "south", "west", "east"};
    private static final String[] ANVIL_4 = {"south", "west", "north", "east"};        // anvil/pumpkin data 0..3

    /** Legacy ids that had no mapping, for a diagnostic. */
    public static int unknown;

    private static final Block[] CACHE = new Block[4096];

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
            case 3: return d == 1 ? "coarse_dirt" : d == 2 ? "podzol" : "dirt";
            case 4: return "cobblestone";
            case 5: return planks(d);
            case 6: return sapling(d);
            case 7: return "bedrock";
            case 8: return "water";
            case 9: return "water";
            case 10: return "lava";
            case 11: return "lava";
            case 12: return d == 1 ? "red_sand" : "sand";
            case 13: return "gravel";
            case 14: return "gold_ore";
            case 15: return "iron_ore";
            case 16: return "coal_ore";
            case 17: return log(d, false);
            case 18: return leaves(d, 0);
            case 19: return d == 1 ? "wet_sponge" : "sponge";
            case 20: return "glass";
            case 21: return "lapis_ore";
            case 22: return "lapis_block";
            case 23: return "dispenser";
            case 24: return sandstone(d);
            case 25: return "note_block";
            case 26: return "white_bed";                            // colour follows the team, not the capture
            case 27: return "powered_rail";
            case 28: return "detector_rail";
            case 29: return "sticky_piston";
            case 30: return "cobweb";
            case 31: return d == 0 ? "dead_bush" : d == 2 ? "fern" : "short_grass";
            case 32: return "dead_bush";
            case 33: return "piston";
            case 34: return "piston_head";
            case 35: return COLOURS[d] + "_wool";
            case 36: return "moving_piston";
            case 37: return "dandelion";
            case 38: return redFlower(d);
            case 39: return "brown_mushroom";
            case 40: return "red_mushroom";
            case 41: return "gold_block";
            case 42: return "iron_block";
            case 43: return doubleSlab(d);
            case 44: return slab(d);
            case 45: return "bricks";
            case 46: return "tnt";
            case 47: return "bookshelf";
            case 48: return "mossy_cobblestone";
            case 49: return "obsidian";
            case 50: return torch(d);
            case 51: return "fire";
            case 52: return "spawner";
            case 53: return "oak_stairs";
            case 54: return "chest";
            case 55: return "redstone_wire";
            case 56: return "diamond_ore";
            case 57: return "diamond_block";
            case 58: return "crafting_table";
            case 59: return "wheat";
            case 60: return "farmland";
            case 61: return "furnace";
            case 62: return "furnace";
            case 63: return "oak_sign";
            case 64: return "oak_door";
            case 65: return "ladder";
            case 66: return "rail";
            case 67: return "cobblestone_stairs";
            case 68: return "oak_wall_sign";
            case 69: return "lever";
            case 70: return "stone_pressure_plate";
            case 71: return "iron_door";
            case 72: return "oak_pressure_plate";
            case 73: return "redstone_ore";
            case 74: return "redstone_ore";
            case 75: return redstoneTorch(d, false);
            case 76: return redstoneTorch(d, true);
            case 77: return "stone_button";
            case 78: return "snow";
            case 79: return "ice";
            case 80: return "snow_block";
            case 81: return "cactus";
            case 82: return "clay";
            case 83: return "sugar_cane";
            case 84: return "jukebox";
            case 85: return "oak_fence";
            case 86: return "carved_pumpkin";                       // the plain one came later
            case 87: return "netherrack";
            case 88: return "soul_sand";
            case 89: return "glowstone";
            case 90: return "nether_portal";
            case 91: return "jack_o_lantern";
            case 92: return "cake";
            case 93: return "repeater";
            case 94: return "repeater";
            case 95: return COLOURS[d] + "_stained_glass";
            case 96: return "oak_trapdoor";
            case 97: return monsterEgg(d);
            case 98: return stoneBricks(d);
            case 99: return d == 10 || d == 15 ? "mushroom_stem" : "brown_mushroom_block";
            case 100: return d == 10 || d == 15 ? "mushroom_stem" : "red_mushroom_block";
            case 101: return "iron_bars";
            case 102: return "glass_pane";
            case 103: return "melon";
            case 104: return "pumpkin_stem";
            case 105: return "melon_stem";
            case 106: return "vine";
            case 107: return "oak_fence_gate";
            case 108: return "brick_stairs";
            case 109: return "stone_brick_stairs";
            case 110: return "mycelium";
            case 111: return "lily_pad";
            case 112: return "nether_bricks";
            case 113: return "nether_brick_fence";
            case 114: return "nether_brick_stairs";
            case 115: return "nether_wart";
            case 116: return "enchanting_table";
            case 117: return "brewing_stand";
            case 118: return (d & 3) == 0 ? "cauldron" : "water_cauldron";
            case 119: return "end_portal";
            case 120: return "end_portal_frame";
            case 121: return "end_stone";
            case 122: return "dragon_egg";
            case 123: return "redstone_lamp";
            case 124: return "redstone_lamp";
            case 125: return planks(d);
            case 126: return woodSlab(d);
            case 127: return "cocoa";
            case 128: return "sandstone_stairs";
            case 129: return "emerald_ore";
            case 130: return "ender_chest";
            case 131: return "tripwire_hook";
            case 132: return "tripwire";
            case 133: return "emerald_block";
            case 134: return "spruce_stairs";
            case 135: return "birch_stairs";
            case 136: return "jungle_stairs";
            case 137: return "command_block";
            case 138: return "beacon";
            case 139: return d == 1 ? "mossy_cobblestone_wall" : "cobblestone_wall";
            case 140: return "flower_pot";
            case 141: return "carrots";
            case 142: return "potatoes";
            case 143: return "oak_button";
            case 144: return (d & 7) >= 2 && (d & 7) <= 5 ? "skeleton_wall_skull" : "skeleton_skull";
            case 145: return anvil(d);
            case 146: return "trapped_chest";
            case 147: return "light_weighted_pressure_plate";
            case 148: return "heavy_weighted_pressure_plate";
            case 149: return "comparator";
            case 150: return "comparator";
            case 151: return "daylight_detector";
            case 152: return "redstone_block";
            case 153: return "nether_quartz_ore";
            case 154: return "hopper";
            case 155: return quartz(d);
            case 156: return "quartz_stairs";
            case 157: return "activator_rail";
            case 158: return "dropper";
            case 159: return COLOURS[d] + "_terracotta";
            case 160: return COLOURS[d] + "_stained_glass_pane";
            case 161: return leaves(d, 1);
            case 162: return log(d, true);
            case 163: return "acacia_stairs";
            case 164: return "dark_oak_stairs";
            case 165: return "slime_block";
            case 166: return "barrier";
            case 167: return "iron_trapdoor";
            case 168: return prismarine(d);
            case 169: return "sea_lantern";
            case 170: return "hay_block";
            case 171: return COLOURS[d] + "_carpet";
            case 172: return "terracotta";
            case 173: return "coal_block";
            case 174: return "packed_ice";
            case 175: return doublePlant(d);
            case 176: return "white_banner";
            case 177: return "white_wall_banner";
            case 178: return "daylight_detector";
            case 179: return redSandstone(d);
            case 180: return "red_sandstone_stairs";
            case 181: return (d & 8) != 0 ? "smooth_red_sandstone" : "red_sandstone";
            case 182: return "red_sandstone_slab";
            case 183: return "spruce_fence_gate";
            case 184: return "birch_fence_gate";
            case 185: return "jungle_fence_gate";
            case 186: return "dark_oak_fence_gate";
            case 187: return "acacia_fence_gate";
            case 188: return "spruce_fence";
            case 189: return "birch_fence";
            case 190: return "jungle_fence";
            case 191: return "dark_oak_fence";
            case 192: return "acacia_fence";
            case 193: return "spruce_door";
            case 194: return "birch_door";
            case 195: return "jungle_door";
            case 196: return "acacia_door";
            case 197: return "dark_oak_door";
            case 251: return "white_wool";                          // stained wool alias
            default:
                unknown++;
                return "stone";
        }
    }

    /**
     * The Minestom block for a legacy id + data, with the properties the data nibble selects. Air for id 0.
     */
    public static Block block(int id, int data) {
        if (id == 0) return Block.AIR;
        int d = data & 0x0F;
        int key = (id << 4) | d;
        Block cached = CACHE[key];
        if (cached != null) return cached;
        String n = name(id, d);
        if (n == null) return Block.AIR;
        Block b;
        try {
            b = Block.fromKey("minecraft:" + n);
        } catch (Throwable t) {
            b = null;
        }
        if (b == null) return Block.AIR;
        try { b = applyState(b, id, d); }
        catch (RuntimeException ignored) { }                    // old worlds hold data values their block never used
        CACHE[key] = b;
        return b;
    }

    /** Apply the legacy data nibble to the modern block's properties. */
    private static Block applyState(Block b, int id, int d) {
        switch (id) {
            // stairs: facing 0=east,1=west,2=south,3=north; bit 4 = upside down
            case 53: case 67: case 108: case 109: case 114: case 128:
            case 134: case 135: case 136: case 156: case 163: case 164: case 180:
                b = set(b, "facing", FACING_4[d & 3]);
                b = set(b, "half", (d & 4) != 0 ? "top" : "bottom");
                return b;

            // slabs: bit 8 = upper half
            case 44:
            case 126:
            case 182:
                return set(b, "type", (d & 8) != 0 ? "top" : "bottom");

            // logs: bits 2-3 select axis x / z / none (all-bark), otherwise y
            case 17:
            case 162:
                if ((d & 12) == 12) return b;                    // <wood>_wood, default axis
                return set(b, "axis", (d & 4) != 0 ? "x" : (d & 8) != 0 ? "z" : "y");

            // leaves: bit 4 = persistent
            case 18:
            case 161:
                return set(b, "persistent", (d & 4) != 0 ? "true" : "false");

            case 50: {                                              // torch / wall torch
                if (d >= 1 && d <= 4) return set(b, "facing", FACING_4[d - 1]);
                return b;
            }
            case 75:
            case 76: {                                              // redstone torch on/off
                if (d >= 1 && d <= 4) b = set(b, "facing", FACING_4[d - 1]);
                return set(b, "lit", id == 76 ? "true" : "false");
            }
            case 86:                                                // pumpkin facing 0..3
                return set(b, "facing", ANVIL_4[d & 3]);
            case 91:                                                // jack o'lantern facing 0..3
                return set(b, "facing", ANVIL_4[d & 3]);
            case 145:                                               // anvil facing 0..3
                return set(b, "facing", ANVIL_4[d & 3]);

            case 26:                                                // bed: facing 0..3, bit 8 head, bit 4 occupied(head)
                b = set(b, "facing", BED_4[d & 3]);
                b = set(b, "part", (d & 8) != 0 ? "head" : "foot");
                return set(b, "occupied", (d & 12) == 12 ? "true" : "false");

            case 54: case 61: case 62: case 130: case 146:          // chest / furnace / ender chest
                b = set(b, "facing", CHEST_6[d & 7]);
                if (id == 61 || id == 62) b = set(b, "lit", id == 62 || (d & 8) != 0 ? "true" : "false");
                return b;

            case 63:                                                // standing sign rotation
                return set(b, "rotation", String.valueOf(d));
            case 68:                                                // wall sign facing 2..5
                return set(b, "facing", CHEST_6[d & 7]);
            case 176:                                               // standing banner rotation
                return set(b, "rotation", String.valueOf(d));
            case 177:                                               // wall banner facing 2..5
                return set(b, "facing", CHEST_6[d & 7]);

            case 64: case 71: case 193: case 194: case 195: case 196: case 197: { // doors
                boolean upper = (d & 8) != 0;
                if (!upper) {
                    b = set(b, "half", "lower");
                    b = set(b, "facing", DOOR_4[d & 3]);
                    b = set(b, "hinge", "left");
                    b = set(b, "open", (d & 4) != 0 ? "true" : "false");
                    return set(b, "powered", "false");
                }
                b = set(b, "half", "upper");
                b = set(b, "facing", "north");                      // patched from the lower half by the loader
                b = set(b, "hinge", (d & 1) != 0 ? "right" : "left");
                b = set(b, "open", "false");
                return set(b, "powered", (d & 2) != 0 ? "true" : "false");
            }

            case 65: {                                              // ladder facing 2..5
                int f = d & 7;
                return f >= 2 && f <= 5 ? set(b, "facing", CHEST_6[f]) : b;
            }

            case 8: case 9: case 10: case 11:                       // 0 still, 1..7 flowing out, 8 and more falling
                return set(b, "level", String.valueOf(d));

            case 99: case 100: {                                    // caps 1..9 from north west to south east, 14 all round
                boolean cap = d >= 1 && d <= 9, all = d == 14 || d == 15;
                b = set(b, "up", String.valueOf(all || cap));
                b = set(b, "down", String.valueOf(all));
                b = set(b, "north", String.valueOf(all || d == 10 || cap && d <= 3));
                b = set(b, "south", String.valueOf(all || d == 10 || cap && d >= 7));
                b = set(b, "west", String.valueOf(all || d == 10 || cap && d % 3 == 1));
                return set(b, "east", String.valueOf(all || d == 10 || cap && d % 3 == 0));
            }
            case 118:                                               // cauldron, a third per step
                return set(b, "level", String.valueOf(d & 3));

            case 96: case 167: {                                    // trapdoor: north, south, west, east, bit 4 open, bit 8 top
                b = set(b, "facing", DIR_6[(d & 3) + 2]);
                b = set(b, "half", (d & 8) != 0 ? "top" : "bottom");
                return set(b, "open", (d & 4) != 0 ? "true" : "false");
            }

            case 69: {                                              // lever face/facing/powered
                b = lever(b, d & 7);
                return set(b, "powered", (d & 8) != 0 ? "true" : "false");
            }
            case 77: case 143: {                                    // buttons face/facing/powered
                b = button(b, d & 7);
                return set(b, "powered", (d & 8) != 0 ? "true" : "false");
            }

            case 55:                                                // redstone wire power
                return set(b, "power", String.valueOf(d));

            case 66: case 27: case 28: case 157:                    // rails: shape 0..9, powered bit 8
                return rail(b, d);

            case 93: case 94: {                                     // repeater: facing 0..3, delay = (d>>2)+1, powered
                b = set(b, "facing", BED_4[d & 3]);
                b = set(b, "delay", String.valueOf(((d >> 2) & 3) + 1));
                return set(b, "powered", id == 94 ? "true" : "false");
            }
            case 149: case 150: {                                   // comparator: facing 0..3, bit 4 subtract, bit 8 powered
                b = set(b, "facing", BED_4[d & 3]);
                b = set(b, "mode", (d & 4) != 0 ? "subtract" : "compare");
                return set(b, "powered", id == 150 || (d & 8) != 0 ? "true" : "false");
            }

            case 78:                                                // snow layers 0..7 -> 1..8
                return set(b, "layers", String.valueOf((d & 7) + 1));

            case 59: case 141: case 142:                            // wheat/carrots/potatoes age 0..7
                return set(b, "age", String.valueOf(d & 7));
            case 60:                                                // farmland moisture
                return set(b, "moisture", String.valueOf(d & 7));
            case 104: case 105:                                     // stems age 0..7
                return set(b, "age", String.valueOf(d & 7));
            case 115:                                               // nether wart age 0..3
                return set(b, "age", String.valueOf(d & 3));
            case 127:                                               // cocoa: facing 0..3, age from bit 4
                b = set(b, "facing", BED_4[d & 3]);
                return set(b, "age", String.valueOf(Math.min(2, d >> 2)));

            case 106: {                                             // vine: 1=south,2=west,4=north,8=east
                b = set(b, "south", (d & 1) != 0 ? "true" : "false");
                b = set(b, "west", (d & 2) != 0 ? "true" : "false");
                b = set(b, "north", (d & 4) != 0 ? "true" : "false");
                return set(b, "east", (d & 8) != 0 ? "true" : "false");
            }

            case 107: case 183: case 184: case 185: case 186: case 187: { // fence gates
                b = set(b, "facing", BED_4[d & 3]);
                b = set(b, "open", (d & 4) != 0 ? "true" : "false");
                b = set(b, "powered", (d & 8) != 0 ? "true" : "false");
                return b;
            }

            case 131: {                                             // tripwire hook: facing 0..3, attached bit 4, powered bit 8
                b = set(b, "facing", BED_4[d & 3]);
                b = set(b, "attached", (d & 4) != 0 ? "true" : "false");
                return set(b, "powered", (d & 8) != 0 ? "true" : "false");
            }
            case 132: {                                             // tripwire: powered bit 1, attached bit 4, cut bit 8
                b = set(b, "powered", (d & 1) != 0 ? "true" : "false");
                b = set(b, "disarmed", (d & 8) != 0 ? "true" : "false");
                return set(b, "attached", (d & 4) != 0 ? "true" : "false");
            }
            case 147: case 148:                                     // weighted plates count
                return set(b, "power", String.valueOf(d));
            case 70: case 72:                                       // pressure plates: powered bit 1
                return set(b, "powered", (d & 1) != 0 ? "true" : "false");

            case 120:                                               // end portal frame: facing 0..3, eye bit 4
                b = set(b, "facing", ANVIL_4[d & 3]);
                return set(b, "eye", (d & 4) != 0 ? "true" : "false");

            case 155:                                               // quartz: 2/3/4 are pillar axis y/x/z
                if ((d & 7) == 2) return set(b, "axis", "y");
                if ((d & 7) == 3) return set(b, "axis", "x");
                if ((d & 7) == 4) return set(b, "axis", "z");
                return b;

            case 170:                                               // hay bale axis
                int a = d & 12;
                return set(b, "axis", a == 4 ? "x" : a == 8 ? "z" : "y");

            case 175:                                               // double plant half
                return set(b, "half", (d & 8) != 0 ? "upper" : "lower");

            case 123: case 124:                                     // redstone lamp lit
                return set(b, "lit", id == 124 ? "true" : "false");

            case 73: case 74:                                       // redstone ore lit
                return set(b, "lit", id == 74 ? "true" : "false");

            case 151: case 178:                                     // daylight detector power / inverted
                b = set(b, "power", String.valueOf(d));
                return set(b, "inverted", id == 178 ? "true" : "false");

            case 154: {                                             // hopper: facing bits 0..2, bit 8 disabled
                b = set(b, "facing", DIR_6[d & 7]);
                return set(b, "enabled", (d & 8) == 0 ? "true" : "false");
            }
            case 23: case 158: {                                    // dispenser / dropper: facing 0..5
                b = set(b, "facing", DIR_6[d & 7]);
                return set(b, "triggered", (d & 8) != 0 ? "true" : "false");
            }
            case 29: case 33: {                                     // piston: facing 0..5, extended bit 8
                b = set(b, "facing", DIR_6[d & 7]);
                return set(b, "extended", (d & 8) != 0 ? "true" : "false");
            }
            case 34: {                                              // piston head: facing 0..5, sticky bit 8
                b = set(b, "facing", DIR_6[d & 7]);
                return set(b, "type", (d & 8) != 0 ? "sticky" : "normal");
            }
            case 36: {                                              // moving piston
                return set(b, "facing", DIR_6[d & 7]);
            }
            case 144: {                                             // skull: 1 up, 2..5 wall facing
                if ((d & 7) >= 2 && (d & 7) <= 5) return set(b, "facing", DIR_6[d & 7]);
                return b;
            }
            case 117: {                                             // brewing stand bottles bits 1..3
                b = set(b, "has_bottle_0", (d & 1) != 0 ? "true" : "false");
                b = set(b, "has_bottle_1", (d & 2) != 0 ? "true" : "false");
                return set(b, "has_bottle_2", (d & 4) != 0 ? "true" : "false");
            }
            case 90:                                                // nether portal axis: 1 x, 2 z
                return set(b, "axis", d == 2 ? "z" : "x");
            default:
                return b;
        }
    }

    private static Block set(Block b, String key, String value) {
        if (b.getProperty(key) == null) return b;
        try {
            return b.withProperty(key, value);
        } catch (IllegalArgumentException t) {
            return b;
        }
    }

    private static Block lever(Block b, int f) {
        switch (f) {
            case 0: b = set(b, "face", "ceiling"); return set(b, "facing", "east");
            case 1: b = set(b, "face", "wall"); return set(b, "facing", "east");
            case 2: b = set(b, "face", "wall"); return set(b, "facing", "west");
            case 3: b = set(b, "face", "wall"); return set(b, "facing", "south");
            case 4: b = set(b, "face", "wall"); return set(b, "facing", "north");
            case 5: b = set(b, "face", "floor"); return set(b, "facing", "north");
            case 6: b = set(b, "face", "floor"); return set(b, "facing", "east");
            default: b = set(b, "face", "ceiling"); return set(b, "facing", "south");
        }
    }

    private static Block button(Block b, int f) {
        // 1.8 button data: 0 down? 1 east wall, 2 west wall, 3 south wall, 4 north wall, 5 up, 6 floor?
        switch (f) {
            case 0: b = set(b, "face", "ceiling"); return set(b, "facing", "north");
            case 1: b = set(b, "face", "wall"); return set(b, "facing", "east");
            case 2: b = set(b, "face", "wall"); return set(b, "facing", "west");
            case 3: b = set(b, "face", "wall"); return set(b, "facing", "south");
            case 4: b = set(b, "face", "wall"); return set(b, "facing", "north");
            case 5: b = set(b, "face", "floor"); return set(b, "facing", "north");
            default: b = set(b, "face", "floor"); return set(b, "facing", "east");
        }
    }

    private static Block rail(Block b, int d) {
        String[] shapes = {
                "north_south", "east_west", "ascending_east", "ascending_west", "ascending_north", "ascending_south",
                "south_east", "south_west", "north_west", "north_east"
        };
        boolean plain = b.getProperty("powered") == null;           // only plain rails have curves, in the same bits
        int s = plain ? d : d & 7;
        b = set(b, "shape", shapes[s <= 9 ? s : 0]);
        if (!plain) b = set(b, "powered", (d & 8) != 0 ? "true" : "false");
        return b;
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

    private static String wood(int index) {
        return index >= 0 && index < WOODS.length ? WOODS[index] : "oak";
    }

    private static String planks(int d) {
        return wood(d & 7) + "_planks";
    }

    private static String sapling(int d) {
        return wood(d & 7) + "_sapling";
    }

    private static String log(int d, boolean second) {
        String wood;
        if (!second) {
            wood = WOODS[d & 3];
        } else {
            wood = (d & 1) == 0 ? "acacia" : "dark_oak";
        }
        return wood + ((d & 12) == 12 ? "_wood" : "_log");
    }

    private static String leaves(int d, int kind) {
        String wood;
        if (kind == 0) {
            wood = WOODS[d & 3];
        } else {
            wood = (d & 1) == 0 ? "acacia" : "dark_oak";
        }
        return wood + "_leaves";
    }

    private static String sandstone(int d) {
        switch (d & 7) {
            case 1: return "chiseled_sandstone";
            case 2: return "cut_sandstone";
            default: return "sandstone";
        }
    }

    private static String redSandstone(int d) {
        switch (d & 7) {
            case 1: return "chiseled_red_sandstone";
            case 2: return "cut_red_sandstone";
            default: return "red_sandstone";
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
        if (d == 9) return "smooth_sandstone";
        if (d == 15) return "smooth_quartz";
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
        return wood(d & 7) + "_slab";
    }

    private static String stoneBricks(int d) {
        switch (d & 3) {
            case 1: return "mossy_stone_bricks";
            case 2: return "cracked_stone_bricks";
            case 3: return "chiseled_stone_bricks";
            default: return "stone_bricks";
        }
    }

    private static String monsterEgg(int d) {
        switch (d & 7) {
            case 1: return "infested_cobblestone";
            case 2: return "infested_stone_bricks";
            case 3: return "infested_mossy_stone_bricks";
            case 4: return "infested_cracked_stone_bricks";
            case 5: return "infested_chiseled_stone_bricks";
            default: return "infested_stone";
        }
    }

    private static String quartz(int d) {
        switch (d & 7) {
            case 1: return "chiseled_quartz_block";
            case 2: case 3: case 4: return "quartz_pillar";
            default: return "quartz_block";
        }
    }

    private static String prismarine(int d) {
        switch (d & 3) {
            case 1: return "prismarine_bricks";
            case 2: return "dark_prismarine";
            default: return "prismarine";
        }
    }

    private static String doublePlant(int d) {
        switch (d & 7) {
            case 1: return "lilac";
            case 2: return "tall_grass";
            case 3: return "large_fern";
            case 4: return "rose_bush";
            case 5: return "peony";
            default: return "sunflower";
        }
    }

    private static String torch(int d) {
        return d >= 1 && d <= 4 ? "wall_torch" : "torch";
    }

    private static String redstoneTorch(int d, boolean lit) {
        return d >= 1 && d <= 4 ? "redstone_wall_torch" : "redstone_torch";
    }

    private static String anvil(int d) {
        int damage = (d >> 2) & 3;
        return damage == 1 ? "chipped_anvil" : damage >= 2 ? "damaged_anvil" : "anvil";
    }

    private static String redFlower(int d) {
        switch (d & 15) {
            case 1: return "blue_orchid";
            case 2: return "allium";
            case 3: return "azure_bluet";
            case 4: return "red_tulip";
            case 5: return "orange_tulip";
            case 6: return "white_tulip";
            case 7: return "pink_tulip";
            case 8: return "oxeye_daisy";
            default: return "poppy";
        }
    }
}
