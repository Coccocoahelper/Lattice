package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;

/**
 * The bow-aiming practice drill, from the Bukkit {@code BowDrill}: a sandstone pad with a rim, and obsidian
 * plinths at 10, 18, 26 and 34 blocks - the band where Bed Wars bow fights happen.
 *
 * <p>Ported so far: the arena, the spawn point and the kit (an Infinity I, Power I "Practice Bow" and one arrow
 * in slot 1). The four targets are bots in the Bukkit version; hit scoring is not wired yet.
 */
public final class BowDrill {

    public static final int[] RANGES = {10, 18, 26, 34};
    public static final int PAD_RADIUS = 3;

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 180f, 0f); }

    /** The pad, its rim, and a 3x3 obsidian plinth at each range. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++)
            for (int x = -PAD_RADIUS; x <= PAD_RADIUS; x++)
                for (int z = -PAD_RADIUS; z <= PAD_RADIUS; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        // rim: the square's edge at y 65
        for (int d = -PAD_RADIUS; d <= PAD_RADIUS; d++) {
            instance.setBlock(d, 65, -PAD_RADIUS, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(d, 65, PAD_RADIUS, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(-PAD_RADIUS, 65, d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(PAD_RADIUS, 65, d, Block.fromKey("minecraft:stone_bricks"));
        }
        for (int range : RANGES)
            for (int y = 63; y <= 64; y++)
                for (int x = -1; x <= 1; x++)
                    for (int z = -1; z <= 1; z++)
                        instance.setBlock(range + x, y, z, Block.fromKey("minecraft:obsidian"));
    }

    /** Slot 0: the "Practice Bow" (Infinity I, Power I); slot 1: one arrow. */
    public void applyKit(PlayerInventory inv) {
        ItemStack bow = ItemStack.of(Material.BOW);
        EnchantmentList e = EnchantmentList.EMPTY.with(Enchantment.INFINITY, 1).with(Enchantment.POWER, 1);
        bow = bow.with(DataComponents.ENCHANTMENTS, e).withCustomName(
                net.kyori.adventure.text.Component.text("Practice Bow"));
        inv.setItemStack(0, bow);
        inv.setItemStack(1, ItemStack.of(Material.ARROW, 1));
    }

    /** The four targets, one per plinth (Bukkit spawned fake players here). */
    private final net.minestom.server.entity.Player[] targets =
            new net.minestom.server.entity.Player[RANGES.length];

    /** Spawn a player-type target on each plinth that arrows and the combat code can see. */
    public void spawnTargets(Instance instance) {
        despawnTargets();
        for (int i = 0; i < RANGES.length; i++) {
            java.util.UUID id = java.util.UUID.nameUUIDFromBytes(
                    ("lattice-target:" + RANGES[i]).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            net.minestom.server.entity.Player t = new net.minestom.server.entity.Player(
                    new FakeConnection(),
                    new net.minestom.server.network.player.GameProfile(id, "Target" + RANGES[i]));
            t.setInstance(instance, new Pos(RANGES[i] + 0.5, 65, 0.5, 180f, 0f)).join();
            targets[i] = t;
        }
    }

    public void despawnTargets() {
        for (int i = 0; i < targets.length; i++) {
            if (targets[i] != null) targets[i].remove();
            targets[i] = null;
        }
    }

    public int targetCount() {
        int n = 0;
        for (net.minestom.server.entity.Player b : targets) if (b != null) n++;
        return n;
    }

    /** The index of the standing target nearest a point (within 1.3 blocks), or -1. */
    public int targetIndexNear(double x, double y, double z) {
        for (int i = 0; i < targets.length; i++) {
            if (targets[i] == null) continue;
            Pos p = targets[i].getPosition();
            double dx = p.x() - x, dy = p.y() - y, dz = p.z() - z;
            if (dx * dx + dy * dy + dz * dz <= 1.3 * 1.3) return i;
        }
        return -1;
    }

    /** {hits, shots, longest, band0..band3} per player. */
    private final java.util.Map<java.util.UUID, int[]> score =
            new java.util.LinkedHashMap<java.util.UUID, int[]>();

    public int[] score(java.util.UUID id) { return score.computeIfAbsent(id, k -> new int[7]); }

    /** A shot fired (counted on the draw, so misses cost accuracy). */
    public void onShoot(java.util.UUID id) { score(id)[1]++; }

    /** The range band an arrow's x is closest to, within 4 blocks of a plinth, or -1. */
    static int bandOf(double x) {
        double ax = Math.abs(x);
        int best = -1;
        double bestDiff = Double.MAX_VALUE;
        for (int i = 0; i < RANGES.length; i++) {
            double d = Math.abs(RANGES[i] - ax);
            if (d < bestDiff && d <= 4) { bestDiff = d; best = i; }
        }
        return best;
    }

    /**
     * An arrow hit a target: count the hit, the longest shot and the band it came from; the target steps back (its
     * bot is removed).
     *
     * @return true when the index was one of the four targets
     */
    public boolean onArrowHit(java.util.UUID shooter, int targetIndex, double arrowX, double arrowZ, double dist) {
        if (targetIndex < 0 || targetIndex >= RANGES.length) return false;
        int[] s = score(shooter);
        s[0]++;
        if (dist > s[2]) s[2] = (int) Math.round(dist);
        int band = bandOf(arrowX);
        if (band >= 0) s[3 + band]++;
        if (targetIndex >= 0 && targetIndex < targets.length && targets[targetIndex] != null) {
            targets[targetIndex].remove();
            targets[targetIndex] = null;
        }
        return true;
    }

    public String hud(java.util.UUID id) {
        int[] s = score(id);
        double acc = s[1] == 0 ? 0 : 100.0 * s[0] / s[1];
        return "Bow | hits " + s[0] + "/" + s[1] + " (" + Math.round(acc) + "%) | longest " + s[2] + " | bands "
                + s[3] + "/" + s[4] + "/" + s[5] + "/" + s[6];
    }
}
