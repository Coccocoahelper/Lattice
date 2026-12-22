package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The block-in practice drill, from the Bukkit {@code BlockInDrill}: the trainer's defence 2 built whole around the
 * bed on a radius-6 sandstone platform, the spawn outside on the attacking side, and the kit (wool, oak planks,
 * iron pickaxe). The player breaks a hole, then has to seal it again in the fastest time.
 *
 * <p>Ported so far: the arena, defence 2 (its 26 template cells), the bed, spawn and kit. Recording the hole and
 * timing the seal are not wired yet.
 */
public final class BlockInDrill {

    public static final int BED_X = 0, BED_Y = 65, BED_Z = 0;

    /** Defence 2 from the shipped templates: 26 wool cells relative to the bed's foot block. */
    static final String[] DEFENCE_2 = {
            "-2,0,0", "-1,0,-1", "-1,0,0", "-1,1,0", "-1,0,1", "0,0,-2", "0,0,-1", "0,1,-1", "0,1,0",
            "0,2,0", "0,0,1", "0,1,1", "0,0,2", "1,0,-2", "1,0,-1", "1,1,-1", "1,1,0", "1,2,0", "1,0,1",
            "1,1,1", "1,0,2", "2,0,-1", "2,0,0", "2,1,0", "2,0,1", "3,0,0"
    };

    public Pos spawn() { return new Pos(BED_X + 0.5, BED_Y, BED_Z - 4.5, 0f, 0f); }

    /** Platform (radius 6), the whole defence-2 ring of wool, and the bed. */
    public void build(Instance instance) {
        for (int y = BED_Y - 2; y <= BED_Y - 1; y++)
            for (int x = BED_X - 6; x <= BED_X + 6; x++)
                for (int z = BED_Z - 6; z <= BED_Z + 6; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        for (String cell : DEFENCE_2) {
            String[] c = cell.split(",");
            instance.setBlock(BED_X + Integer.parseInt(c[0]), BED_Y + Integer.parseInt(c[1]),
                    BED_Z + Integer.parseInt(c[2]), Block.fromKey("minecraft:white_wool"));
        }
        Block foot = Block.fromKey("minecraft:red_bed").withProperty("part", "foot").withProperty("facing", "east");
        Block head = Block.fromKey("minecraft:red_bed").withProperty("part", "head").withProperty("facing", "east");
        instance.setBlock(BED_X, BED_Y, BED_Z, foot);
        instance.setBlock(BED_X + 1, BED_Y, BED_Z, head);
    }

    /** Slot 0 wool x32, slot 1 oak planks x32, slot 2 iron pickaxe. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(0, ItemStack.of(Material.WHITE_WOOL, 32));
        inv.setItemStack(1, ItemStack.of(Material.OAK_PLANKS, 32));
        inv.setItemStack(2, ItemStack.of(Material.IRON_PICKAXE));
    }

    /** Per-player broken hole cells, the tick the run started, best time and completions. */
    private final java.util.Map<java.util.UUID, java.util.Set<String>> holes =
            new java.util.LinkedHashMap<java.util.UUID, java.util.Set<String>>();
    private final java.util.Map<java.util.UUID, Integer> startTick =
            new java.util.LinkedHashMap<java.util.UUID, Integer>();
    private final java.util.Map<java.util.UUID, Long> bestMs = new java.util.LinkedHashMap<java.util.UUID, Long>();
    private final java.util.Map<java.util.UUID, Integer> completed =
            new java.util.LinkedHashMap<java.util.UUID, Integer>();

    /** True inside the defence's box around the bed (the Bukkit inDefence check). */
    static boolean inDefence(int x, int y, int z) {
        return x >= BED_X - 3 && x <= BED_X + 5 && z >= BED_Z - 3 && z <= BED_Z + 3
                && y >= BED_Y && y <= BED_Y + 3;
    }

    /** A block broken out of the defence opens the hole; the first one starts the clock. */
    public void onBreak(java.util.UUID id, int x, int y, int z, int nowTick) {
        if (!inDefence(x, y, z)) return;
        holes.computeIfAbsent(id, k -> new java.util.LinkedHashSet<String>()).add(x + "," + y + "," + z);
        startTick.putIfAbsent(id, nowTick);
    }

    /**
     * A block placed: if it fills a hole cell, count it. When the last hole cell is sealed the run is done.
     *
     * @return the run's time in ms when this placement completed the seal, else -1
     */
    public long onPlace(java.util.UUID id, int x, int y, int z, int nowTick) {
        java.util.Set<String> h = holes.get(id);
        if (h == null || h.isEmpty()) return -1;
        if (!h.remove(x + "," + y + "," + z)) return -1;
        if (!h.isEmpty()) return -1;
        Integer st = startTick.remove(id);
        long ms = st == null ? 0L : (long) (nowTick - st) * 50L;
        Long prev = bestMs.get(id);
        if (prev == null || ms < prev) bestMs.put(id, ms);
        completed.merge(id, 1, Integer::sum);
        return ms;
    }

    public int holesOpen(java.util.UUID id) {
        java.util.Set<String> h = holes.get(id);
        return h == null ? 0 : h.size();
    }

    public int completed(java.util.UUID id) { return completed.getOrDefault(id, 0); }
    public long bestMs(java.util.UUID id) { return bestMs.getOrDefault(id, 0L); }

    /** Learned holes for the bot brain. Minestom ships one default front hole so the drill is runnable. */
    public java.util.List<int[][]> holeSets() {
        java.util.List<int[][]> out = new java.util.ArrayList<int[][]>();
        out.add(new int[][]{{BED_X, BED_Y + 1, BED_Z - 2}});
        return out;
    }

    /** The HUD line: holes open, completions, best time. */
    public String hud(java.util.UUID id) {
        return "Block in | " + holesOpen(id) + " holes open | " + completed(id) + " done | Best "
                + (bestMs(id) == 0 ? "-" : bestMs(id) + "ms");
    }
}
