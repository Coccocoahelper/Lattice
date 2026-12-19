package net.h2020.minestom;

import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;

/**
 * Turns the default block a player is holding into the block state vanilla places: stairs facing the player with the
 * right half, slabs bottom/top, logs on the clicked axis, torches and ladders on the clicked wall, chests/furnaces
 * facing the player, beds and doors with their second half.
 *
 * <p>Minestom does not do this for us: PlayerBlockPlaceEvent carries the item's default block state, so without this
 * every placed stair points north and every torch stands upright.
 */
public final class BlockPlacement {

    private BlockPlacement() { }

    /** The block state a player would place, without touching the world. */
    public static Block state(Block block, BlockFace face, double cursorY, float yaw) {
        if (block == null || block.air()) return block;
        String name = key(block);
        String facing = horizontalFacing(yaw);
        String faceName = faceName(face);

        if (name.endsWith("_stairs")) {
            block = set(block, "facing", facing);
            return set(block, "half", upperHalf(face, cursorY) ? "top" : "bottom");
        }
        if (name.endsWith("_slab")) {
            return set(block, "type", upperHalf(face, cursorY) ? "top" : "bottom");
        }
        if (name.endsWith("_log") || name.endsWith("_wood")) {
            return set(block, "axis", faceAxis(face));
        }
        if (name.equals("hay_block") || name.equals("quartz_pillar")) {
            return set(block, "axis", faceAxis(face));
        }
        if (name.equals("torch")) {
            if (face == BlockFace.BOTTOM) return block;
            if (face == BlockFace.TOP) return block;
            Block wall = Block.fromKey("minecraft:wall_torch");
            return wall == null ? block : set(wall, "facing", faceName);
        }
        if (name.equals("redstone_torch")) {
            if (face == BlockFace.BOTTOM || face == BlockFace.TOP) return block;
            Block wall = Block.fromKey("minecraft:redstone_wall_torch");
            if (wall == null) return block;
            wall = set(wall, "lit", "true");
            return set(wall, "facing", faceName);
        }
        if (name.equals("ladder")) {
            return set(block, "facing", isHorizontal(face) ? faceName : facing);
        }
        if (name.endsWith("_trapdoor")) {
            if (isHorizontal(face)) {
                block = set(block, "facing", faceName);
                block = set(block, "open", "true");
                return set(block, "half", cursorY > 0.5 ? "top" : "bottom");
            }
            block = set(block, "facing", facing);
            block = set(block, "open", "false");
            return set(block, "half", face == BlockFace.BOTTOM ? "top" : "bottom");
        }
        if (name.endsWith("_fence_gate")) {
            return set(block, "facing", facing);
        }
        if (name.equals("chest") || name.equals("trapped_chest") || name.equals("ender_chest")
                || name.equals("furnace") || name.equals("anvil") || name.equals("chipped_anvil")
                || name.equals("damaged_anvil") || name.equals("pumpkin") || name.equals("jack_o_lantern")
                || name.equals("dispenser") || name.equals("dropper") || name.equals("hopper")) {
            return set(block, "facing", opposite(facing));
        }
        if (name.equals("piston") || name.equals("sticky_piston")) {
            return set(block, "facing", faceName(face));
        }
        if (name.equals("vine")) return block;
        if (name.equals("white_bed") || name.endsWith("_bed")) {
            block = set(block, "facing", facing);
            block = set(block, "part", "foot");
            return set(block, "occupied", "false");
        }
        if (name.endsWith("_door")) {
            return door(block, face, cursorY, yaw);
        }
        if (name.equals("oak_sign") || name.endsWith("_sign")) {
            if (isHorizontal(face)) {
                Block wall = Block.fromKey("minecraft:" + name.replace("_sign", "_wall_sign"));
                return wall == null ? block : set(wall, "facing", faceName);
            }
            return set(block, "rotation", String.valueOf(signRotation(yaw)));
        }
        if (name.equals("white_banner") || name.endsWith("_banner")) {
            if (isHorizontal(face)) {
                Block wall = Block.fromKey("minecraft:" + name.replace("_banner", "_wall_banner"));
                return wall == null ? block : set(wall, "facing", faceName);
            }
            return set(block, "rotation", String.valueOf(signRotation(yaw)));
        }
        if (name.endsWith("_button") || name.equals("lever")) {
            if (face == BlockFace.TOP) {
                block = set(block, "face", "floor");
                return set(block, "facing", opposite(facing));
            }
            if (face == BlockFace.BOTTOM) {
                block = set(block, "face", "ceiling");
                return set(block, "facing", facing);
            }
            block = set(block, "face", "wall");
            return set(block, "facing", faceName);
        }
        return block;
    }

