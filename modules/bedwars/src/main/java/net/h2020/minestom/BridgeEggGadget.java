package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.ServerFlag;
import net.minestom.server.coordinate.BlockVec;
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

import java.util.Random;

/**
 * The Bed Wars bridge egg: a thrown egg that lays a trail of the thrower's team wool two blocks under its path.
 *
 * <p>The Bukkit rules: no blocks closer than 2.2 blocks to where it was thrown (so the thrower does not get
 * boxed in), none further than 32 blocks, and the trail stops after 40 ticks or when the egg lands. Each block of the
 * way gets the centre block plus a random side neighbour with the same 1-in-3 chance and respects the game's build
 * rules. The egg flies faster than a block a tick, so what lies between two ticks is filled as well: no holes.
 */
public final class BridgeEggGadget {

    public static final int MAX_TICKS = 40;
    public static final double MAX_DISTANCE = 32.0;
    public static final double MIN_DISTANCE = 2.2;
    /** Rough vanilla throw speed, blocks per tick. */
    public static final double THROW_SPEED = 1.4;
    private static final Random RANDOM = new Random();

    private BridgeEggGadget() { }

    /** The Bukkit gate: the trail places only between 2.2 and 32 blocks from the throw and within 40 ticks. */
    static boolean trailPlaces(double fromStart, int ticks) {
        return ticks <= MAX_TICKS && fromStart >= MIN_DISTANCE && fromStart <= MAX_DISTANCE;
    }

    /** Launch a bridge egg for a team: an EGG projectile that lays that team's wool under its path. */
    public static EntityProjectile launch(Player thrower, String team) {
        return launch(thrower, team, null);
    }

    public static EntityProjectile launch(Player thrower, String team, BedwarsGame game) {
        Material wool = TeamColors.wool(team);
        Block woolBlock = Block.fromKey(wool.name());
        Instance instance = thrower.getInstance();
        Pos p = thrower.getPosition();
        Pos eye = new Pos(p.x(), p.y() + thrower.getEyeHeight(), p.z(), p.yaw(), p.pitch());
        EntityProjectile egg = new EntityProjectile(thrower, EntityType.EGG);
        egg.setInstance(instance, eye);
        Vec dir = p.direction();
        egg.setVelocity(dir.mul(THROW_SPEED * ServerFlag.SERVER_TICKS_PER_SECOND));
        Pos start = p;
        Task[] task = new Task[1];
        int[] ticks = {0};
        Pos[] last = {eye};
        BlockVec[] laid = {null};
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            ticks[0]++;
            if (egg.isRemoved() || ticks[0] > MAX_TICKS) { egg.remove(); task[0].cancel(); return; }
            Pos l = egg.getPosition();
            double dx = l.x() - start.x(), dy = l.y() - start.y(), dz = l.z() - start.z();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > MAX_DISTANCE) { egg.remove(); task[0].cancel(); return; }
            Pos before = last[0];
            last[0] = l;
            Vec vel = egg.getVelocity();
            boolean alongX = Math.abs(vel.x()) > Math.abs(vel.z()), any = false;
            int steps = Math.max(1, (int) Math.ceil(before.distance(l) / 0.4));
            for (int i = 1; i <= steps; i++) {
                Pos at = before.add(l.sub(before).mul((double) i / steps));
                BlockVec cell = new BlockVec((int) Math.floor(at.x()), (int) Math.floor(at.y()) - 2, (int) Math.floor(at.z()));
                if (cell.equals(laid[0]) || !trailPlaces(at.distance(start), ticks[0])) continue;
                laid[0] = cell;
                int bx = cell.blockX(), by = cell.blockY(), bz = cell.blockZ();
                any |= place(instance, game, thrower, bx, by, bz, woolBlock);
                if (RANDOM.nextInt(3) == 0)
                    any |= place(instance, game, thrower, alongX ? bx : bx + 1, by, alongX ? bz + 1 : bz, woolBlock);
                if (RANDOM.nextInt(3) == 0)
                    any |= place(instance, game, thrower, alongX ? bx : bx - 1, by, alongX ? bz - 1 : bz, woolBlock);
            }
            if (any && ticks[0] % 2 == 0) {
                for (Player viewer : instance.getPlayers())
                    viewer.playSound(BedwarsSounds.CHICKEN_EGG_POP, l.x(), l.y(), l.z());
            }
        }).repeat(TaskSchedule.tick(1)).schedule();
        return egg;
    }

    private static boolean place(Instance instance, BedwarsGame game, Player thrower, int x, int y, int z,
                                 Block wool) {
        if (!instance.isChunkLoaded(x >> 4, z >> 4)) return false;
        if (!instance.getBlock(x, y, z).air()) return false;
        BlockVec pos = new BlockVec(x, y, z);
        if (game != null && game.placeDenial(thrower, pos, wool) != null) return false;
        instance.setBlock(x, y, z, wool);
        if (game != null) game.onBlockPlaced(thrower, pos, wool);
        return true;
    }
}
