package net.h2020.minestom.ai.compat.block;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.World;
import net.minestom.server.instance.block.Block.Getter;

/** A block position in a compat World, read through to the Minestom instance. */
public class Block {

    protected final World world;
    protected final int x, y, z;

    public Block(World world, int x, int y, int z) { this.world = world; this.x = x; this.y = y; this.z = z; }

    public World getWorld() { return world; }
    public int getX() { return x; }
    public int getY() { return y; }
    public int getZ() { return z; }
    public Location getLocation() { return new Location(world, x, y, z); }

    public net.minestom.server.instance.block.Block raw() {
        if (world == null) return net.minestom.server.instance.block.Block.AIR;
        return world.instance().getBlock(x, y, z);
    }

    public Material getType() {
        net.minestom.server.instance.block.Block b = raw();
        return b == null ? Material.AIR : Material.fromBlockKey(b.key().value());
    }

    public void setType(Material m) {
        if (world == null || m == null) return;
        net.minestom.server.instance.block.Block b = net.minestom.server.instance.block.Block.fromKey(m.blockKey());
        if (b != null) world.instance().setBlock(x, y, z, b);
    }

    public int getData() {
        net.minestom.server.instance.block.Block b = raw();
        if (b == null) return 0;
        String type = b.properties().get("type");
        if ("top".equals(type) || "upper".equals(type)) return 8;
        String half = b.properties().get("half");
        if ("top".equals(half)) return 8;
        return 0;
    }

    public Block getRelative(BlockFace face) { return getRelative(face.modX, face.modY, face.modZ); }
    public Block getRelative(BlockFace face, int d) { return getRelative(face.modX * d, face.modY * d, face.modZ * d); }
    public Block getRelative(int dx, int dy, int dz) {
        return new Block(world, x + dx, y + dy, z + dz);
    }

    public boolean isLiquid() {
        Material m = getType();
        return m == Material.WATER || m == Material.STATIONARY_WATER || m == Material.LAVA || m == Material.STATIONARY_LAVA;
    }

    public boolean isEmpty() { return getType() == Material.AIR; }

    public Chest getChest() { return new Chest(world, x, y, z); }
    public Object getState() {
        Material m = getType();
        if (m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.ENDER_CHEST) return new Chest(world, x, y, z);
        return this;
    }

    @Override public boolean equals(Object o) {
        if (!(o instanceof Block)) return false;
        Block b = (Block) o;
        return b.x == x && b.y == y && b.z == z && b.world == world;
    }
    @Override public int hashCode() { return (x * 31 + y) * 31 + z; }
    @Override public String toString() { return "Block(" + x + "," + y + "," + z + "," + getType() + ")"; }
}
