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

    /** The four bot targets, one per plinth (Bukkit spawned fake players here). */
    private final java.util.List<Bot> targets = new java.util.ArrayList<Bot>();

    /** Spawn a bot on each plinth: a player-type target that arrows and the combat code can see. */
    public void spawnTargets(Instance instance) {
        despawnTargets();
        for (int range : RANGES) {
            Bot t = new Bot("Target" + range);
            t.spawn(instance, new Pos(range + 0.5, 65, 0.5, 180f, 0f));
            targets.add(t);
        }
    }

    public void despawnTargets() {
        for (Bot b : targets) b.remove();
        targets.clear();
    }

    public int targetCount() { return targets.size(); }
}
