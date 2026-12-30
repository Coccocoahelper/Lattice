package net.h2020.minestom.via;

import net.minestom.server.instance.block.Block;
import net.minestom.server.item.Material;

import java.util.Map;

/**
 * Mapping of modern (26.4.1) block states and items to protocol 47 (Minecraft 1.8) numeric block/item ids.
 *
 * <p>The table and flattening rules are adapted from ViaVersion/ViaRewind's 1.8 mapping data
 * (ViaVersion/ViaRewind, GPL-3.0, RK_01/RaphiMC and contributors). Only the legacy 1.8 subset is kept.
 */
final class LegacyBlocks {

    private LegacyBlocks() { }

    /** Returns the protocol 47 global block state value: (blockId &lt;&lt; 4) | metadata. */
    static int legacyStateId(int modernStateId) {
        Block block = Block.fromStateId(modernStateId);
        if (block == null) return 0;
        return legacyBlock(block);
    }

    static int legacyBlock(Block block) {
        String name = block.key().value();
        return withState(name, block.properties(), byName(block));
    }

    private static boolean on(Map<String, String> p, String key) { return "true".equals(p.get(key)); }

    private static int number(Map<String, String> p, String key) {
        String v = p.get(key);
        return v == null ? 0 : Integer.parseInt(v);
    }

    /** down 0, up 1, north 2, south 3, west 4, east 5. */
    private static int six(Map<String, String> p) {
        return switch (String.valueOf(p.get("facing"))) {
            case "down" -> 0;
            case "up" -> 1;
            case "south" -> 3;
            case "west" -> 4;
            case "east" -> 5;
            default -> 2;
        };
    }

    /** south 0, west 1, north 2, east 3. */
    private static int four(Map<String, String> p) {
        return switch (String.valueOf(p.get("facing"))) {
            case "west" -> 1;
            case "north" -> 2;
            case "east" -> 3;
            default -> 0;
        };
    }

    /** What 1.8 keeps in the four data bits besides the kind; a chest without a direction is not drawn at all. */
    private static int withState(String name, Map<String, String> p, int packed) {
        int id = packed >> 4, meta = packed & 15;
        switch (id) {
            case 23, 158 -> meta = six(p) | (on(p, "triggered") ? 8 : 0);
            case 29, 33 -> meta = six(p) | (on(p, "extended") ? 8 : 0);
            case 34 -> meta = six(p) | ("sticky".equals(p.get("type")) ? 8 : 0);
            case 54, 130, 146, 65, 68, 177 -> meta = six(p);
            case 61 -> { meta = six(p); if (on(p, "lit")) id = 62; }
            case 154 -> meta = six(p) | ("false".equals(p.get("enabled")) ? 8 : 0);
            case 144 -> meta = name.contains("_wall_") ? six(p) : 1;
            case 176 -> {
                if (name.contains("_wall_")) { id = 177; meta = six(p); } else meta = number(p, "rotation");
            }
            case 63 -> meta = number(p, "rotation");
            case 26 -> meta = bedMeta(p);
            case 86, 91, 127 -> {
                meta = four(p);
                if (id == 127) meta |= number(p, "age") << 2;
            }
            case 120 -> meta = four(p) | (on(p, "eye") ? 4 : 0);
            case 131 -> meta = four(p) | (on(p, "attached") ? 4 : 0) | (on(p, "powered") ? 8 : 0);
            case 145 -> meta = four(p) | (name.startsWith("chipped") ? 4 : name.startsWith("damaged") ? 8 : 0);
            case 93 -> {
                meta = four(p) | (Math.max(1, number(p, "delay")) - 1) << 2;
                if (on(p, "powered")) id = 94;
            }
            case 149 -> {
                meta = four(p) | ("subtract".equals(p.get("mode")) ? 4 : 0) | (on(p, "powered") ? 8 : 0);
                if (on(p, "powered")) id = 150;
            }
            case 107, 183, 184, 185, 186, 187 -> meta = four(p) | (on(p, "open") ? 4 : 0) | (on(p, "powered") ? 8 : 0);
            case 64, 71, 193, 194, 195, 196, 197 -> {
                if ("upper".equals(p.get("half"))) {
                    meta = 8 | ("right".equals(p.get("hinge")) ? 1 : 0) | (on(p, "powered") ? 2 : 0);
                } else {
                    meta = (four(p) + 1 & 3) | (on(p, "open") ? 4 : 0);
                }
            }
            case 96, 167 -> meta = switch (String.valueOf(p.get("facing"))) {
                case "south" -> 1;
                case "west" -> 2;
                case "east" -> 3;
                default -> 0;
            } | (on(p, "open") ? 4 : 0) | ("top".equals(p.get("half")) ? 8 : 0);
            case 69 -> {
                boolean x = "x".equals(axis(p));
                meta = switch (String.valueOf(p.get("face"))) {
                    case "ceiling" -> x ? 0 : 7;
                    case "floor" -> x ? 6 : 5;
                    default -> sideways(p);
                } | (on(p, "powered") ? 8 : 0);
            }
            case 77, 143 -> meta = switch (String.valueOf(p.get("face"))) {
                case "ceiling" -> 0;
                case "floor" -> 5;
                default -> sideways(p);
            } | (on(p, "powered") ? 8 : 0);
            case 76 -> { if ("false".equals(p.get("lit"))) id = 75; }
            case 66, 27, 28, 157 -> {
                meta = switch (String.valueOf(p.get("shape"))) {
                    case "east_west" -> 1;
                    case "ascending_east" -> 2;
                    case "ascending_west" -> 3;
                    case "ascending_north" -> 4;
                    case "ascending_south" -> 5;
                    case "south_east" -> 6;
                    case "south_west" -> 7;
                    case "north_west" -> 8;
                    case "north_east" -> 9;
                    default -> 0;
                };
                if (id != 66 && on(p, "powered")) meta |= 8;
            }
            case 90 -> meta = "z".equals(p.get("axis")) ? 2 : 1;
            case 106 -> meta = (on(p, "south") ? 1 : 0) | (on(p, "west") ? 2 : 0) | (on(p, "north") ? 4 : 0) | (on(p, "east") ? 8 : 0);
            case 78 -> meta = Math.max(1, number(p, "layers")) - 1;
            case 51 -> meta = number(p, "age");
            case 59, 141, 142, 104, 105, 115, 81, 83 -> {
                meta = number(p, "age");
                if (name.startsWith("attached_")) meta = 7;
            }
            case 60 -> meta = number(p, "moisture");
            case 92 -> meta = number(p, "bites");
            case 118 -> meta = name.equals("water_cauldron") ? number(p, "level") : 0;
            case 117 -> meta = (on(p, "has_bottle_0") ? 1 : 0) | (on(p, "has_bottle_1") ? 2 : 0) | (on(p, "has_bottle_2") ? 4 : 0);
            case 9, 11 -> meta = number(p, "level");
            case 55, 147, 148 -> meta = number(p, "power");
            case 151 -> { meta = number(p, "power"); if (on(p, "inverted")) id = 178; }
            case 70, 72 -> meta = on(p, "powered") ? 1 : 0;
            case 123 -> { if (on(p, "lit")) id = 124; }
            case 84 -> meta = on(p, "has_record") ? 1 : 0;
            case 132 -> meta = (on(p, "powered") ? 1 : 0) | (on(p, "attached") ? 4 : 0) | (on(p, "disarmed") ? 8 : 0);
            case 155 -> { if (meta == 2) meta = switch (String.valueOf(p.get("axis"))) { case "x" -> 3; case "z" -> 4; default -> 2; }; }
            case 170 -> meta = axisMeta(p.get("axis"));
            case 17, 162 -> { if (name.endsWith("_wood")) meta |= 12; }
            case 175 -> { if ("upper".equals(p.get("half"))) meta = 8; }
            case 6 -> meta |= number(p, "stage") << 3;
            case 44, 126, 182 -> {
                if ("double".equals(p.get("type"))) {
                    id = id - 1;
                    meta &= 7;
                }
            }
            case 99, 100 -> {
                boolean up = on(p, "up"), down = on(p, "down"), n = on(p, "north"), s = on(p, "south"), w = on(p, "west"), e = on(p, "east");
                if (name.equals("mushroom_stem")) meta = up && down ? 15 : 10;
                else if (up && down) meta = 14;
                else if (!up) meta = 0;
                else meta = 1 + (n ? 0 : s ? 6 : 3) + (w ? 0 : e ? 2 : 1);
            }
            default -> { }
        }
        return pack(id, meta);
    }

