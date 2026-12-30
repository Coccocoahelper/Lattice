package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.Material;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.List;

/**
 * The Compact Pop-up Tower, ported from the Bukkit {@code PopUpTower}: a 3x3 wool box with a ladder shaft up the
 * middle and a roofed firing step, the side the player stands on left open. It builds two blocks per tick so the
 * tower rises rather than appearing all at once.
 */
public final class PopUpTowerGadget {

    private PopUpTowerGadget() { }

    /**
     * The tower's cells as {x, y, z, ladderData} where ladderData 0 means team wool and anything else is the
     * Bukkit ladder face (2 north, 3 south, 4 west, 5 east) for the ladder shaft.
     */
    static List<int[]> cells(int bx, int by, int bz, int dx, int dz) {
        List<int[]> out = new ArrayList<int[]>();
        for (int y = 0; y < 3; y++)
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++) {
                    if (x == 0 && z == 0) continue;
                    out.add(new int[]{bx + x, by + y, bz + z, 0});
                }
        int ladderData = dx > 0 ? 5 : dx < 0 ? 4 : dz > 0 ? 2 : 3;
        for (int y = 0; y < 4; y++) out.add(new int[]{bx, by + y, bz, ladderData});
        // roof, with the side we are standing on left open so the player can walk up and out
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) continue;
                if (x == dx && z == dz) continue;
                out.add(new int[]{bx + x, by + 3, bz + z, 0});
            }
        return out;
    }

    /** Build the tower from where the player stands, facing the way they look (Bukkit takes yaw). */
    public static void build(Player owner, BedwarsGame game, int bx, int by, int bz, String team, float yaw) {
        Instance instance = game.instance();
        double rad = Math.toRadians(yaw);
        int dx = (int) Math.round(-Math.sin(rad));
        int dz = (int) Math.round(Math.cos(rad));
        List<int[]> cells = cells(bx, by, bz, dx, dz);
        Material wool = TeamColors.wool(team);
        Task[] task = new Task[1];
        int[] i = {0};
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            for (int n = 0; n < 2 && i[0] < cells.size(); n++, i[0]++) {
                int[] c = cells.get(i[0]);
                if (!instance.isChunkLoaded(c[0] >> 4, c[2] >> 4)) continue;
                if (!instance.getBlock(c[0], c[1], c[2]).air()) continue;
                BlockVec pos = new BlockVec(c[0], c[1], c[2]);
                Block block = Block.fromKey(wool.name());
                if (c[3] != 0) {
                    String facing = c[3] == 2 ? "north" : c[3] == 3 ? "south" : c[3] == 4 ? "west" : "east";
                    block = Block.fromKey("minecraft:ladder").withProperty("facing", facing);
                }
                // blocks of a player like any other: not where nobody may build, and to be broken again
                if (owner != null && game.placeDenial(owner, pos, block) != null) continue;
                instance.setBlock(pos, block);
                if (owner != null) game.onBlockPlaced(owner, pos, block);
            }
            if (i[0] >= cells.size()) task[0].cancel();
        }).repeat(TaskSchedule.tick(1)).schedule();
    }
}
