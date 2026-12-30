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

import java.util.UUID;

/**
 * The Bed Wars mob gadgets: the Bedbug (a silverfish, 15 seconds) and the Dream Defender (an iron golem, 240
 * seconds). Both carry their label above them and go away when their time is up.
 *
 * <p>They run their own tick AI (pathfind, melee attack) because Minestom ships no vanilla mob AI.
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
        return spawnBedbug(instance, at, game, team, null);
    }

    public static Entity spawnBedbug(Instance instance, Pos at, BedwarsGame game, String team, UUID owner) {
        Entity e = spawnBedbug(instance, at);
        if (owner != null) e.setTag(net.minestom.server.tag.Tag.UUID("bw_owner"), owner);
        e.setTag(net.minestom.server.tag.Tag.String("bw_label"), "Bedbug");
        e.setCustomName(Component.text(TeamColors.chat(team) + "Bedbug"));
        tickName(e, team, "Bedbug", BEDBUG_TICKS);
        chase(instance, e, game, team, 12.0);
        return e;
    }

    /** A Dream Defender that chases enemy players within 20 blocks, the Bukkit range. */
    public static Entity spawnDreamDefender(Instance instance, Pos at, BedwarsGame game, String team) {
        return spawnDreamDefender(instance, at, game, team, null);
    }

    public static Entity spawnDreamDefender(Instance instance, Pos at, BedwarsGame game, String team, UUID owner) {
        Entity e = spawnDreamDefender(instance, at);
        if (owner != null) e.setTag(net.minestom.server.tag.Tag.UUID("bw_owner"), owner);
        e.setTag(net.minestom.server.tag.Tag.String("bw_label"), "Dream Defender");
        e.setCustomName(Component.text(TeamColors.chat(team) + "Dream Defender"));
        tickName(e, team, "Dream Defender", DEFENDER_TICKS);
        chase(instance, e, game, team, 20.0);
        return e;
    }

    /** Timed, team-coloured name label every second, like Bukkit's "[0:15] Red Bedbug" bar. */
    private static void tickName(Entity e, String team, String label, int lifetimeTicks) {
        int[] left = { lifetimeTicks };
        Task[] task = new Task[1];
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (e.isRemoved() || left[0] <= 0) { task[0].cancel(); return; }
            int secs = Math.max(0, left[0] / 20);
            String clock = (secs / 60) + ":" + String.format("%02d", secs % 60);
            e.setCustomName(Component.text("\u00a78[\u00a7e" + clock + "\u00a78] "
                    + TeamColors.chat(team) + label + " \u00a7a" + "\u258c".repeat(10)));
            left[0] -= 20;
        }).repeat(TaskSchedule.tick(20)).schedule();
    }

    /** One chase step of {@code step} blocks toward a target in the xz plane, or null if they are on the same spot. */
    static Vec stepToward(Pos from, Pos to, double step) {
        double dx = to.x() - from.x(), dz = to.z() - from.z();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return null;
        return new Vec(dx / len * step, 0, dz / len * step);
    }

    /**
     * Own tick AI for the Bedbug and Dream Defender: pathfind toward the nearest enemy player in range (a
     * steer step with obstacle avoidance, step-up/step-down and side sliding so they walk around walls instead
     * of into them), and attack in melee (silverfish bite 1.0, iron golem smash 4.0) every second when in reach.
     * Minestom ships no vanilla mob pathfinding/attack AI, so this drives the entity directly.
     */
    public static void chase(Instance instance, Entity mob, BedwarsGame game, String team, double range) {
        final boolean defender = mob.getEntityType() == EntityType.IRON_GOLEM;
        final double attackRange = defender ? 2.4 : 1.5;
        final float hitDamage = defender ? 4.0f : 1.0f;
        final int[] tick = { 0 };
        Task[] task = new Task[1];
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (mob.isRemoved()) { task[0].cancel(); return; }
            tick[0] += 5;
            chaseTick(instance, mob, game, team, range, defender, attackRange, hitDamage, tick[0]);
        }).repeat(TaskSchedule.tick(5)).schedule();
    }

    /** One AI step of the Bedbug/Dream Defender (also callable directly by the headless selftest). */
    public static void chaseTick(Instance instance, Entity mob, BedwarsGame game, String team, double range,
                                 boolean defender, double attackRange, float hitDamage, int tick) {
        if (mob == null || mob.isRemoved() || game == null) return;
        net.minestom.server.entity.Player best = null;
        double bestD = range * range;
        for (net.minestom.server.entity.Player p : instance.getPlayers()) {
            String pt = game.teamOf(p.getUuid());
            if (pt == null || pt.equals(team)) continue;
            double d = p.getPosition().distance(mob.getPosition());
            if (d < bestD) { bestD = d; best = p; }
        }
        if (best == null) return;
        double dist = mob.getPosition().distance(best.getPosition());
        if (dist <= attackRange) {
            if (tick % 20 == 0) {
                try {
                    net.minestom.server.entity.damage.Damage dmg =
                            new net.minestom.server.entity.damage.Damage(
                                    net.minestom.server.registry.RegistryKey.of("minecraft:mob_attack"),
                                    mob, mob, mob.getPosition(), hitDamage);
                    best.damage(dmg);
                } catch (Throwable ignored) { }
            }
            return;
        }
        Vec step = pathStep(instance, mob, best.getPosition(), 0.25);
        if (step != null) mob.teleport(mob.getPosition().add(step));
    }

    /** One steering step around obstacles: straight line first, then rotated headings, then a 1-block step up/down. */
    static Vec pathStep(Instance instance, Entity mob, Pos target, double step) {
        Pos from = mob.getPosition();
        double dx = target.x() - from.x(), dz = target.z() - from.z();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return null;
        double bx = dx / len, bz = dz / len;
        double[] turns = { 0, 0.6, -0.6, 1.2, -1.2, 1.9, -1.9 };
        for (double turn : turns) {
            double cos = Math.cos(turn), sin = Math.sin(turn);
            double ux = bx * cos - bz * sin, uz = bx * sin + bz * cos;
            double nx = from.x() + ux * step, nz = from.z() + uz * step;
            double ny = from.y();
            boolean blocked = !passable(instance, nx, ny, nz) || !passable(instance, nx, ny + 1, nz);
            if (!blocked) {
                // stay on a floor when possible (do not walk off an island edge)
                if (passable(instance, nx, ny - 1, nz) && Math.abs(target.y() - ny) < 1.5) return new Vec(ux * step, 0, uz * step);
                if (target.y() < ny - 0.5) return new Vec(ux * step, -1.0, uz * step);
                return new Vec(ux * step, 0, uz * step);
            }
            // step up one block if the obstacle is a single block and there is headroom above it
            if (passable(instance, nx, ny + 1, nz) && passable(instance, nx, ny + 2, nz)) {
                return new Vec(ux * step, 1.0, uz * step);
            }
        }
        // target is below: walk off / drop one block toward it
        if (target.y() < from.y() - 0.6 && passable(instance, from.x() + bx * step, from.y() - 1, from.z() + bz * step))
            return new Vec(bx * step, -1.0, bz * step);
        return null;
    }

    private static boolean passable(Instance instance, double x, double y, double z) {
        net.minestom.server.instance.block.Block b =
                instance.getBlock((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        return b == null || !b.solid();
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
        ball.setVelocity(direction.mul(1.4 * net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND));
        Task[] task = new Task[1];
        Pos[] last = {from};
        int[] still = {0};
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (ball.isRemoved()) { task[0].cancel(); return; }
            Pos at = ball.getPosition();
            boolean hit = instance.getNearbyEntities(at, 1.5).stream().anyMatch(e -> e != thrower
                    && e instanceof net.minestom.server.entity.Player p && !game.isGhost(p)
                    && p.getBoundingBox().grow(0.6, 0.6, 0.6).boundingBoxRayIntersectionCheck(
                            last[0].asVec(), at.sub(last[0]).asVec(), p.getPosition().sub(0, 0.3, 0)));
            if (hit || at.distance(last[0]) < 0.05) {
                if (hit || ++still[0] >= 2) {
                    spawnBedbug(instance, at, game, team, thrower.getUuid());
                    ball.remove();
                    task[0].cancel();
                }
            } else { still[0] = 0; last[0] = at; }
        }).repeat(TaskSchedule.tick(1)).schedule();
        return ball;
    }
}
