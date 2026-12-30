package net.h2020.minestom;

import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/** What a block leaves behind when a player breaks it, by the rules of 1.8. */
public final class BlockDrops {
    private BlockDrops() { }

    /** The item, or null: no glass, ice, webs or leaves, and the stone kinds need a pickaxe. */
    public static Material of(Block block, String tool) {
        if (block == null) return null;
        String kind = block.key().value();
        if (kind.contains("glass") || kind.endsWith("ice") || kind.equals("cobweb") || kind.endsWith("_leaves")
                || kind.equals("spawner") || kind.equals("cake")) return null;
        if (block.registry().requiresTool() && !tool.endsWith("_pickaxe")) return null;
        if (kind.equals("obsidian") && !tool.equals("diamond_pickaxe") && !tool.equals("netherite_pickaxe")) return null;
        switch (kind) {
            case "stone": return Material.COBBLESTONE;
            case "grass_block": case "mycelium": case "podzol": case "farmland": return Material.DIRT;
            case "coal_ore": return Material.COAL;
            case "diamond_ore": return Material.DIAMOND;
            case "emerald_ore": return Material.EMERALD;
            default:
        }
        Material item = block.registry().material();
        return item == Material.AIR ? null : item;
    }

    /** Drops it at the block as a small hop, like a broken block does. */
    public static void drop(Player player, Instance instance, BlockVec pos, Block block) {
        if (player == null || instance == null) return;
        Material item = of(block, player.getItemInMainHand().material().key().value());
        if (item != null) drop(instance, pos, ItemStack.of(item));
    }

    public static void drop(Instance instance, BlockVec pos, ItemStack stack) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        DroppedItemEntity drop = new DroppedItemEntity(stack);
        drop.setPickupDelay(Duration.ofMillis(500));
        drop.setInstance(instance, new Pos(pos.blockX() + rnd.nextDouble(0.25, 0.75), pos.blockY() + rnd.nextDouble(0.25, 0.75),
                pos.blockZ() + rnd.nextDouble(0.25, 0.75)));
        drop.setVelocity(new Vec(rnd.nextDouble(-2, 2), 4, rnd.nextDouble(-2, 2)));
    }
}
