package net.h2020.minestom.ai.compat.util;

import net.minestom.server.coordinate.Vec;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;

/** A mutable 3D vector with the Bukkit Vector API the AI was written against. */
public class Vector implements Cloneable {

    private double x, y, z;

    public Vector() { }
    public Vector(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
    public Vector(Vec v) { this.x = v.x(); this.y = v.y(); this.z = v.z(); }

    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }
    public int getBlockX() { return (int) Math.floor(x); }
    public int getBlockY() { return (int) Math.floor(y); }
    public int getBlockZ() { return (int) Math.floor(z); }

    public Vector setX(double x) { this.x = x; return this; }
    public Vector setY(double y) { this.y = y; return this; }
    public Vector setZ(double z) { this.z = z; return this; }

    public Vector add(Vector o) { x += o.x; y += o.y; z += o.z; return this; }
    public Vector add(double dx, double dy, double dz) { x += dx; y += dy; z += dz; return this; }
    public Vector subtract(Vector o) { x -= o.x; y -= o.y; z -= o.z; return this; }
    public Vector subtract(double dx, double dy, double dz) { x -= dx; y -= dy; z -= dz; return this; }
    public Vector multiply(Vector o) { x *= o.x; y *= o.y; z *= o.z; return this; }
    public Vector multiply(double s) { x *= s; y *= s; z *= s; return this; }
    public Vector multiply(double sx, double sy, double sz) { x *= sx; y *= sy; z *= sz; return this; }
    public Vector divide(Vector o) { x /= o.x; y /= o.y; z /= o.z; return this; }
    public Vector divide(double s) { x /= s; y /= s; z /= s; return this; }

    public Vector zero() { x = y = z = 0; return this; }

    public Vector normalize() {
        double l = length();
        if (l > 0) { x /= l; y /= l; z /= l; }
        return this;
    }

    public double length() { return Math.sqrt(x * x + y * y + z * z); }
    public double lengthSquared() { return x * x + y * y + z * z; }
    public double distance(Vector o) { return Math.sqrt(distanceSquared(o)); }
    public double distanceSquared(Vector o) {
        double dx = x - o.x, dy = y - o.y, dz = z - o.z;
        return dx * dx + dy * dy + dz * dz;
    }
    public double dot(Vector o) { return x * o.x + y * o.y + z * o.z; }
    public Vector crossProduct(Vector o) {
        double nx = y * o.z - z * o.y, ny = z * o.x - x * o.z, nz = x * o.y - y * o.x;
        x = nx; y = ny; z = nz; return this;
    }
    public double angle(Vector o) {
        double d = dot(o) / (length() * o.length());
        return Math.acos(Math.max(-1, Math.min(1, d)));
    }

    public Vec toVec() { return new Vec(x, y, z); }
    public Location toLocation(World w) { return new Location(w, x, y, z); }

    @Override public Vector clone() { return new Vector(x, y, z); }
    @Override public String toString() { return "(" + x + "," + y + "," + z + ")"; }
}
