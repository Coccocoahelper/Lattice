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
    static final String[] LEVEL2 = {
            "-2,0,0,WOOL", "-1,0,-1,WOOL", "-1,0,0,WOOL", "-1,1,0,WOOL", "-1,0,1,WOOL", "0,0,-2,WOOL",
            "0,0,-1,WOOL", "0,1,-1,WOOL", "0,1,0,WOOL", "0,2,0,WOOL", "0,0,1,WOOL", "0,1,1,WOOL",
            "0,0,2,WOOL", "1,0,-2,WOOL", "1,0,-1,WOOL", "1,1,-1,WOOL", "1,1,0,WOOL", "1,2,0,WOOL",
            "1,0,1,WOOL", "1,1,1,WOOL", "1,0,2,WOOL", "2,0,-1,WOOL", "2,0,0,WOOL", "2,1,0,WOOL",
            "2,0,1,WOOL", "3,0,0,WOOL"
    };
    static final String[] LEVEL3 = {
            "-2,0,0,WOOD", "-1,0,-1,WOOD", "-1,0,0,WOOD", "-1,1,0,WOOD", "-1,0,1,WOOD", "0,0,-2,WOOL",
            "0,0,-1,WOOD", "0,1,-1,WOOL", "0,1,0,WOOD", "0,2,0,WOOL", "0,0,1,WOOD", "0,1,1,WOOL",
            "0,0,2,WOOL", "1,0,-2,WOOL", "1,0,-1,WOOD", "1,1,-1,WOOL", "1,1,0,WOOD", "1,2,0,WOOL",
            "1,0,1,WOOD", "1,1,1,WOOL", "1,0,2,WOOL", "2,0,-1,WOOD", "2,0,0,WOOD", "2,1,0,WOOD",
            "2,0,1,WOOD", "3,0,0,WOOD"
    };
    static final String[] LEVEL4 = {
            "-2,0,0,WOOL", "-1,0,-1,WOOL", "-1,0,0,ENDER_STONE", "-1,1,0,WOOL", "-1,0,1,WOOL", "0,0,-2,WOOL",
            "0,0,-1,ENDER_STONE", "0,1,-1,WOOL", "0,1,0,ENDER_STONE", "0,2,0,WOOL", "0,0,1,ENDER_STONE",
            "0,1,1,WOOL", "0,0,2,WOOL", "1,0,-2,WOOL", "1,0,-1,ENDER_STONE", "1,1,-1,WOOL", "1,1,0,ENDER_STONE",
            "1,2,0,WOOL", "1,0,1,ENDER_STONE", "1,1,1,WOOL", "1,0,2,WOOL", "2,0,-2,WOOL", "2,0,-1,ENDER_STONE",
            "2,1,-1,WOOL", "2,0,0,ENDER_STONE", "2,1,0,ENDER_STONE", "2,2,0,WOOL", "2,0,1,ENDER_STONE",
            "2,1,1,WOOL", "2,0,2,WOOL", "3,0,-1,WOOL", "3,0,0,ENDER_STONE", "3,1,0,WOOL", "3,0,1,WOOL",
            "4,0,0,WOOL"
    };
    static final String[] LEVEL5 = {
            "-1,0,0,ENDER_STONE", "0,0,-1,ENDER_STONE", "0,1,0,ENDER_STONE", "0,0,1,ENDER_STONE",
            "1,0,-1,ENDER_STONE", "1,1,0,ENDER_STONE", "1,0,1,ENDER_STONE", "2,0,-1,ENDER_STONE",
            "2,0,0,ENDER_STONE", "2,1,0,ENDER_STONE", "2,0,1,ENDER_STONE", "3,0,0,ENDER_STONE"
    };
    static final String[][] TEMPLATES = { LEVEL1, LEVEL2, LEVEL3, LEVEL4, LEVEL5 };

    private int levelIndex;   // 0-based index into TEMPLATES
    /** Optional custom shape from /practice beddefence save; null uses the shipped levels. */
    private final java.util.List<String[]> customRows;

    /** Current level's target cells: "x,y,z" -> block name the cell wants (the real cells, not the model's). */
    private final java.util.Map<String, String> target = new java.util.LinkedHashMap<String, String>();
    /** Per-player run: {startTick, placed}. */
    private final java.util.Map<java.util.UUID, int[]> runs =
            new java.util.LinkedHashMap<java.util.UUID, int[]>();
    private final java.util.Map<java.util.UUID, Long> bestMs =
            new java.util.LinkedHashMap<java.util.UUID, Long>();
    private final java.util.Map<java.util.UUID, Integer> done =
            new java.util.LinkedHashMap<java.util.UUID, Integer>();

    public BedDefenceDrill() {
        java.util.List<String> active = BedDefenceTemplates.activeCells();
        if (active != null && !active.isEmpty()) {
            java.util.List<String[]> rows = new java.util.ArrayList<String[]>();
            for (String row : active) {
                String[] c = row.split(",");
                if (c.length >= 4) rows.add(c);
            }
            this.customRows = rows.isEmpty() ? null : rows;
        } else {
            this.customRows = null;
        }
    }

    public int[] run(java.util.UUID id) { return runs.computeIfAbsent(id, k -> new int[2]); }
    public long bestMs(java.util.UUID id) { return bestMs.getOrDefault(id, 0L); }
    public int done(java.util.UUID id) { return done.getOrDefault(id, 0); }

    /** A block placed: if it landed on a target cell of the current level, count it; the first starts the clock. */
    public void placed(java.util.UUID id, int x, int y, int z, int nowTick) {
        if (!target.containsKey(x + "," + y + "," + z)) return;
        int[] r = run(id);
        if (r[0] == 0) r[0] = nowTick;
        r[1]++;
    }

    /** The level is complete: record the run's time (best + count) and reset this player's run. */
    public long finish(java.util.UUID id, int nowTick) {
        int[] r = run(id);
        long ms = r[0] > 0 ? (long) (nowTick - r[0]) * 50L : 0L;
        Long prev = bestMs.get(id);
        if (prev == null || ms < prev) bestMs.put(id, ms);
        done.merge(id, 1, Integer::sum);
        r[0] = 0;
        r[1] = 0;
        return ms;
    }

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
        buildModel(instance);
    }

    /** The block name for a template material: WOOL -> red wool, WOOD -> oak planks, ENDER_STONE -> end stone. */
    static String blockName(String material) {
        if (material.equals("WOOL")) return "minecraft:red_wool";
        if (material.equals("WOOD")) return "minecraft:oak_planks";
        if (material.equals("ENDER_STONE")) return "minecraft:end_stone";
        return "minecraft:" + material.toLowerCase(java.util.Locale.ROOT);
    }

    public int level() { return levelIndex + 1; }
    public int levels() { return customRows == null ? TEMPLATES.length : 1; }

    /** Current target cells as {x,y,z,materialIndex-ish}? Used by bot brains: {x,y,z}. */
    public int[][] targetCells() {
        java.util.List<int[]> out = new java.util.ArrayList<int[]>();
        for (String[] c : currentRows()) {
            out.add(new int[]{BED_X + Integer.parseInt(c[0]), BED_Y + Integer.parseInt(c[1]),
                    BED_Z + Integer.parseInt(c[2])});
        }
        return out.toArray(new int[0][]);
    }

    /** The live level index a bot brain re-arms on (Bukkit levelNow). */
    public int levelNow() { return levelIndex; }

    private java.util.List<String[]> currentRows() {
        if (customRows != null) return customRows;
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        for (String row : TEMPLATES[levelIndex]) out.add(row.split(","));
        return out;
    }

    /** Rebuild the model on the glass shelf for the current level. */
    public void buildModel(Instance instance) {
        for (int x = BED_X + MODEL_DX - 3; x <= BED_X + MODEL_DX + 3; x++)
            for (int z = BED_Z - 3; z <= BED_Z + 3; z++)
                for (int y = BED_Y; y <= BED_Y + 3; y++)
                    instance.setBlock(x, y, z, Block.AIR);
        target.clear();
        for (String[] c : currentRows()) {
            int dx = Integer.parseInt(c[0]), dy = Integer.parseInt(c[1]), dz = Integer.parseInt(c[2]);
            String mat = blockName(c[3]);
            instance.setBlock(BED_X + dx + MODEL_DX, BED_Y + dy, BED_Z + dz, Block.fromKey(mat));
            target.put((BED_X + dx) + "," + (BED_Y + dy) + "," + (BED_Z + dz), mat);
        }
    }

    /** True when every cell of the current level's shape is the right material around the bed. */
    public boolean complete(Instance instance) {
        for (String[] c : currentRows()) {
            int x = BED_X + Integer.parseInt(c[0]), y = BED_Y + Integer.parseInt(c[1]), z = BED_Z + Integer.parseInt(c[2]);
            if (!instance.getBlock(x, y, z).name().equals(blockName(c[3]))) return false;
        }
        return true;
    }

    /** The action-bar line: level, completions and best time. */
    public String hud(java.util.UUID id) {
        long b = bestMs(id);
        return "Defence | done " + done(id) + " | best " + (b == 0 ? "-" : b + "ms") + " | Level " + level();
    }

    /** Advance to the next level (wrapping round the shipped shapes) and rebuild the model. */
    public void advance(Instance instance) {
        for (String key : target.keySet()) {
            String[] c = key.split(",");
            instance.setBlock(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]), Block.AIR);
        }
        levelIndex = (levelIndex + 1) % TEMPLATES.length;
        buildModel(instance);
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
