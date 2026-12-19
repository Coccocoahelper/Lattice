package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The fireball-jump practice drill, from the Bukkit {@code FireballJumpDrill}: two sandstone platforms with a
 * 7-block gap between them and a rim on the far side - the only way across is a good fireball jump.
 *
 * <p>Ported so far: the arena, the spawn and landing points, the kit (16 fire charges, 16 sandstone) and the
 * landing test. Scoring (crossings, boosts, best time) and the fireball launch are not wired yet.
 */
public final class FireballJumpDrill {

    public static final int GAP = 7;
    public static final int PLATFORM = 3;
    public static final int FAR_Z = -(GAP + PLATFORM * 2);   // -13

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 0f, 0f); }
    public Pos landing() { return new Pos(0.5, 65, FAR_Z + 0.5, 0f, 0f); }

    /** Two sandstone platforms (radius 3, two blocks thick), a 7-block gap and a one-high rim on the far one. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++) {
            for (int x = -PLATFORM; x <= PLATFORM; x++)
                for (int z = -PLATFORM; z <= PLATFORM; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
            for (int x = -PLATFORM; x <= PLATFORM; x++)
                for (int z = FAR_Z - PLATFORM; z <= FAR_Z + PLATFORM; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        }
        // rim on the far side: the square's edge at y 65 (skipping the corners, like the Bukkit rim)
        for (int d = -PLATFORM; d <= PLATFORM; d++) {
            instance.setBlock(d, 65, FAR_Z - PLATFORM, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(d, 65, FAR_Z + PLATFORM, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(-PLATFORM, 65, FAR_Z + d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(PLATFORM, 65, FAR_Z + d, Block.fromKey("minecraft:stone_bricks"));
        }
    }

    /** The Bukkit kit(): 16 fire charges in slot 0, 16 sandstone in slot 8. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(0, ItemStack.of(Material.FIRE_CHARGE, 16));
        inv.setItemStack(8, ItemStack.of(Material.SANDSTONE, 16));
    }

    /**
     * True when a position is on the far platform - the Bukkit test: z <= FAR_Z + PLATFORM + 0.5 (and the caller
     * also checks the player is on the ground).
     */
    public boolean onFarSide(Pos p) {
        return p.z() <= FAR_Z + PLATFORM + 0.5;
    }

    /** One player's fireball-jump tally. */
    public static final class Run {
        public int startTick = -1;   // tick of the throw that started the current attempt
        public int crossings, boosts, done;
        public long bestMs;
        public int lastThrow = -1000, boostLatch = -1000;
        public boolean away = true;  // has been off the far platform since the last crossing
    }

    private final java.util.Map<java.util.UUID, Run> runs =
            new java.util.LinkedHashMap<java.util.UUID, Run>();

    public Run run(java.util.UUID id) { return runs.computeIfAbsent(id, k -> new Run()); }

    /** A fireball thrown: the attempt's clock starts at the throw if it is not already running. */
    public void onThrow(java.util.UUID id, int nowTick) {
        Run r = run(id);
        r.lastThrow = nowTick;
        if (r.startTick < 0) r.startTick = nowTick;
    }

    /**
     * One tick for a player. A boost is a throw within the last 2 s (40 ticks) followed by moving up fast
     * (velocity y > 0.42), at most one per 5 ticks. A crossing is landing on the far platform after having been
     * off it - the Bukkit latch.
     *
     * @return true when this tick completed a crossing
     */
    public boolean tick(java.util.UUID id, Pos pos, boolean onGround, double vy, int nowTick) {
        Run r = run(id);
        if (nowTick - r.lastThrow <= 40 && vy > 0.42 && nowTick - r.boostLatch > 5) {
            r.boosts++;
            r.boostLatch = nowTick;
        }
        boolean onFar = onFarSide(pos) && onGround;
        if (!onFar) r.away = true;
        if (onFar && r.away) {
            r.away = false;
            long ms = r.startTick >= 0 ? (long) (nowTick - r.startTick) * 50L : 0L;
            r.crossings++;
            r.done++;
            if (r.bestMs == 0 || (ms > 0 && ms < r.bestMs)) r.bestMs = ms;
            r.startTick = -1;
            return true;
        }
        return false;
    }

    public String hud(java.util.UUID id) {
        Run r = run(id);
        return "Fireball jump | " + r.crossings + " crossed, " + r.boosts + " boosts | Best "
                + (r.bestMs == 0 ? "-" : r.bestMs + "ms") + " | Done " + r.done;
    }
}
