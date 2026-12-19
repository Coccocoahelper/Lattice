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
    /** Deflection reach and cone (the Bukkit deflect check: 3.4 blocks, normalised dot >= 0.55). */
    public static final double DEFLECT_RANGE = 3.4;
    public static final double DEFLECT_DOT = 0.55;
    public static final long DEFLECT_COOLDOWN_MS = 400;
    /** Ticks before the same player may launch another fireball again (Bukkit 500 ms cooldown). */
    public static final long FIREBALL_COOLDOWN_MS = 500;
    /** Tag holding the player credited for a fireball (reassigned on a deflect). */
    public static final String OWNER_TAG = "bw_fireball_owner";
    private static final java.util.Map<java.util.UUID, Long> LAST_LAUNCH =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, Long>();
    /** Live fireballs, for deflection. */
    private static final java.util.Map<java.util.UUID, EntityProjectile> LIVE =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, EntityProjectile>();
    private static final java.util.Map<java.util.UUID, Long> DEFLECT_AT =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, Long>();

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
        long now = System.currentTimeMillis();
        Long lastLaunch = LAST_LAUNCH.get(shooter.getUuid());
        if (lastLaunch != null && now - lastLaunch < FIREBALL_COOLDOWN_MS) return null;
        LAST_LAUNCH.put(shooter.getUuid(), now);
        Vec v = flightVelocity(shooter.getPosition().direction());
        if (v == null) return null;
        Instance instance = shooter.getInstance();
        Pos p = shooter.getPosition();
        Pos eye = new Pos(p.x(), p.y() + shooter.getEyeHeight(), p.z(), p.yaw(), p.pitch());
        EntityProjectile f = new EntityProjectile(shooter, EntityType.FIREBALL);
        f.setTag(net.minestom.server.tag.Tag.UUID(OWNER_TAG), shooter.getUuid());
        f.setInstance(instance, eye);
        f.setVelocity(v);
        LIVE.put(f.getUuid(), f);
        Task[] hold = new Task[1];
        Pos[] last = { eye };
        int[] still = { 0 };
        hold[0] = MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (f.isRemoved()) { LIVE.remove(f.getUuid()); hold[0].cancel(); return; }
            Pos at = f.getPosition();
            if (at.distance(last[0]) < 0.05) {
                // the ball has stopped: it hits something, so it goes off (radius 3.5, the fireball's)
                if (++still[0] >= 2) {
                    ExplosionKnockback.apply(instance, new Vec(at.x(), at.y(), at.z()), 3.5);
                    try {
                        Object running = Games.gameAtInstance(instance);
                        if (running instanceof LatticeGame rule)
                            rule.onExplosion(instance, new Vec(at.x(), at.y(), at.z()), 3.5, true);
                        net.kyori.adventure.sound.Sound boom = net.kyori.adventure.sound.Sound.sound(
                                net.kyori.adventure.key.Key.key("minecraft:entity.generic.explode"),
                                net.kyori.adventure.sound.Sound.Source.MASTER, 1f, 1f);
                        for (Player viewer : instance.getPlayers())
                            viewer.playSound(boom, at.x(), at.y(), at.z());
                    } catch (Throwable ignored) { }
                    LIVE.remove(f.getUuid());
                    f.remove();
                    hold[0].cancel();
                    return;
                }
            } else { still[0] = 0; last[0] = at; }
            Vec held = flightVelocity(f.getVelocity());
            if (held != null) f.setVelocity(held);
        }).repeat(TaskSchedule.tick(1)).schedule();
        return f;
    }

    /** The player currently credited for a fireball, or null. Deflect reassigns this tag. */
    public static java.util.UUID owner(net.minestom.server.entity.Entity projectile) {
        if (projectile == null) return null;
        try { return projectile.getTag(net.minestom.server.tag.Tag.UUID(OWNER_TAG)); }
        catch (Throwable ignored) { return null; }
    }

    /** The Bukkit deflect test: inside range and inside the crosshair cone (normalised dot >= 0.55). */
    public static boolean inFront(Vec eye, Vec look, Vec target, double maxDist) {
        double dx = target.x() - eye.x(), dy = target.y() - eye.y(), dz = target.z() - eye.z();
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < 1.0E-4 || d > maxDist) return false;
        double ll = Math.sqrt(look.x() * look.x() + look.y() * look.y() + look.z() * look.z());
        if (ll < 1.0E-6) return false;
        return (dx * look.x() + dy * look.y() + dz * look.z()) / (d * ll) >= DEFLECT_DOT;
    }

    /**
     * A sword swing: deflect the closest live fireball in front of the crosshair, sending it back along the
     * hitter's look direction and nudging it 0.6 blocks out so it does not go off on the hitter.
     *
     * @return true when a fireball was deflected
     */
    public static boolean deflect(Player p) {
        if (LIVE.isEmpty()) return false;
        Pos pp = p.getPosition();
        Vec look = pp.direction();
        Vec eye = new Vec(pp.x(), pp.y() + p.getEyeHeight(), pp.z());
        long now = System.currentTimeMillis();
        EntityProjectile best = null;
        double bd = DEFLECT_RANGE;
        for (EntityProjectile f : LIVE.values()) {
            if (f == null || f.isRemoved() || f.getInstance() != p.getInstance()) continue;
            Long last = DEFLECT_AT.get(f.getUuid());
            if (last != null && now - last < DEFLECT_COOLDOWN_MS) continue;
            Pos fp = f.getPosition();
            Vec at = new Vec(fp.x(), fp.y(), fp.z());
            double dx = at.x() - eye.x(), dy = at.y() - eye.y(), dz = at.z() - eye.z();
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d > bd || !inFront(eye, look, at, DEFLECT_RANGE)) continue;
            bd = d;
            best = f;
        }
        if (best == null) return false;
        Vec v = flightVelocity(look);
        if (v == null) return false;
        double ll = Math.sqrt(look.x() * look.x() + look.y() * look.y() + look.z() * look.z());
        best.setVelocity(v);
        best.setTag(net.minestom.server.tag.Tag.UUID(OWNER_TAG), p.getUuid());
        best.teleport(best.getPosition().add(look.x() / ll * 0.6, look.y() / ll * 0.6, look.z() / ll * 0.6));
        DEFLECT_AT.put(best.getUuid(), now);
        try {
            net.kyori.adventure.sound.Sound snd = net.kyori.adventure.sound.Sound.sound(
                    net.kyori.adventure.key.Key.key("minecraft:entity.item.break"),
                    net.kyori.adventure.sound.Sound.Source.MASTER, 0.6f, 1.6f);
            Pos at = best.getPosition();
            for (Player viewer : p.getInstance().getPlayers())
                viewer.playSound(snd, at.x(), at.y(), at.z());
            p.getInstance().sendGroupedPacket(new net.minestom.server.network.packet.server.play.ParticlePacket(
                    net.minestom.server.particle.Particle.SMOKE, at.x(), at.y(), at.z(), 0.1f, 0.1f, 0.1f,
                    0.01f, 4));
        } catch (Throwable ignored) { }
        return true;
    }
}
