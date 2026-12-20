package net.h2020.minestom.ai.compat.entity;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.util.Vector;
import net.minestom.server.coordinate.Vec;

import java.util.UUID;

/** Base compat entity wrapping a Minestom entity (or a synthetic one for event stubs). */
public class Entity {

    private static final java.util.WeakHashMap<net.minestom.server.entity.Entity, Entity> CACHE = new java.util.WeakHashMap<>();
    protected final net.minestom.server.entity.Entity raw;
    protected final UUID id;
    protected final String type;

    protected Entity(net.minestom.server.entity.Entity raw, String type) {
        this.raw = raw;
        this.id = raw == null ? UUID.randomUUID() : raw.getUuid();
        this.type = type;
    }

    public static synchronized Entity of(net.minestom.server.entity.Entity e) {
        if (e == null) return null;
        if (e instanceof net.minestom.server.entity.Player) return Player.of((net.minestom.server.entity.Player) e);
        Entity w = CACHE.get(e);
        if (w == null) {
            String t = e.getEntityType() == null ? "entity" : e.getEntityType().key().value();
            w = new Entity(e, t);
            CACHE.put(e, w);
        }
        return w;
    }

    public static Location locationOf(net.minestom.server.entity.Entity e) {
        if (e == null) return null;
        net.minestom.server.coordinate.Pos p = e.getPosition();
        return new Location(World.of(e.getInstance()), p.x(), p.y(), p.z(), p.yaw(), p.pitch());
    }

    public net.minestom.server.entity.Entity raw() { return raw; }
    public UUID getUniqueId() { return id; }
    public int getEntityId() { return raw == null ? 0 : raw.getEntityId(); }

    public Location getLocation() {
        if (raw == null) return null;
        net.minestom.server.coordinate.Pos p = raw.getPosition();
        return new Location(World.of(raw.getInstance()), p.x(), p.y(), p.z(), p.yaw(), p.pitch());
    }

    public World getWorld() {
        return raw == null ? null : World.of(raw.getInstance());
    }

    public Vector getVelocity() {
        if (raw == null) return new Vector();
        Vec v = raw.getVelocity();
        double tps = net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get();
        return new Vector(v.x() / tps, v.y() / tps, v.z() / tps);
    }

    public void setVelocity(Vector v) {
        if (raw != null && v != null) {
            double tps = net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get();
            raw.setVelocity(v.toVec().mul(tps));
        }
    }

    public boolean isDead() { return raw == null || raw.isRemoved(); }
    public boolean isOnGround() { return raw != null && raw.isOnGround(); }
    public int getFireTicks() {
        return raw instanceof net.minestom.server.entity.LivingEntity
                ? ((net.minestom.server.entity.LivingEntity) raw).getFireTicks() : 0;
    }
    public double getHealth() {
        return raw instanceof net.minestom.server.entity.LivingEntity
                ? ((net.minestom.server.entity.LivingEntity) raw).getHealth() : 20;
    }
    public String getType() { return type; }

    public boolean teleport(Location l) {
        if (raw == null || l == null) return false;
        raw.teleport(l.toPos());
        return true;
    }

    public Location getEyeLocation() {
        Location l = getLocation();
        if (l == null) return null;
        return l.add(0, 1.62, 0);
    }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Entity)) return false;
        return id.equals(((Entity) o).id);
    }
    @Override public int hashCode() { return id.hashCode(); }
    @Override public String toString() { return "Entity(" + type + "," + id + ")"; }
}
