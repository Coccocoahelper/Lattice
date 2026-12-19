package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.instance.Instance;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

/**
 * The Bed Wars mob gadgets: the Bedbug (a silverfish, 15 seconds) and the Dream Defender (an iron golem, 240
 * seconds). Both carry their label above them and go away when their time is up.
 *
 * <p>The Bukkit version also makes them chase enemy players; Minestom has no built-in mob AI, so the chase is not
 * ported - they stand where they were spawned.
 */
public final class MobGadgets {

    public static final int BEDBUG_TICKS = 15 * 20;
    public static final int DEFENDER_TICKS = 240 * 20;

    private MobGadgets() { }

    public static Entity spawnBedbug(Instance instance, Pos at) {
        return spawn(instance, EntityType.SILVERFISH, at, "Bedbug", BEDBUG_TICKS);
    }

    public static Entity spawnDreamDefender(Instance instance, Pos at) {
        return spawn(instance, EntityType.IRON_GOLEM, at, "Dream Defender", DEFENDER_TICKS);
    }

    /** A Bedbug that chases enemy players within 12 blocks, the Bukkit range. */
    public static Entity spawnBedbug(Instance instance, Pos at, BedwarsGame game, String team) {
        Entity e = spawnBedbug(instance, at);
        chase(instance, e, game, team, 12.0);
        return e;
    }

    /** A Dream Defender that chases enemy players within 20 blocks, the Bukkit range. */
    public static Entity spawnDreamDefender(Instance instance, Pos at, BedwarsGame game, String team) {
        Entity e = spawnDreamDefender(instance, at);
        chase(instance, e, game, team, 20.0);
        return e;
    }

    /** One chase step of {@code step} blocks toward a target in the xz plane, or null if they are on the same spot. */
    static Vec stepToward(Pos from, Pos to, double step) {
        double dx = to.x() - from.x(), dz = to.z() - from.z();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return null;
        return new Vec(dx / len * step, 0, dz / len * step);
    }

    /**
     * Every 10 ticks, step a mob 0.25 blocks toward the nearest enemy player within range - the Bukkit target
     * pick (enemy team, range 12 for the Bedbug and 20 for the Dream Defender). A simple walk step, not the
     * Bukkit pathfinding.
     */
    public static void chase(Instance instance, Entity mob, BedwarsGame game, String team, double range) {
        Task[] task = new Task[1];
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (mob.isRemoved()) { task[0].cancel(); return; }
            net.minestom.server.entity.Player best = null;
            double bestD = range * range;
            for (net.minestom.server.entity.Player p : instance.getPlayers()) {
                String pt = game.teamOf(p.getUuid());
                if (pt == null || pt.equals(team)) continue;
                double d = p.getPosition().distance(mob.getPosition());
                if (d < bestD) { bestD = d; best = p; }
            }
            if (best == null) return;
            Vec step = stepToward(mob.getPosition(), best.getPosition(), 0.25);
            if (step != null) mob.teleport(mob.getPosition().add(step));
        }).repeat(TaskSchedule.tick(10)).schedule();
    }

    static Entity spawn(Instance instance, EntityType type, Pos at, String label, int ticks) {
        Entity e = new Entity(type);
        e.setCustomName(Component.text(label));
        e.setCustomNameVisible(true);
        e.setInstance(instance, at);
        MinecraftServer.getSchedulerManager().buildTask(e::remove).delay(TaskSchedule.tick(ticks)).schedule();
        return e;
    }

    /**
     * Throw a snowball that hatches into a Bedbug where it lands - the Bukkit bedbug is a thrown snowball whose
     * hit spawns the silverfish. Landing is detected the same way the fireball detects impact: the ball stops.
     */
    public static EntityProjectile throwBedbug(Instance instance, Pos from, Vec direction, Entity thrower,
                                               BedwarsGame game, String team) {
        EntityProjectile ball = new EntityProjectile(thrower, EntityType.SNOWBALL);
        ball.setInstance(instance, from);
        ball.setVelocity(direction.mul(1.4));
        Task[] task = new Task[1];
        Pos[] last = {from};
        int[] still = {0};
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (ball.isRemoved()) { task[0].cancel(); return; }
            Pos at = ball.getPosition();
            if (at.distance(last[0]) < 0.05) {
                if (++still[0] >= 2) {
                    spawnBedbug(instance, at, game, team);
                    ball.remove();
                    task[0].cancel();
                }
            } else { still[0] = 0; last[0] = at; }
        }).repeat(TaskSchedule.tick(1)).schedule();
        return ball;
    }
}
