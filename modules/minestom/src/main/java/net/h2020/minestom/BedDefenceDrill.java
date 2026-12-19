package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The bed-defence practice drill, from the Bukkit {@code BedDefenceDrill}: a sandstone platform with the bed on it,
 * a glass shelf 11 blocks to the left holding the model to copy, and the kit (red wool, ender stone, oak planks,
 * wooden pickaxe).
 *
 * <p>Ported so far: the arena, the bed and the level 1 model (the nine wool cells the Bukkit drill ships with) and
 * the kit. The level flow, the placement checking and the clock are not wired yet.
 */
public final class BedDefenceDrill {

    public static final int BED_X = 0, BED_Z = 0, BASE_Y = 64;
    public static final int BED_Y = BASE_Y + 1;
    public static final int MODEL_DX = -11;

    /** Level 1 from the shipped templates: cells relative to the bed's foot block. */
    static final String[] LEVEL1 = {
            "-1,0,0,WOOL", "0,0,-1,WOOL", "0,1,0,WOOL", "0,0,1,WOOL", "1,0,-1,WOOL", "1,1,0,WOOL",
            "1,0,1,WOOL", "2,0,0,WOOL", "2,1,0,WOOL"
    };

    public Pos spawn() { return new Pos(BED_X + 0.5, BASE_Y + 1, BED_Z + 5.5, 180f, 0f); }

    /** Platform (radius 7), glass shelf, the bed and the level-1 model on the shelf. */
    public void build(Instance instance) {
        for (int y = BASE_Y - 1; y <= BASE_Y; y++)
            for (int x = BED_X - 7; x <= BED_X + 7; x++)
                for (int z = BED_Z - 7; z <= BED_Z + 7; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        for (int x = BED_X + MODEL_DX - 3; x <= BED_X + MODEL_DX + 3; x++)
            for (int z = BED_Z - 3; z <= BED_Z + 3; z++)
                instance.setBlock(x, BASE_Y, z, Block.fromKey("minecraft:glass"));
        buildBed(instance, BED_X);
        for (String row : LEVEL1) {
            String[] c = row.split(",");
            int dx = Integer.parseInt(c[0]), dy = Integer.parseInt(c[1]), dz = Integer.parseInt(c[2]);
            String m = c[3].equals("WOOL") ? "minecraft:red_wool" : "minecraft:oak_planks";
            instance.setBlock(BED_X + dx + MODEL_DX, BED_Y + dy, BED_Z + dz, Block.fromKey(m));
        }
    }

    /** The bed: foot at (x, BED_Y, 0), head one east, both facing east (modern part + facing properties). */
    private void buildBed(Instance instance, int x) {
        Block foot = Block.fromKey("minecraft:red_bed").withProperty("part", "foot").withProperty("facing", "east");
        Block head = Block.fromKey("minecraft:red_bed").withProperty("part", "head").withProperty("facing", "east");
        instance.setBlock(x, BED_Y, BED_Z, foot);
        instance.setBlock(x + 1, BED_Y, BED_Z, head);
    }

    /** Slot 0 red wool x64, slot 1 end stone x64, slot 2 oak planks x64, slot 8 wooden pickaxe. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(0, ItemStack.of(Material.RED_WOOL, 64));
        inv.setItemStack(1, ItemStack.of(Material.END_STONE, 64));
        inv.setItemStack(2, ItemStack.of(Material.OAK_PLANKS, 64));
        inv.setItemStack(8, ItemStack.of(Material.WOODEN_PICKAXE));
    }
}