    private static String axis(Map<String, String> p) {
        String f = String.valueOf(p.get("facing"));
        return f.equals("east") || f.equals("west") ? "x" : "z";
    }

    /** Levers and buttons on a wall: east 1, west 2, south 3, north 4. */
    private static int sideways(Map<String, String> p) {
        return switch (String.valueOf(p.get("facing"))) {
            case "east" -> 1;
            case "west" -> 2;
            case "south" -> 3;
            default -> 4;
        };
    }

    static int skullType(String name) {
        if (name.startsWith("wither")) return 1;
        if (name.startsWith("zombie")) return 2;
        if (name.startsWith("creeper")) return 4;
        return name.startsWith("skeleton") ? 0 : 3;
    }

    static int bannerDye(String name) {
        Integer c = colorFromName(name);
        return dyeMeta(c == null ? 0 : c);
    }

    private static int byName(Block block) {
        String name = block.key().value();
        Map<String, String> props = block.properties();
        String base = name.startsWith("minecraft:") ? name.substring(10) : name;

        // Color families.
        Integer color = colorIndex(props.get("color"));
        if (color == null) color = colorFromName(base);
        if (color != null) {
            if (base.endsWith("_wool")) return pack(35, color);
            if (base.endsWith("_stained_glass_pane") || base.equals("stained_glass_pane")) return pack(160, color);
            if (base.endsWith("_stained_glass") || base.equals("stained_glass")) return pack(95, color);
            if (base.endsWith("_carpet")) return pack(171, color);
            if (base.endsWith("_terracotta") && !base.equals("terracotta")) return pack(159, color);
            if (base.endsWith("_banner") && !base.equals("banner")) return pack(176, color);
            if (base.endsWith("_bed")) return pack(26, 0);
            if (base.endsWith("_candle") || base.endsWith("_candle_cake")) return 0;
            if (base.endsWith("_concrete") || base.endsWith("_concrete_powder")) return pack(159, color);
            if (base.endsWith("_shulker_box")) return pack(1, 0);
        }

        // Stairs.
        if (base.endsWith("_stairs")) {
            int id = stairsId(base);
            int meta = stairMeta(props);
            return pack(id, meta);
        }

        // Slabs.
        if (base.endsWith("_slab") && !base.equals("double_stone_slab") && !base.equals("stone_slab")
                && !base.equals("smooth_stone_slab") && !base.equals("petrified_oak_slab")) {
            int[] slab = slabId(base);
            int meta = slab[1];
            if ("top".equals(props.get("type"))) meta |= 8;
            return pack(slab[0], meta);
        }
        if (base.equals("stone_slab") || base.equals("smooth_stone_slab")) {
            int meta = "top".equals(props.get("type")) ? 8 : 0;
            return pack(44, meta);
        }
        if (base.equals("oak_slab") || base.equals("petrified_oak_slab")) {
            int meta = "top".equals(props.get("type")) ? 8 : 0;
            return pack(126, meta);
        }

        // Wood types.
        if (base.endsWith("_planks")) {
            return pack(5, woodVariant(base));
        }
        if (base.endsWith("_log") || base.endsWith("_wood") || base.startsWith("stripped_")) {
            boolean second = base.endsWith("_log") || base.endsWith("_wood");
            String wood = woodName(base);
            int variant = woodVariant(wood);
            if (variant > 3 || base.contains("acacia") || base.contains("dark_oak")) {
                int v = variant > 3 ? variant - 4 : (base.contains("acacia") ? 0 : 1);
                int meta = v | axisMeta(props.get("axis"));
                return pack(162, meta);
            }
            return pack(17, variant | axisMeta(props.get("axis")));
        }
        if (base.endsWith("_leaves")) {
            int variant = woodVariant(base);
            if (variant >= 4) return pack(161, (variant - 4) | 4);
            return pack(18, variant | 4);
        }
        if (base.endsWith("_sapling")) {
            int variant = woodVariant(base);
            return pack(6, variant);
        }
        if (base.endsWith("_wall")) return pack(139, base.startsWith("mossy_") ? 1 : 0);
        if (base.endsWith("_wall_sign")) return pack(68, 0);
        if (base.endsWith("_hanging_sign")) return 0;
        if (base.endsWith("_sign")) return pack(63, 0);
        if (base.startsWith("potted_")) return pack(140, switch (base.substring(7)) {
            case "poppy" -> 1;
            case "dandelion" -> 2;
            case "oak_sapling" -> 3;
            case "spruce_sapling" -> 4;
            case "birch_sapling" -> 5;
            case "jungle_sapling" -> 6;
            case "red_mushroom" -> 7;
            case "brown_mushroom" -> 8;
            case "cactus" -> 9;
            case "dead_bush" -> 10;
            case "fern" -> 11;
            case "acacia_sapling" -> 12;
            case "dark_oak_sapling" -> 13;
            default -> 1;
        });
        if (base.endsWith("_button")) return pack(base.contains("stone") ? 77 : 143, 0);
        if (base.endsWith("_pressure_plate") && !base.contains("weighted")) return pack(base.contains("stone") ? 70 : 72, 0);
        if (base.endsWith("_fence_gate")) {
            int id = switch (woodVariant(base)) {
                case 1 -> 183;
                case 2 -> 184;
                case 3 -> 185;
                case 4 -> 187;
                case 5 -> 186;
                default -> 107;
            };
            return pack(id, 0);
        }
        if (base.endsWith("_fence") && !base.equals("nether_brick_fence")) {
            int id = switch (woodVariant(base)) {
                case 1 -> 188;
                case 2 -> 189;
                case 3 -> 190;
                case 4 -> 192;
                case 5 -> 191;
                default -> 85;
            };
            return pack(id, 0);
        }
        if (base.endsWith("_door") && !base.equals("iron_door")) {
            int id = switch (woodVariant(base)) {
                case 1 -> 193;
                case 2 -> 194;
                case 3 -> 195;
                case 4 -> 196;
                case 5 -> 197;
                default -> 64;
            };
            return pack(id, 0);
        }
        if (base.endsWith("_trapdoor")) {
            if (base.equals("iron_trapdoor")) return pack(167, 0);
            return pack(96, 0);
        }

        return switch (base) {
            case "air", "cave_air", "void_air", "structure_void" -> 0;
            case "stone" -> pack(1, 0);
            case "granite" -> pack(1, 1);
            case "polished_granite" -> pack(1, 2);
            case "diorite" -> pack(1, 3);
            case "polished_diorite" -> pack(1, 4);
            case "andesite" -> pack(1, 5);
            case "polished_andesite" -> pack(1, 6);
            case "grass_block", "grass" -> pack(2, 0);
            case "dirt" -> pack(3, 0);
            case "coarse_dirt" -> pack(3, 1);
            case "podzol" -> pack(3, 2);
            case "cobblestone" -> pack(4, 0);
            case "bedrock" -> pack(7, 0);
            case "water" -> pack(9, 0);
            case "lava" -> pack(11, 0);
            case "sand" -> pack(12, 0);
            case "red_sand" -> pack(12, 1);
            case "gravel" -> pack(13, 0);
            case "gold_ore" -> pack(14, 0);
            case "iron_ore" -> pack(15, 0);
            case "coal_ore" -> pack(16, 0);
            case "sponge" -> pack(19, 0);
            case "wet_sponge" -> pack(19, 1);
            case "glass" -> pack(20, 0);
            case "lapis_ore" -> pack(21, 0);
            case "lapis_block" -> pack(22, 0);
            case "dispenser" -> pack(23, 0);
            case "sandstone" -> pack(24, 0);
            case "chiseled_sandstone" -> pack(24, 1);
            case "cut_sandstone" -> pack(24, 2);
            case "note_block" -> pack(25, 0);
            case "red_bed", "bed" -> pack(26, bedMeta(props));
            case "powered_rail" -> pack(27, 0);
            case "detector_rail" -> pack(28, 0);
            case "sticky_piston" -> pack(29, 0);
            case "cobweb", "web" -> pack(30, 0);
            case "short_grass" -> pack(31, 1);
            case "fern" -> pack(31, 2);
            case "dead_bush" -> pack(32, 0);
            case "piston" -> pack(33, 0);
            case "piston_head" -> pack(34, 0);
            case "moving_piston" -> pack(36, 0);
            case "dandelion" -> pack(37, 0);
            case "poppy" -> pack(38, 0);
            case "blue_orchid" -> pack(38, 1);
            case "allium" -> pack(38, 2);
            case "azure_bluet" -> pack(38, 3);
            case "red_tulip" -> pack(38, 4);
            case "orange_tulip" -> pack(38, 5);
            case "white_tulip" -> pack(38, 6);
            case "pink_tulip" -> pack(38, 7);
            case "oxeye_daisy" -> pack(38, 8);
            case "brown_mushroom" -> pack(39, 0);
            case "red_mushroom" -> pack(40, 0);
            case "gold_block" -> pack(41, 0);
            case "iron_block" -> pack(42, 0);
            case "double_stone_slab" -> pack(43, 0);
            case "stone_slab" -> pack(44, 0);
            case "bricks" -> pack(45, 0);
            case "tnt" -> pack(46, 0);
            case "bookshelf" -> pack(47, 0);
            case "mossy_cobblestone" -> pack(48, 0);
            case "obsidian" -> pack(49, 0);
            case "torch" -> pack(50, 5);
            case "wall_torch" -> pack(50, torchMeta(props));
            case "fire" -> pack(51, 0);
            case "spawner" -> pack(52, 0);
            case "oak_stairs" -> pack(53, stairMeta(props));
            case "chest" -> pack(54, 0);
            case "redstone_wire" -> pack(55, 0);
            case "diamond_ore" -> pack(56, 0);
            case "diamond_block" -> pack(57, 0);
            case "crafting_table" -> pack(58, 0);
            case "wheat" -> pack(59, 0);
            case "farmland" -> pack(60, 0);
            case "furnace", "furnace_minecart" -> pack(61, 0);
            case "oak_sign", "standing_sign" -> pack(63, 0);
            case "spruce_sign" -> pack(63, 1);
            case "birch_sign" -> pack(63, 2);
            case "jungle_sign" -> pack(63, 3);
            case "acacia_sign" -> pack(63, 4);
            case "dark_oak_sign" -> pack(63, 5);
            case "oak_wall_sign", "wall_sign" -> pack(68, wallSignMeta(props));
            case "ladder" -> pack(65, ladderMeta(props));
            case "rail" -> pack(66, 0);
            case "stone_stairs" -> pack(67, stairMeta(props));
            case "lever" -> pack(69, 0);
            case "stone_pressure_plate" -> pack(70, 0);
            case "iron_door" -> pack(71, 0);
            case "oak_pressure_plate", "wooden_pressure_plate" -> pack(72, 0);
            case "redstone_ore" -> pack(73, 0);
            case "redstone_torch" -> pack(76, 5);
            case "redstone_wall_torch" -> pack(76, torchMeta(props));
            case "stone_button" -> pack(77, 0);
            case "snow", "snow_layer" -> pack(78, 0);
            case "ice" -> pack(79, 0);
            case "snow_block" -> pack(80, 0);
            case "cactus" -> pack(81, 0);
            case "clay" -> pack(82, 0);
            case "sugar_cane" -> pack(83, 0);
            case "jukebox" -> pack(84, 0);
            case "pumpkin" -> pack(86, 0);
            case "netherrack" -> pack(87, 0);
            case "soul_sand" -> pack(88, 0);
            case "glowstone" -> pack(89, 0);
            case "nether_portal" -> pack(90, 0);
            case "jack_o_lantern" -> pack(91, 0);
            case "cake" -> pack(92, 0);
            case "repeater", "powered_repeater" -> pack(93, 0);
            case "comparator", "powered_comparator" -> pack(149, 0);
            case "stone_bricks" -> pack(98, 0);
            case "mossy_stone_bricks" -> pack(98, 1);
            case "infested_stone" -> pack(97, 0);
            case "infested_cobblestone" -> pack(97, 1);
            case "infested_stone_bricks" -> pack(97, 2);
            case "infested_mossy_stone_bricks" -> pack(97, 3);
            case "infested_cracked_stone_bricks" -> pack(97, 4);
            case "infested_chiseled_stone_bricks" -> pack(97, 5);
            case "smooth_stone" -> pack(43, 8);
            case "smooth_sandstone" -> pack(43, 9);
            case "smooth_red_sandstone" -> pack(181, 8);
            case "chiseled_red_sandstone" -> pack(179, 1);
            case "cut_red_sandstone" -> pack(179, 2);
            case "attached_melon_stem" -> pack(105, 0);
            case "attached_pumpkin_stem" -> pack(104, 0);
            case "carved_pumpkin" -> pack(86, 0);
            case "petrified_oak_slab" -> pack(126, 0);
            case "dirt_path", "grass_path" -> pack(3, 0);
            case "soul_fire" -> pack(51, 0);
            case "light", "bubble_column" -> 0;
            case "seagrass", "tall_seagrass", "kelp", "kelp_plant" -> pack(9, 0);
            case "cracked_stone_bricks" -> pack(98, 2);
            case "chiseled_stone_bricks" -> pack(98, 3);
            case "brown_mushroom_block" -> pack(99, 0);
            case "red_mushroom_block" -> pack(100, 0);
            case "mushroom_stem" -> pack(99, 10);
            case "iron_bars" -> pack(101, 0);
            case "glass_pane" -> pack(102, 0);
            case "melon" -> pack(103, 0);
            case "pumpkin_stem" -> pack(104, 0);
            case "melon_stem" -> pack(105, 0);
            case "vine" -> pack(106, 0);
            case "brick_stairs" -> pack(108, stairMeta(props));
            case "stone_brick_stairs" -> pack(109, stairMeta(props));
            case "mycelium" -> pack(110, 0);
            case "lily_pad" -> pack(111, 0);
            case "nether_bricks" -> pack(112, 0);
            case "nether_brick_fence" -> pack(113, 0);
            case "nether_brick_stairs" -> pack(114, stairMeta(props));
            case "nether_wart" -> pack(115, 0);
            case "enchanting_table" -> pack(116, 0);
            case "brewing_stand" -> pack(117, 0);
            case "cauldron", "water_cauldron", "lava_cauldron", "powder_snow_cauldron" -> pack(118, 0);
            case "end_portal" -> pack(119, 0);
            case "end_portal_frame" -> pack(120, 0);
            case "end_stone", "ender_stone" -> pack(121, 0);
            case "dragon_egg" -> pack(122, 0);
            case "redstone_lamp", "lit_redstone_lamp" -> pack(123, 0);
            case "cocoa" -> pack(127, 0);
            case "sandstone_stairs" -> pack(128, stairMeta(props));
            case "emerald_ore" -> pack(129, 0);
            case "ender_chest" -> pack(130, 0);
            case "tripwire_hook" -> pack(131, 0);
            case "tripwire" -> pack(132, 0);
            case "emerald_block" -> pack(133, 0);
            case "spruce_stairs" -> pack(134, stairMeta(props));
            case "birch_stairs" -> pack(135, stairMeta(props));
            case "jungle_stairs" -> pack(136, stairMeta(props));
            case "command_block" -> pack(137, 0);
            case "beacon" -> pack(138, 0);
            case "cobblestone_wall" -> pack(139, 0);
            case "mossy_cobblestone_wall" -> pack(139, 1);
            case "flower_pot" -> pack(140, 0);
            case "carrots" -> pack(141, 0);
            case "potatoes" -> pack(142, 0);
            case "oak_button", "wooden_button" -> pack(143, 0);
            case "skeleton_skull" -> pack(144, 0);
            case "wither_skeleton_skull" -> pack(144, 1);
            case "zombie_head" -> pack(144, 2);
            case "player_head", "player_wall_head", "skeleton_wall_skull", "wither_skeleton_wall_skull", "zombie_wall_head",
                 "creeper_wall_head", "dragon_wall_head", "piglin_wall_head" -> pack(144, 1);
            case "creeper_head" -> pack(144, 4);
            case "dragon_head", "piglin_head" -> pack(144, 1);
            case "anvil", "chipped_anvil", "damaged_anvil" -> pack(145, 0);
            case "trapped_chest" -> pack(146, 0);
            case "light_weighted_pressure_plate" -> pack(147, 0);
            case "heavy_weighted_pressure_plate" -> pack(148, 0);
            case "daylight_detector" -> pack(151, 0);
            case "redstone_block" -> pack(152, 0);
            case "nether_quartz_ore" -> pack(153, 0);
            case "crying_obsidian" -> pack(49, 0);
            case "netherite_block" -> pack(173, 0);
            case "ancient_debris", "magma_block", "crimson_nylium", "warped_nylium" -> pack(87, 0);
            case "blue_ice", "frosted_ice" -> pack(174, 0);
            case "bone_block", "calcite" -> pack(155, 0);
            case "iron_chain", "chain" -> pack(101, 0);
            case "shroomlight", "ochre_froglight", "pearlescent_froglight", "verdant_froglight" -> pack(89, 0);
            case "barrel", "composter", "cartography_table", "fletching_table", "smithing_table", "loom", "lectern" -> pack(5, 0);
            case "blast_furnace", "smoker" -> pack(61, 0);
            case "dried_kelp_block" -> pack(170, 0);
            case "moss_block" -> pack(2, 0);
            case "mud", "rooted_dirt", "packed_mud" -> pack(3, 0);
            case "hopper" -> pack(154, 0);
            case "quartz_block", "smooth_quartz" -> pack(155, 0);
            case "chiseled_quartz_block" -> pack(155, 1);
            case "quartz_pillar" -> pack(155, 2);
            case "quartz_stairs", "smooth_quartz_stairs" -> pack(156, stairMeta(props));
            case "activator_rail" -> pack(157, 0);
            case "dropper" -> pack(158, 0);
            case "terracotta", "hardened_clay" -> pack(172, 0);
            case "slime_block", "slime" -> pack(165, 0);
            case "barrier" -> pack(166, 0);
            case "prismarine" -> pack(168, 0);
            case "prismarine_bricks" -> pack(168, 1);
            case "dark_prismarine" -> pack(168, 2);
            case "sea_lantern" -> pack(169, 0);
            case "hay_block" -> pack(170, 0);
            case "coal_block" -> pack(173, 0);
            case "packed_ice" -> pack(174, 0);
            case "sunflower" -> pack(175, 0);
            case "lilac" -> pack(175, 1);
            case "tall_grass" -> pack(175, 2);
            case "large_fern" -> pack(175, 3);
            case "rose_bush" -> pack(175, 4);
            case "peony" -> pack(175, 5);
            case "red_sandstone" -> pack(179, 0);
            case "red_sandstone_stairs" -> pack(180, stairMeta(props));
            case "spruce_fence_gate" -> pack(183, 0);
            case "birch_fence_gate" -> pack(184, 0);
            case "jungle_fence_gate" -> pack(185, 0);
            case "dark_oak_fence_gate" -> pack(186, 0);
            case "end_rod" -> pack(1, 0);
            case "purpur_block", "purpur_pillar", "purpur_stairs", "purpur_slab" -> pack(1, 0);
            case "end_stone_bricks" -> pack(121, 0);
            case "beetroots" -> pack(1, 0);
            default -> {
                // Unknown modern block: keep a visible fallback, air stays air.
                if (base.contains("air")) yield 0;
                if (base.contains("glass")) yield pack(20, 0);
                if (base.contains("wool") || base.contains("carpet")) yield pack(35, 0);
                if (base.contains("planks")) yield pack(5, 0);
                if (!block.solid()) yield 0; // a full block in its place would stop the client where the server lets it pass
                yield pack(1, 0);
            }
        };
    }

