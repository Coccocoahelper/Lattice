package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The block-clutching practice drill, from the Bukkit {@code BlockClutchDrill}: a wide sandstone ledge (11 x 9, two
 * blocks thick at y 70-71), the spawn at its lip facing -X, and a kit of wool and sandstone - blocks and nothing
 * else, because the drill is the clutch, not the fight.
 *
 * <p>Ported so far: the ledge, the spawn and the kit. The knocks that push the player off the lip and the clutch
 * scoring are not wired yet.
 */
public final class BlockClutchDrill {

    public static final int PLATFORM_Y = 72;

    public Pos spawn() { return new Pos(1.5, PLATFORM_Y, 0.5, 270f, 0f); }

    /** Floor 11 x 9 (x -8..2, z -4..4) at y 71 with one block of body under it at y 70. */
    public void build(Instance instance) {
        for (int y = PLATFORM_Y - 2; y <= PLATFORM_Y - 1; y++)
            for (int x = -8; x <= 2; x++)
                for (int z = -4; z <= 4; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
    }

    /** Slot 0 wool x64, slot 1 sandstone x64. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(0, ItemStack.of(Material.WHITE_WOOL, 64));
        inv.setItemStack(1, ItemStack.of(Material.SANDSTONE, 64));
    }

    public static final int SHOT_EVERY = 42;
    public static final int VOID_Y = 40;

    /** {knocks, saves, misses, bestMs, streak} per player. */
    private final java.util.Map<java.util.UUID, long[]> rows = new java.util.LinkedHashMap<java.util.UUID, long[]>();
    private final java.util.Map<java.util.UUID, Integer> knockedAt = new java.util.LinkedHashMap<java.util.UUID, Integer>();
    private final java.util.Map<java.util.UUID, Boolean> placedSinceKnock =
            new java.util.LinkedHashMap<java.util.UUID, Boolean>();
    private int ticker;

    public long[] row(java.util.UUID id) {
        return rows.computeIfAbsent(id, k -> new long[5]);
    }

    /** A block placed since the knock is what turns a fall into a save. */
    public void placed(java.util.UUID id) { placedSinceKnock.put(id, true); }

    /**
     * One tick of the drill: every 42 ticks knock each player not already falling off the lip (+X, the open side);
     * a knocked player who lands on their own block below the platform is a save, one who drops past y 40 is a
     * miss.
     */
    public void tick(Instance instance, java.util.List<Player> alive, int nowTick) {
        ticker++;
        if (ticker % SHOT_EVERY == 0) {
            for (Player p : alive) {
                if (knockedAt.containsKey(p.getUuid())) continue;
                knockedAt.put(p.getUuid(), nowTick);
                placedSinceKnock.put(p.getUuid(), false);
                row(p.getUuid())[0]++;
                p.setVelocity(new Vec(1.1, 0.35, (Math.random() - 0.5) * 0.4)
                        .mul(net.minestom.server.ServerFlag.SERVER_TICKS_PER_SECOND));
            }
        }
        for (Player p : alive) {
            Integer at = knockedAt.get(p.getUuid());
            if (at == null) continue;
            double y = p.getPosition().y();
            long[] r = row(p.getUuid());
            if (y < VOID_Y) {
                r[2]++;
                r[4] = 0;
                knockedAt.remove(p.getUuid());
                p.teleport(spawn());
                continue;
            }
            if (p.isOnGround() && Boolean.TRUE.equals(placedSinceKnock.get(p.getUuid())) && y < PLATFORM_Y) {
                long ms = (long) (nowTick - at) * 50L;
                r[1]++;
                r[4]++;
                if (r[3] == 0 || ms < r[3]) r[3] = ms;
                knockedAt.remove(p.getUuid());
                p.teleport(spawn());
            }
        }
    }

    public String hud(java.util.UUID id) {
        long[] r = row(id);
        return "Block clutch | " + r[1] + " saves, " + r[2] + " misses | best "
                + (r[3] == 0 ? "-" : r[3] + "ms") + " | streak " + r[4];
    }
}
