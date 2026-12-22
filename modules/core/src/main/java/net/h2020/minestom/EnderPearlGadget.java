package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

/**
 * Ender pearl throwing: Minestom has no pearl entity behaviour, so the projectile is an EntityProjectile whose
 * landing is detected the same way the fireball/bedbug gadgets do (the ball stops). On landing the thrower is
 * teleported to the impact and takes the usual 5 fall damage.
 */
public final class EnderPearlGadget {

    private EnderPearlGadget() { }

    public static EntityProjectile launch(Player shooter) {
        if (shooter == null || shooter.getInstance() == null) return null;
        Instance instance = shooter.getInstance();
        Pos p = shooter.getPosition();
        Pos eye = new Pos(p.x(), p.y() + shooter.getEyeHeight(), p.z(), p.yaw(), p.pitch());
        Vec dir = p.direction();
        if (dir.length() < 1.0E-4) return null;
        EntityProjectile pearl = new EntityProjectile(shooter, EntityType.ENDER_PEARL);
        pearl.setInstance(instance, eye);
        pearl.setVelocity(dir.mul(1.5));
        Pos[] last = { eye };
        int[] still = { 0 };
        Task[] task = new Task[1];
        task[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (pearl.isRemoved()) { task[0].cancel(); return; }
            Pos at = pearl.getPosition();
            if (at.distance(last[0]) < 0.05) {
                if (++still[0] >= 2) {
                    landing(shooter, at);
                    pearl.remove();
                    task[0].cancel();
                    return;
                }
            } else { still[0] = 0; last[0] = at; }
        }).repeat(TaskSchedule.tick(1)).schedule();
        return pearl;
    }

    /** Landing step (also directly callable by the headless selftest). */
    public static void land(Player shooter, Pos at) { landing(shooter, at); }

    private static void landing(Player shooter, Pos at) {
        if (shooter == null || shooter.isRemoved() || shooter.getInstance() == null) return;
        // keep the thrower's view direction, snap the body onto the impact point
        Pos dest = new Pos(at.x(), at.y(), at.z(), shooter.getPosition().yaw(), shooter.getPosition().pitch());
        shooter.teleport(dest);
        try {
            net.minestom.server.entity.damage.Damage dmg =
                    net.minestom.server.entity.damage.Damage.fromPosition(
                            net.minestom.server.registry.RegistryKey.of("minecraft:fall"), at, 5f);
            shooter.damage(dmg);
        } catch (Throwable ignored) { }
    }
}