    private static int pack(int id, int meta) {
        return (id << 4) | (meta & 0xF);
    }

    /** Maps the wool/carpet color index (white=0..black=15) to the 1.8 dye metadata order. */
    private static int dyeMeta(int colorIndex) {
        return switch (colorIndex) {
            case 0 -> 15;  // white (bone meal)
            case 1 -> 14;  // orange
            case 2 -> 13;  // magenta
            case 3 -> 12;  // light blue
            case 4 -> 11;  // yellow (dandelion yellow)
            case 5 -> 10;  // lime
            case 6 -> 9;   // pink
            case 7 -> 8;   // gray
            case 8 -> 7;   // light gray
            case 9 -> 6;   // cyan
            case 10 -> 5;  // purple
            case 11 -> 4;  // blue (lapis)
            case 12 -> 3;  // brown (cocoa)
            case 13 -> 2;  // green (cactus green)
            case 14 -> 1;  // red (rose red)
            default -> 0;  // black (ink sac)
        };
    }

    private static Integer colorIndex(String color) {
        if (color == null) return null;
        return switch (color) {
            case "white" -> 0;
            case "orange" -> 1;
            case "magenta" -> 2;
            case "light_blue" -> 3;
            case "yellow" -> 4;
            case "lime" -> 5;
            case "pink" -> 6;
            case "gray" -> 7;
            case "light_gray", "silver" -> 8;
            case "cyan" -> 9;
            case "purple" -> 10;
            case "blue" -> 11;
            case "brown" -> 12;
            case "green" -> 13;
            case "red" -> 14;
            case "black" -> 15;
            default -> null;
        };
    }