    /**
     * Apply the placed state and put down any second half a door or bed needs. Returns the main block for the event.
     */
    public static Block place(Instance instance, Block block, BlockVec pos, BlockFace face, double cursorY, Pos player) {
        Block main = state(block, face, cursorY, player.yaw());
        if (main == null || main.air()) return main;
        String name = key(main);
        if (name.endsWith("_door")) {
            Block upper = main.withProperty("half", "upper").withProperty("open", "false");
            if (instance.getBlock(pos.blockX(), pos.blockY() + 1, pos.blockZ()).air())
                instance.setBlock(pos.blockX(), pos.blockY() + 1, pos.blockZ(), upper);
        } else if (name.endsWith("_bed")) {
            String facing = main.getProperty("facing");
            int dx = 0, dz = 0;
            if ("east".equals(facing)) dx = 1;
            else if ("west".equals(facing)) dx = -1;
            else if ("south".equals(facing)) dz = 1;
            else if ("north".equals(facing)) dz = -1;
            Block head = main.withProperty("part", "head");
            if (instance.getBlock(pos.blockX() + dx, pos.blockY(), pos.blockZ() + dz).air())
                instance.setBlock(pos.blockX() + dx, pos.blockY(), pos.blockZ() + dz, head);
        }
        return main;
    }

    /** If this placement completes a double slab, the existing slab position to replace, else null. */
    public static BlockVec slabMerge(Instance instance, Block block, BlockVec pos, BlockFace face) {
        if (block == null || block.air()) return null;
        String name = key(block);
        if (!name.endsWith("_slab")) return null;
        if (face != BlockFace.TOP && face != BlockFace.BOTTOM) return null;
        BlockVec clicked = pos.relative(face.getOppositeFace());
        Block existing = instance.getBlock(clicked);
        if (!key(existing).equals(name)) return null;
        String type = existing.getProperty("type");
        if (type == null) return null;
        if (("bottom".equals(type) && face == BlockFace.TOP) || ("top".equals(type) && face == BlockFace.BOTTOM))
            return clicked;
        return null;
    }

    private static Block door(Block block, BlockFace face, double cursorY, float yaw) {
        String hinge = doorHinge(yaw);
        block = set(block, "half", "lower");
        block = set(block, "facing", horizontalFacing(yaw));
        block = set(block, "hinge", hinge);
        block = set(block, "open", "false");
        return set(block, "powered", "false");
    }

    private static String doorHinge(float yaw) {
        // vanilla draws the hinge on the right; keeping left is visually fine for map/player placed doors
        return "left";
    }

    private static int signRotation(float yaw) {
        float y = ((yaw % 360f) + 360f) % 360f;
        return (int) Math.floor((y + 180f) * 16f / 360f + 0.5f) & 15;
    }

    private static boolean upperHalf(BlockFace face, double cursorY) {
        if (face == BlockFace.BOTTOM) return true;
        if (face == BlockFace.TOP) return false;
        return cursorY > 0.5;
    }

    private static String faceAxis(BlockFace face) {
        if (face == BlockFace.EAST || face == BlockFace.WEST) return "x";
        if (face == BlockFace.NORTH || face == BlockFace.SOUTH) return "z";
        return "y";
    }

    private static boolean isHorizontal(BlockFace face) {
        return face == BlockFace.NORTH || face == BlockFace.SOUTH || face == BlockFace.EAST || face == BlockFace.WEST;
    }

    private static String faceName(BlockFace face) {
        switch (face) {
            case TOP: return "up";
            case BOTTOM: return "down";
            case NORTH: return "north";
            case SOUTH: return "south";
            case WEST: return "west";
            case EAST: return "east";
            default: return "north";
        }
    }

    private static String horizontalFacing(float yaw) {
        float y = ((yaw % 360f) + 360f) % 360f;
        if (y >= 315f || y < 45f) return "south";
        if (y < 135f) return "west";
        if (y < 225f) return "north";
        return "east";
    }

    private static String opposite(String facing) {
        switch (facing) {
            case "north": return "south";
            case "south": return "north";
            case "east": return "west";
            case "west": return "east";
            case "up": return "down";
            case "down": return "up";
            default: return facing;
        }
    }

    private static String key(Block b) {
        String n = b.name();
        return n.startsWith("minecraft:") ? n.substring("minecraft:".length()) : n;
    }

    private static Block set(Block b, String key, String value) {
        if (b == null || b.getProperty(key) == null) return b;
        try {
            return b.withProperty(key, value);
        } catch (IllegalArgumentException t) {
            return b;
        }
    }
}
