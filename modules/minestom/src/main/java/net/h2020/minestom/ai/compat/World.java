package net.h2020.minestom.ai.compat;

import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/** A Minestom Instance seen through the read-only Bukkit world methods the AI uses. */
public final class World {

    private static final WeakHashMap<Instance, World> CACHE = new WeakHashMap<>();
    private final Instance instance;

    private World(Instance instance) { this.instance = instance; }

    public static synchronized World of(Instance instance) {
        if (instance == null) return null;
        World w = CACHE.get(instance);
        if (w == null) { w = new World(instance); CACHE.put(instance, w); }
        return w;
    }

    public Instance instance() { return instance; }

    public String getName() { return instance.getDimensionName(); }
    public long getTime() { return 0L; }

    public Block getBlockAt(int x, int y, int z) { return new Block(this, x, y, z); }
    public Block getBlockAt(Location l) { return getBlockAt(l.getBlockX(), l.getBlockY(), l.getBlockZ()); }

    public boolean isChunkLoaded(int x, int z) { return instance.isChunkLoaded(x, z); }

    public List<Player> getPlayers() {
        List<Player> out = new ArrayList<>();
        for (net.minestom.server.entity.Player p : instance.getPlayers()) {
            Player w = Player.of(p);
            if (w != null && w.isOnline()) out.add(w);
        }
        return out;
    }

    public List<Entity> getEntities() {
        List<Entity> out = new ArrayList<>();
        for (net.minestom.server.entity.Entity e : instance.getEntities()) out.add(Entity.of(e));
        return out;
    }

    public List<Entity> getNearbyEntities(Location at, double dx, double dy, double dz) {
        List<Entity> out = new ArrayList<>();
        for (net.minestom.server.entity.Entity e : instance.getNearbyEntities(at.toPos(), Math.max(dx, Math.max(dy, dz)))) {
            Location l = Entity.locationOf(e);
            if (Math.abs(l.getX() - at.getX()) <= dx && Math.abs(l.getY() - at.getY()) <= dy
                    && Math.abs(l.getZ() - at.getZ()) <= dz) out.add(Entity.of(e));
        }
        return out;
    }

    @Override public String toString() { return "World(" + getName() + ")"; }
}
