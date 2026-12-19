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
 * The Bed Wars fireball gadget: a fire charge launched along the player's look direction at Hypixel's constant
 * ~26.9 blocks/s (vanilla 1.8 fireballs accelerate, so the speed is held every tick like the Bukkit gadget does).
 */
public final class FireballGadget {

    /** 26.872 blocks per second, per tick - the same constant the Bukkit gadget uses. */
    public static final double SPEED = 26.872 / 20.0;

    private FireballGadget() { }

    /** Velocity along a direction at the constant fireball speed, or null when the direction is zero. */
    public static Vec flightVelocity(Vec direction) {
        double len = Math.sqrt(direction.x() * direction.x() + direction.y() * direction.y()
                + direction.z() * direction.z());
        if (len < 1.0E-6) return null;
        return new Vec(direction.x() / len * SPEED, direction.y() / len * SPEED, direction.z() / len * SPEED);
    }

    /** Launch a fireball from the player's eyes along their look direction; the speed is held every tick. */
    public static EntityProjectile launch(Player shooter) {
        Vec v = flightVelocity(shooter.getPosition().direction());
        if (v == null) return null;
        Instance instance = shooter.getInstance();
        Pos p = shooter.getPosition();
        Pos eye = new Pos(p.x(), p.y() + shooter.getEyeHeight(), p.z(), p.yaw(), p.pitch());
        EntityProjectile f = new EntityProjectile(shooter, EntityType.FIREBALL);
        f.setInstance(instance, eye);
        f.setVelocity(v);
        Task[] hold = new Task[1];
        hold[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (f.isRemoved()) { hold[0].cancel(); return; }
            Vec held = flightVelocity(f.getVelocity());
            if (held != null) f.setVelocity(held);
        }).repeat(TaskSchedule.tick(1)).schedule();
        return f;
    }
}
