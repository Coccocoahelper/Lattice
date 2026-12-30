package net.h2020.minestom.ai.compat;

import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.util.Vector;
import net.minestom.server.coordinate.Pos;

/** A mutable position + angle view over Minestom coordinates. */
public class Location implements Cloneable {

    private World world;
    private double x, y, z;
    private float yaw, pitch;

    public Location(World world, double x, double y, double z) { this(world, x, y, z, 0f, 0f); }
    public Location(World world, double x, double y, double z, float yaw, float pitch) {
        this.world = world; this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.pitch = pitch;
    }
    public Location(World world, double x, double y, double z, float yaw, float pitch, boolean unused) {
        this(world, x, y, z, yaw, pitch);
    }

    public World getWorld() { return world; }
    public Location setWorld(World w) { this.world = w; return this; }
    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }
    public Location setX(double x) { this.x = x; return this; }
    public Location setY(double y) { this.y = y; return this; }
    public Location setZ(double z) { this.z = z; return this; }
    public float getYaw() { return yaw; }
    public float getPitch() { return pitch; }
    public Location setYaw(float yaw) { this.yaw = yaw; return this; }
    public Location setPitch(float pitch) { this.pitch = pitch; return this; }
    public int getBlockX() { return (int) Math.floor(x); }
    public int getBlockY() { return (int) Math.floor(y); }
    public int getBlockZ() { return (int) Math.floor(z); }

    public Block getBlock() { return world == null ? null : world.getBlockAt(getBlockX(), getBlockY(), getBlockZ()); }
    public Block getBlockAt() { return getBlock(); }

    public Location add(double dx, double dy, double dz) { x += dx; y += dy; z += dz; return this; }
    public Location add(Vector v) { x += v.getX(); y += v.getY(); z += v.getZ(); return this; }
    public Location add(Location o) { x += o.x; y += o.y; z += o.z; return this; }
    public Location subtract(double dx, double dy, double dz) { x -= dx; y -= dy; z -= dz; return this; }
    public Location subtract(Vector v) { x -= v.getX(); y -= v.getY(); z -= v.getZ(); return this; }
    public Location subtract(Location o) { x -= o.x; y -= o.y; z -= o.z; return this; }
    public Location multiply(double s) { x *= s; y *= s; z *= s; return this; }

    public double distance(Location o) { return Math.sqrt(distanceSquared(o)); }
    public double distanceSquared(Location o) {
        if (o == null) return Double.MAX_VALUE;
        double dx = x - o.x, dy = y - o.y, dz = z - o.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public Vector toVector() { return new Vector(x, y, z); }
    public Vector getDirection() {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        double cp = Math.cos(p);
        return new Vector(-Math.sin(y) * cp, -Math.sin(p), Math.cos(y) * cp);
    }

    public Pos toPos() { return new Pos(x, y, z, yaw, pitch); }

    @Override public Location clone() { return new Location(world, x, y, z, yaw, pitch); }
    /** By value, as Bukkit's: chests and beds are remembered in sets of these. */
    @Override public boolean equals(Object other) {
        return other instanceof Location o && world == o.world && Double.compare(x, o.x) == 0 && Double.compare(y, o.y) == 0
                && Double.compare(z, o.z) == 0 && Float.compare(yaw, o.yaw) == 0 && Float.compare(pitch, o.pitch) == 0;
    }
    @Override public int hashCode() { return java.util.Objects.hash(world, x, y, z, yaw, pitch); }
    @Override public String toString() { return "Location(" + x + "," + y + "," + z + "," + yaw + "," + pitch + ")"; }
}