    private static final String[] COLORS = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"
    };

    private static Integer colorFromName(String base) {
        for (int i = 0; i < COLORS.length; i++) {
            String c = COLORS[i];
            if (base.startsWith(c + "_") && (base.contains("wool") || base.contains("glass")
                    || base.contains("terracotta") || base.contains("carpet") || base.contains("banner")
                    || base.contains("bed") || base.contains("shulker") || base.endsWith("_dye"))) {
                return i;
            }
        }
        if (base.equals("stained_clay") || base.equals("stained_glass") || base.equals("stained_glass_pane")
                || base.equals("wool") || base.equals("carpet") || base.equals("banner")) {
            return 0;
        }
        return null;
    }

    private static int woodVariant(String base) {
        if (base.contains("spruce")) return 1;
        if (base.contains("birch")) return 2;
        if (base.contains("jungle")) return 3;
        if (base.contains("acacia")) return 4;
        if (base.contains("dark_oak")) return 5;
        if (base.contains("mangrove") || base.contains("cherry") || base.contains("bamboo") || base.contains("crimson")
                || base.contains("warped")) return 0;
        return 0;
    }

    private static String woodName(String base) {
        return base;
    }

    private static int axisMeta(String axis) {
        if (axis == null) return 0;
        return switch (axis) {
            case "x" -> 4;
            case "z" -> 8;
            default -> 0;
        };
    }

    private static int stairMeta(Map<String, String> props) {
        int facing = switch (String.valueOf(props.get("facing"))) {
            case "east" -> 0;
            case "west" -> 1;
            case "south" -> 2;
            case "north" -> 3;
            default -> 0;
        };
        if ("top".equals(props.get("half"))) facing |= 4;
        return facing;
    }

    private static int[] slabId(String base) {
        int wood = base.contains("oak") || base.contains("spruce") || base.contains("birch")
                || base.contains("jungle") || base.contains("acacia") || base.contains("dark_oak") ? woodVariant(base) : -1;
        if (wood >= 0 && base.contains("wooden")) return new int[]{126, wood};
        if (base.equals("oak_slab") || base.equals("petrified_oak_slab")) return new int[]{126, 0};
        if (base.equals("spruce_slab")) return new int[]{126, 1};
        if (base.equals("birch_slab")) return new int[]{126, 2};
        if (base.equals("jungle_slab")) return new int[]{126, 3};
        if (base.equals("acacia_slab")) return new int[]{126, 4};
        if (base.equals("dark_oak_slab")) return new int[]{126, 5};
        if (base.equals("sandstone_slab") || base.equals("cut_sandstone_slab")) return new int[]{44, 1};
        if (base.equals("cobblestone_slab")) return new int[]{44, 3};
        if (base.equals("brick_slab")) return new int[]{44, 4};
        if (base.equals("stone_brick_slab")) return new int[]{44, 5};
        if (base.equals("nether_brick_slab")) return new int[]{44, 6};
        if (base.equals("quartz_slab") || base.equals("smooth_quartz_slab")) return new int[]{44, 7};
        if (base.endsWith("red_sandstone_slab")) return new int[]{182, 0};
        return new int[]{44, 0};
    }

    private static int stairsId(String base) {
        return switch (base) {
            case "oak_stairs" -> 53;
            case "stone_stairs" -> 67;
            case "brick_stairs" -> 108;
            case "stone_brick_stairs" -> 109;
            case "nether_brick_stairs" -> 114;
            case "sandstone_stairs" -> 128;
            case "spruce_stairs" -> 134;
            case "birch_stairs" -> 135;
            case "jungle_stairs" -> 136;
            case "quartz_stairs", "smooth_quartz_stairs" -> 156;
            case "acacia_stairs" -> 163;
            case "dark_oak_stairs" -> 164;
            case "bamboo_stairs", "bamboo_mosaic_stairs", "cherry_stairs", "mangrove_stairs", "pale_oak_stairs", "crimson_stairs",
                 "warped_stairs" -> 53;
            case "red_nether_brick_stairs" -> 114;
            case "smooth_sandstone_stairs" -> 128;
            case "smooth_red_sandstone_stairs" -> 180;
            case "red_sandstone_stairs" -> 180;
            case "cobblestone_stairs" -> 67;
            case "mossy_cobblestone_stairs" -> 67;
            default -> 67;
        };
    }

    private static int torchMeta(Map<String, String> props) {
        return switch (String.valueOf(props.get("facing"))) {
            case "east" -> 1;
            case "west" -> 2;
            case "south" -> 3;
            case "north" -> 4;
            default -> 5;
        };
    }

    private static int ladderMeta(Map<String, String> props) {
        return switch (String.valueOf(props.get("facing"))) {
            case "south" -> 0;
            case "west" -> 1;
            case "north" -> 2;
            case "east" -> 3;
            default -> 0;
        };
    }

    private static int wallSignMeta(Map<String, String> props) {
        return switch (String.valueOf(props.get("facing"))) {
            case "south" -> 0;
            case "west" -> 1;
            case "north" -> 2;
            case "east" -> 3;
            default -> 0;
        };
    }

    private static int bedMeta(Map<String, String> props) {
        int facing = switch (String.valueOf(props.get("facing"))) {
            case "south" -> 0;
            case "west" -> 1;
            case "north" -> 2;
            case "east" -> 3;
            default -> 0;
        };
        if ("head".equals(props.get("part"))) facing |= 8;
        if (facing >= 8 && "true".equals(props.get("occupied"))) facing |= 4;
        return facing;
    }

    // ----- items -----

    /** Returns legacy item id, metadata, and whether it is valid; null if it cannot be represented. */
    record LegacyItem(int id, int data) { }

    static LegacyItem materialItem(Material material) {
        if (material == null || material == Material.AIR) return null;
        String name = material.key().value();
        String base = name.startsWith("minecraft:") ? name.substring(10) : name;

        LegacyItem named = namedItem(base);
        if (named != null) return named;
        // Blocks use their block id as the item id; only a kind goes into the data, never a direction.
        if (material.block() != null) {
            LegacyItem special = specialBlockItem(base);
            if (special != null) return special;
            int state = byName(material.block());
            int blockId = state >> 4;
            int meta = switch (blockId) {
                case 1, 3, 5, 6, 12, 19, 24, 31, 35, 37, 38, 44, 95, 97, 98, 126, 139, 155, 159, 160, 168, 171, 175, 179 -> state & 15;
                case 17, 18, 161, 162 -> state & 3;
                default -> 0;
            };
            if (blockId == 43) return state == pack(43, 9) ? new LegacyItem(24, 2) : new LegacyItem(1, 0);
            if (blockId == 181) return new LegacyItem(179, 2);
            if (blockId > 0 && blockId <= 197 && !NO_ITEM.contains(blockId)) return new LegacyItem(blockId, meta);
        }
        // a slot that looks empty but is not would be worse than a wrong picture
        return new LegacyItem(base.endsWith("_spawn_egg") ? 383 : base.contains("bundle") ? 334 : 339, 0);
    }

    /** Blocks that 1.8 has no item for. */
    private static final java.util.Set<Integer> NO_ITEM = java.util.Set.of(8, 9, 10, 11, 26, 34, 36, 43, 51, 55, 59, 62, 63, 64, 68,
            71, 74, 75, 83, 90, 92, 93, 94, 104, 105, 115, 117, 118, 119, 124, 125, 127, 132, 140, 141, 142, 144, 149, 150, 176,
            177, 178, 181, 193, 194, 195, 196, 197);

    private static LegacyItem namedItem(String base) {

        Integer color = colorFromName(base);
        if (color != null && base.endsWith("_terracotta")) return new LegacyItem(159, color);
        if (color != null && base.endsWith("_wool")) return new LegacyItem(35, color);
        if (color != null && base.endsWith("_stained_glass_pane")) return new LegacyItem(160, color);
        if (color != null && base.endsWith("_stained_glass")) return new LegacyItem(95, color);
        if (color != null && base.endsWith("_carpet")) return new LegacyItem(171, color);
        if (color != null && base.endsWith("_banner")) return new LegacyItem(425, dyeMeta(color));
        if (base.equals("stained_clay") || base.equals("hardened_clay")) return new LegacyItem(172, 0);
        if (base.equals("terracotta")) return new LegacyItem(172, 0);
        if (base.equals("dye")) return new LegacyItem(351, 0);
        if (base.endsWith("_spawn_egg")) return new LegacyItem(383, spawnEggData(base));
        if (base.endsWith("_dye")) {
            Integer dyeColor = colorFromName(base);
            return new LegacyItem(351, dyeColor == null ? 0 : dyeMeta(dyeColor));
        }

        return switch (base) {
            case "iron_shovel" -> new LegacyItem(256, 0);
            case "iron_pickaxe" -> new LegacyItem(257, 0);
            case "iron_axe" -> new LegacyItem(258, 0);
            case "flint_and_steel" -> new LegacyItem(259, 0);
            case "apple" -> new LegacyItem(260, 0);
            case "bow" -> new LegacyItem(261, 0);
            case "arrow" -> new LegacyItem(262, 0);
            case "coal" -> new LegacyItem(263, 0);
            case "charcoal" -> new LegacyItem(263, 1);
            case "diamond" -> new LegacyItem(264, 0);
            case "iron_ingot" -> new LegacyItem(265, 0);
            case "gold_ingot" -> new LegacyItem(266, 0);
            case "iron_sword" -> new LegacyItem(267, 0);
            case "wooden_sword" -> new LegacyItem(268, 0);
            case "wooden_shovel" -> new LegacyItem(269, 0);
            case "wooden_pickaxe" -> new LegacyItem(270, 0);
            case "wooden_axe" -> new LegacyItem(271, 0);
            case "stone_sword" -> new LegacyItem(272, 0);
            case "stone_shovel" -> new LegacyItem(273, 0);
            case "stone_pickaxe" -> new LegacyItem(274, 0);
            case "stone_axe" -> new LegacyItem(275, 0);
            case "diamond_sword" -> new LegacyItem(276, 0);
            case "diamond_shovel" -> new LegacyItem(277, 0);
            case "diamond_pickaxe" -> new LegacyItem(278, 0);
            case "diamond_axe" -> new LegacyItem(279, 0);
            case "stick" -> new LegacyItem(280, 0);
            case "bowl" -> new LegacyItem(281, 0);
            case "mushroom_stew" -> new LegacyItem(282, 0);
            case "golden_sword" -> new LegacyItem(283, 0);
            case "golden_shovel" -> new LegacyItem(284, 0);
            case "golden_pickaxe" -> new LegacyItem(285, 0);
            case "golden_axe" -> new LegacyItem(286, 0);
            case "string" -> new LegacyItem(287, 0);
            case "feather" -> new LegacyItem(288, 0);
            case "gunpowder" -> new LegacyItem(289, 0);
            case "wheat_seeds", "seeds" -> new LegacyItem(295, 0);
            case "wheat" -> new LegacyItem(296, 0);
            case "bread" -> new LegacyItem(297, 0);
            case "leather_helmet" -> new LegacyItem(298, 0);
            case "leather_chestplate" -> new LegacyItem(299, 0);
            case "leather_leggings" -> new LegacyItem(300, 0);
            case "leather_boots" -> new LegacyItem(301, 0);
            case "chainmail_helmet" -> new LegacyItem(302, 0);
            case "chainmail_chestplate" -> new LegacyItem(303, 0);
            case "chainmail_leggings" -> new LegacyItem(304, 0);
            case "chainmail_boots" -> new LegacyItem(305, 0);
            case "iron_helmet" -> new LegacyItem(306, 0);
            case "iron_chestplate" -> new LegacyItem(307, 0);
            case "iron_leggings" -> new LegacyItem(308, 0);
            case "iron_boots" -> new LegacyItem(309, 0);
            case "diamond_helmet" -> new LegacyItem(310, 0);
            case "diamond_chestplate" -> new LegacyItem(311, 0);
            case "diamond_leggings" -> new LegacyItem(312, 0);
            case "diamond_boots" -> new LegacyItem(313, 0);
            case "golden_helmet" -> new LegacyItem(314, 0);
            case "golden_chestplate" -> new LegacyItem(315, 0);
            case "golden_leggings" -> new LegacyItem(316, 0);
            case "golden_boots" -> new LegacyItem(317, 0);
            case "flint" -> new LegacyItem(318, 0);
            case "porkchop" -> new LegacyItem(319, 0);
            case "cooked_porkchop" -> new LegacyItem(320, 0);
            case "painting" -> new LegacyItem(321, 0);
            case "golden_apple" -> new LegacyItem(322, 0);
            case "enchanted_golden_apple" -> new LegacyItem(322, 1);
            case "oak_sign", "sign" -> new LegacyItem(323, 0);
            case "oak_door", "wooden_door" -> new LegacyItem(324, 0);
            case "bucket" -> new LegacyItem(325, 0);
            case "water_bucket" -> new LegacyItem(326, 0);
            case "lava_bucket" -> new LegacyItem(327, 0);
            case "minecart" -> new LegacyItem(328, 0);
            case "saddle" -> new LegacyItem(329, 0);
            case "iron_door" -> new LegacyItem(330, 0);
            case "redstone" -> new LegacyItem(331, 0);
            case "snowball" -> new LegacyItem(332, 0);
            case "oak_boat", "boat" -> new LegacyItem(333, 0);
            case "leather" -> new LegacyItem(334, 0);
            case "milk_bucket" -> new LegacyItem(335, 0);
            case "brick" -> new LegacyItem(336, 0);
            case "clay_ball" -> new LegacyItem(337, 0);
            case "sugar_cane", "reeds" -> new LegacyItem(338, 0);
            case "paper" -> new LegacyItem(339, 0);
            case "book" -> new LegacyItem(340, 0);
            case "slime_ball" -> new LegacyItem(341, 0);
            case "chest_minecart" -> new LegacyItem(342, 0);
            case "furnace_minecart" -> new LegacyItem(343, 0);
            case "egg" -> new LegacyItem(344, 0);
            case "compass" -> new LegacyItem(345, 0);
            case "fishing_rod" -> new LegacyItem(346, 0);
            case "clock" -> new LegacyItem(347, 0);
            case "glowstone_dust" -> new LegacyItem(348, 0);
            case "fish", "cod" -> new LegacyItem(349, 0);
            case "cooked_fish", "cooked_cod" -> new LegacyItem(350, 0);
            case "dye" -> new LegacyItem(351, 0);
            case "bone" -> new LegacyItem(352, 0);
            case "sugar" -> new LegacyItem(353, 0);
            case "cake" -> new LegacyItem(354, 0);
            case "red_bed", "bed", "white_bed" -> new LegacyItem(355, 0);
            case "repeater" -> new LegacyItem(356, 0);
            case "cookie" -> new LegacyItem(357, 0);
            case "map" -> new LegacyItem(395, 0);
            case "filled_map" -> new LegacyItem(358, 0);
            case "shears" -> new LegacyItem(359, 0);
            case "melon_slice" -> new LegacyItem(360, 0);
            case "pumpkin_seeds" -> new LegacyItem(361, 0);
            case "melon_seeds" -> new LegacyItem(362, 0);
            case "beef", "beef_raw" -> new LegacyItem(363, 0);
            case "cooked_beef", "beef_cooked" -> new LegacyItem(364, 0);
            case "chicken", "chicken_raw" -> new LegacyItem(365, 0);
            case "cooked_chicken", "chicken_cooked" -> new LegacyItem(366, 0);
            case "rotten_flesh" -> new LegacyItem(367, 0);
            case "ender_pearl" -> new LegacyItem(368, 0);
            case "blaze_rod" -> new LegacyItem(369, 0);
            case "ghast_tear" -> new LegacyItem(370, 0);
            case "gold_nugget" -> new LegacyItem(371, 0);
            case "nether_wart" -> new LegacyItem(372, 0);
            case "potion" -> new LegacyItem(373, 0);
            case "glass_bottle" -> new LegacyItem(374, 0);
            case "spider_eye" -> new LegacyItem(375, 0);
            case "fermented_spider_eye" -> new LegacyItem(376, 0);
            case "blaze_powder" -> new LegacyItem(377, 0);
            case "magma_cream" -> new LegacyItem(378, 0);
            case "brewing_stand" -> new LegacyItem(379, 0);
            case "cauldron" -> new LegacyItem(380, 0);
            case "zombie_head" -> new LegacyItem(397, 2);
            case "creeper_head" -> new LegacyItem(397, 4);
            case "dragon_head", "piglin_head" -> new LegacyItem(397, 1);
            case "ink_sac" -> new LegacyItem(351, 0);
            case "bone_meal" -> new LegacyItem(351, 15);
            case "lapis_lazuli" -> new LegacyItem(351, 4);
            case "cocoa_beans" -> new LegacyItem(351, 3);
            case "wooden_hoe" -> new LegacyItem(290, 0);
            case "stone_hoe" -> new LegacyItem(291, 0);
            case "iron_hoe" -> new LegacyItem(292, 0);
            case "diamond_hoe", "netherite_hoe" -> new LegacyItem(293, 0);
            case "golden_hoe" -> new LegacyItem(294, 0);
            case "salmon" -> new LegacyItem(349, 1);
            case "tropical_fish" -> new LegacyItem(349, 2);
            case "cooked_salmon" -> new LegacyItem(350, 1);
            case "mutton" -> new LegacyItem(423, 0);
            case "cooked_mutton" -> new LegacyItem(424, 0);
            case "command_block_minecart" -> new LegacyItem(422, 0);
            case "spectral_arrow", "tipped_arrow" -> new LegacyItem(262, 0);
            case "spyglass" -> new LegacyItem(369, 0);
            case "recovery_compass" -> new LegacyItem(345, 0);
            case "trident", "mace" -> new LegacyItem(276, 0);
            case "crossbow" -> new LegacyItem(261, 0);
            case "chorus_fruit" -> new LegacyItem(260, 0);
            case "netherite_ingot", "netherite_scrap", "copper_ingot" -> new LegacyItem(336, 0);
            case "amethyst_shard" -> new LegacyItem(409, 0);
            case "echo_shard" -> new LegacyItem(409, 0);
            case "shield" -> new LegacyItem(307, 0);
            case "totem_of_undying" -> new LegacyItem(322, 1);
            case "barrier" -> new LegacyItem(166, 0);
            case "ender_eye" -> new LegacyItem(381, 0);
            case "speckled_melon", "glistering_melon_slice" -> new LegacyItem(382, 0);
            case "experience_bottle" -> new LegacyItem(384, 0);
            case "fire_charge", "fireball" -> new LegacyItem(385, 0);
            case "writable_book", "book_and_quill" -> new LegacyItem(386, 0);
            case "written_book" -> new LegacyItem(387, 0);
            case "emerald" -> new LegacyItem(388, 0);
            case "item_frame" -> new LegacyItem(389, 0);
            case "flower_pot" -> new LegacyItem(390, 0);
            case "carrot" -> new LegacyItem(391, 0);
            case "potato" -> new LegacyItem(392, 0);
            case "baked_potato" -> new LegacyItem(393, 0);
            case "poisonous_potato" -> new LegacyItem(394, 0);
            case "golden_carrot" -> new LegacyItem(396, 0);
            case "player_head", "skull" -> new LegacyItem(397, 3);
            case "skeleton_skull" -> new LegacyItem(397, 0);
            case "wither_skeleton_skull" -> new LegacyItem(397, 1);
            case "carrot_on_a_stick" -> new LegacyItem(398, 0);
            case "nether_star" -> new LegacyItem(399, 0);
            case "pumpkin_pie" -> new LegacyItem(400, 0);
            case "firework_rocket", "firework_charge" -> new LegacyItem(401, 0);
            case "firework_star" -> new LegacyItem(402, 0);
            case "enchanted_book" -> new LegacyItem(403, 0);
            case "comparator" -> new LegacyItem(404, 0);
            case "nether_brick" -> new LegacyItem(405, 0);
            case "quartz" -> new LegacyItem(406, 0);
            case "tnt_minecart" -> new LegacyItem(407, 0);
            case "hopper_minecart" -> new LegacyItem(408, 0);
            case "prismarine_shard" -> new LegacyItem(409, 0);
            case "prismarine_crystals" -> new LegacyItem(410, 0);
            case "rabbit" -> new LegacyItem(411, 0);
            case "cooked_rabbit" -> new LegacyItem(412, 0);
            case "rabbit_stew" -> new LegacyItem(413, 0);
            case "rabbit_foot" -> new LegacyItem(414, 0);
            case "rabbit_hide" -> new LegacyItem(415, 0);
            case "armor_stand" -> new LegacyItem(416, 0);
            case "iron_horse_armor" -> new LegacyItem(417, 0);
            case "golden_horse_armor" -> new LegacyItem(418, 0);
            case "diamond_horse_armor" -> new LegacyItem(419, 0);
            case "lead" -> new LegacyItem(420, 0);
            case "name_tag" -> new LegacyItem(421, 0);
            case "banner", "white_banner" -> new LegacyItem(425, 0);
            case "spruce_door" -> new LegacyItem(427, 0);
            case "birch_door" -> new LegacyItem(428, 0);
            case "jungle_door" -> new LegacyItem(429, 0);
            case "acacia_door" -> new LegacyItem(430, 0);
            case "dark_oak_door" -> new LegacyItem(431, 0);
            case "splash_potion" -> new LegacyItem(373, 0x4000);
            case "lingering_potion" -> new LegacyItem(373, 0x4000);
            case "pufferfish" -> new LegacyItem(349, 3);
            case "cooked_pufferfish" -> new LegacyItem(350, 3);
            case "pufferfish_bucket" -> new LegacyItem(326, 0);
            case "netherite_sword" -> new LegacyItem(276, 0);
            case "netherite_pickaxe" -> new LegacyItem(278, 0);
            case "netherite_axe" -> new LegacyItem(279, 0);
            case "netherite_shovel" -> new LegacyItem(277, 0);
            case "netherite_helmet" -> new LegacyItem(310, 0);
            case "netherite_chestplate" -> new LegacyItem(311, 0);
            case "netherite_leggings" -> new LegacyItem(312, 0);
            case "netherite_boots" -> new LegacyItem(313, 0);
            case "elytra" -> new LegacyItem(310, 0);
            case "wind_charge" -> new LegacyItem(332, 0);
            case "end_rod" -> new LegacyItem(369, 0);
            default -> null;
        };
    }

    private static LegacyItem specialBlockItem(String base) {
        if (base.endsWith("_bed")) return new LegacyItem(355, 0);
        if (base.endsWith("_banner")) {
            Integer c = colorFromName(base);
            return new LegacyItem(425, dyeMeta(c == null ? 0 : c));
        }
        if (base.endsWith("_sign")) {
            return new LegacyItem(323, 0);
        }
        if (base.endsWith("_door")) {
            int id = switch (woodVariant(base)) {
                case 0 -> 324;
                case 1 -> 427;
                case 2 -> 428;
                case 3 -> 429;
                case 4 -> 430;
                case 5 -> 431;
                default -> 324;
            };
            return new LegacyItem(id, 0);
        }
        if (base.equals("red_bed") || base.equals("bed")) return new LegacyItem(355, 0);
        if (base.equals("white_bed")) return new LegacyItem(355, 0);
        return null;
    }

    private static int spawnEggData(String base) {
        int type = LegacyEntityTracker.legacyType(base.substring(0, base.length() - "_spawn_egg".length()));
        return type < 50 || type > 120 ? 54 : type;
    }
}
