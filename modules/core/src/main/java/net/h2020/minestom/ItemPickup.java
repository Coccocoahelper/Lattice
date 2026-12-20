package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.item.PickupItemEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.tag.Tag;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Event-driven item pickup, following HypixelRecreation's VRI {@code ItemPickup}.
 *
 * <p>Minestom fires {@link PickupItemEvent} when a living entity's pickup scan touches a pickable item, sends the
 * collect packet and removes the entity, but never puts the stack into an inventory. This listener adds the stack
 * and cancels when the pickup must not happen, so the item entity stays on the ground. Pickup delay is already part
 * of {@link ItemEntity#isPickable()}; the explicit guard keeps manually dispatched events honest as well.
 */
public final class ItemPickup {

    private static final Tag<String> FORGE_TEAM = Tag.String("bw_forge");

    private ItemPickup() { }

    public static void install(EventNode<Event> node, Games games) {
        node.addListener(PickupItemEvent.class, e -> {
            if (!(e.getLivingEntity() instanceof Player player)) return;
            if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
                e.setCancelled(true);
                return;
            }
            ItemEntity item = e.getItemEntity();
            // Minestom's pickup scan is instance-wide: a player must not pull items from another world/instance
            if (item.getInstance() != player.getInstance()) {
                e.setCancelled(true);
                return;
            }
            if (item.getTimeSinceSpawn() < item.getPickupDelay()) {
                e.setCancelled(true);
                return;
            }
            Object runningGame = games.gameAt(player.getInstance());
            if (runningGame instanceof LatticeGame rule && !rule.canPickupItem(player)) {
                e.setCancelled(true);
                return;
            }
            ItemStack stack = e.getItemStack();
            if (stack == null || stack.isAir() || stack.amount() <= 0) {
                e.setCancelled(true);
                return;
            }
            // Swofty's approach: the boolean addItemStack is all-or-nothing; cancelling keeps the whole stack
            if (!player.getInventory().addItemStack(stack)) {
                e.setCancelled(true);
                return;
            }
            String forgeTeam = item.getTag(FORGE_TEAM);
            if (runningGame instanceof LatticeGame ruleGame) {
                if (forgeTeam != null) ruleGame.onForgeItemPicked(player, stack, forgeTeam);
                ItemPickupHook.fire(player, stack.material(), ruleGame);
            }
            playPickupSound(player, item);
        });
    }

    /** 1.8 {@code random.pop}: entity.item.pickup, 0.2 volume, ((rand - rand) * 0.7 + 1) * 2 pitch. */
    private static void playPickupSound(Player player, ItemEntity item) {
        try {
            if (player.getInstance() == null) return;
            var rnd = ThreadLocalRandom.current();
            float pitch = ((rnd.nextFloat() - rnd.nextFloat()) * 0.7f + 1.0f) * 2.0f;
            Sound pop = Sound.sound(Key.key("minecraft:entity.item.pickup"), Sound.Source.PLAYER, 0.2f, pitch);
            var pos = item.getPosition();
            for (Player viewer : player.getInstance().getPlayers()) {
                if (viewer.getPosition().distance(pos) <= 16.0)
                    viewer.playSound(pop, pos.x(), pos.y(), pos.z());
            }
        } catch (Throwable ignored) { }
    }
}
