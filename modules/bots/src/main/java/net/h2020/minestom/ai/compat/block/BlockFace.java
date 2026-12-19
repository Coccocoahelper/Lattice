package net.h2020.minestom.ai.compat.block;

public enum BlockFace {
    NORTH(0, 0, -1), EAST(1, 0, 0), SOUTH(0, 0, 1), WEST(-1, 0, 0), UP(0, 1, 0), DOWN(0, -1, 0);

    public final int modX, modY, modZ;
    BlockFace(int x, int y, int z) { this.modX = x; this.modY = y; this.modZ = z; }
    public int getModX() { return modX; }
    public int getModY() { return modY; }
    public int getModZ() { return modZ; }
    public BlockFace getOppositeFace() {
        switch (this) {
            case NORTH: return SOUTH;
            case SOUTH: return NORTH;
            case EAST: return WEST;
            case WEST: return EAST;
            case UP: return DOWN;
            default: return UP;
        }
    }
}
