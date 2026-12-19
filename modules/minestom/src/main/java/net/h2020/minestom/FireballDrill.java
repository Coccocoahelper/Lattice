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
 * The fireball-deflecting practice drill, from the Bukkit {@code FireballDrill}: a 26-block lane with the player's
 * pad at one end and the launcher's obsidian pad at the other, and a low rim so a deflected fireball has something
 * to hit.
 *
 * <p>Ported so far: the arena, the spawn and muzzle points and the kit (an Unbreaking "Deflector" iron sword).
 * Launching fireballs down the lane and counting deflects/hits is not wired yet.
 */
public final class FireballDrill {

    public static final int LANE = 26;
    public static final double FIREBALL_SPEED = 0.55;

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 0f, 0f); }
    public Pos muzzle() { return new Pos(0.5, 66.2, -LANE + 0.5, 0f, 0f); }

    /** The lane: a sandstone pad at z 0 (radius 3), an obsidian pad at z -26 (radius 2), a rim at the middle. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++)
            for (int x = -3; x <= 3; x++)
                for (int z = -3; z <= 3; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        for (int y = 63; y <= 64; y++)
            for (int x = -2; x <= 2; x++)
                for (int z = -LANE - 2; z <= -LANE + 2; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:obsidian"));
        // rim around the lane's middle: centre (0, -13), radius 4, at y 65
        int cz = -LANE / 2;
        for (int d = -4; d <= 4; d++) {
            instance.setBlock(d, 65, cz - 4, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(d, 65, cz + 4, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(-4, 65, cz + d, Block.fromKey("minecraft:stone_bricks"));
            instance.setBlock(4, 65, cz + d, Block.fromKey("minecraft:stone_bricks"));
        }
    }

    /** Slot 0: the "Deflector" iron sword with Unbreaking 10 (the Bukkit kit's DURABILITY 10). */
    public void applyKit(PlayerInventory inv) {
        ItemStack sword = ItemStack.of(Material.IRON_SWORD)
                .with(DataComponents.ENCHANTMENTS, EnchantmentList.EMPTY.with(Enchantment.UNBREAKING, 10))
                .withCustomName(net.kyori.adventure.text.Component.text("Deflector"));
        inv.setItemStack(0, sword);
    }
}
