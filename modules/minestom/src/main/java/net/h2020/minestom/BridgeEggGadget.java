package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.Material;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

/**
 * The Bed Wars bridge egg: a thrown egg that lays a trail of the thrower's team wool two blocks under its path.
 *
 * <p>The Bukkit rules: no blocks closer than 2.2 blocks to where it was thrown (so the thrower does not get
 * boxed in), none further than 32 blocks, and the trail stops after 40 ticks or when the egg lands.
 */
public final class BridgeEggGadget {

    public static final int MAX_TICKS = 40;
    public static final double MAX_DISTANCE = 32.0;
    public static final double MIN_DISTANCE = 2.2;
    /** Rough vanilla throw speed, blocks per tick. */
    public static final double THROW_SPEED = 1.4;

    private BridgeEggGadget() { }

    /** The Bukkit gate: the trail places only between 2.2 and 32 blocks from the throw and within 40 ticks. */
    static boolean trailPlaces(double fromStart, int ticks) {
        return ticks <= MAX_TICKS && fromStart >= MIN_DISTANCE && fromStart <= MAX_DISTANCE;
    }

    /** Launch a bridge egg for a team: an EGG projectile that lays that team's wool under its path. */
    public static EntityProjectile launch(Player thrower, String team) {
        Material wool = TeamColors.wool(team);
        Instance instance = thrower.getInstance();
        Pos p = thrower.getPosition();
        Pos eye = new Pos(p.x(), p.y() + thrower.getEyeHeight(), p.z(), p.yaw(), p.pitch());
        EntityProjectile egg = new EntityProjectile(thrower, EntityType.EGG);
        egg.setInstance(instance, eye);
        Vec dir = p.direction();
        egg.setVelocity(dir.mul(THROW_SPEED));
        Pos start = p;
        Task[] task = new Task[1];
        int[] ticks = {0};
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            ticks[0]++;
            if (egg.isRemoved() || ticks[0] > MAX_TICKS) { task[0].cancel(); return; }
            Pos l = egg.getPosition();
            double dx = l.x() - start.x(), dy = l.y() - start.y(), dz = l.z() - start.z();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > MAX_DISTANCE) { egg.remove(); task[0].cancel(); return; }
            if (!trailPlaces(dist, ticks[0])) return;
            int bx = (int) Math.floor(l.x()), by = (int) Math.floor(l.y()) - 2, bz = (int) Math.floor(l.z());
            if (!instance.isChunkLoaded(bx >> 4, bz >> 4)) return;
            Block there = instance.getBlock(bx, by, bz);
            if (there.air()) instance.setBlock(bx, by, bz, Block.fromKey(wool.name()));
        }).repeat(TaskSchedule.tick(1)).schedule();
        return egg;
    }
}
