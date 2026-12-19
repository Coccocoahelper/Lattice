package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

/**
 * The Bed Wars sponge: a placed sponge soaks up water in a growing cube for six runs (every 10 ticks, radius
 * min(4, run + 1)), then pops and disappears - the Bukkit gadget's shape. Minestom has no water flow, so the
 * soaked blocks simply become air.
 */
public final class SpongeGadget {

    public static final int RUNS = 6;

    private SpongeGadget() { }

    /** The cube radius a run soaks: 1, 2, 3, 4, 4, 4 ... capped at 4, the Bukkit rule. */
    static int radiusFor(int run) {
        return Math.min(4, run + 1);
    }

    /** Start soaking at a placed sponge. */
    public static void start(Instance instance, BlockVec pos) {
        Task[] task = new Task[1];
        int[] runs = {0};
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (!instance.isChunkLoaded(pos.blockX() >> 4, pos.blockZ() >> 4)) { task[0].cancel(); return; }
            if (runs[0]++ > RUNS) {
                if (instance.getBlock(pos).name().equals("minecraft:sponge"))
                    instance.setBlock(pos, Block.AIR);
                task[0].cancel();
                return;
            }
            int r = radiusFor(runs[0]);
            for (int x = -r; x <= r; x++)
                for (int y = -r; y <= r; y++)
                    for (int z = -r; z <= r; z++) {
                        int wx = pos.blockX() + x, wy = pos.blockY() + y, wz = pos.blockZ() + z;
                        if (instance.getBlock(wx, wy, wz).name().equals("minecraft:water"))
                            instance.setBlock(wx, wy, wz, Block.AIR);
                    }
        }).delay(TaskSchedule.tick(1)).repeat(TaskSchedule.tick(10)).schedule();
    }
}
