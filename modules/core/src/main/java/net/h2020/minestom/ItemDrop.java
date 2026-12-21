package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.inventory.InventoryCloseEvent;
import net.minestom.server.event.item.ItemDropEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.utils.time.TimeUnit;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Player item drops, following HypixelRecreation's VRI {@code ItemDrop}/{@code ItemDropPhysics} and the Bed Wars
 * {@code ActionGamePlayerEvent} drop listener. Minestom fires {@link ItemDropEvent} and removes the held stack, but
 * spawns no entity: this listener spawns a real {@link DroppedItemEntity}.
 *
 * <p>1.8 {@code EntityHuman.a}: spawn at eye - 0.3, thrown 0.3 blocks/tick along the look with the random spread,
 * 40-tick pickup delay. The player's own inventory close is the one cursor case Minestom misses (container closes
 * already drop through {@code AbstractInventory.removeViewer}); it is routed through {@link ItemDropEvent} here too.
 */
public final class ItemDrop {

    public static final int PICKUP_DELAY_TICKS = 40;
    private static final double TICKS_PER_SECOND = 20.0;
    private static final double THROW_EYE_OFFSET = 0.3;
    private static final double THROW_SPEED = 0.3;
    private static final double THROW_UPWARDS = 0.1;
    private static final double THROW_SPREAD = 0.02;
    private static final double THROW_VERTICAL_SPREAD = 0.1;

    private ItemDrop() { }

    public static void install(EventNode<Event> events, Games games) {
        events.addListener(InventoryCloseEvent.class, e -> {
            // containers drop the cursor natively (removeViewer); only the player's own screen leaks it
            var inventory = e.getPlayer().getInventory();
            if (e.getInventory() != inventory) return;
            ItemStack cursor = inventory.getCursorItem();
            if (cursor.isAir()) return;
            inventory.setCursorItem(ItemStack.AIR);
            ItemDropEvent drop = new ItemDropEvent(e.getPlayer(), cursor);
            EventDispatcher.call(drop);
            if (drop.isCancelled()) inventory.setCursorItem(cursor);
        });
        events.addListener(ItemDropEvent.class, e -> {
            if (e.isCancelled()) return;
            Player player = e.getPlayer();
            ItemStack stack = e.getItemStack();
            if (player == null || stack == null || stack.isAir()) {
                e.setCancelled(true);
                return;
            }
            Instance instance = player.getInstance();
            if (instance == null || !mayDrop(player, stack, games)) {
                e.setCancelled(true);
                return;
            }
            spawn(instance, player.getPosition(), player.getEyeHeight(), stack);
        });
    }

    /** Lobby menu items are never droppable; game rules (Bed Wars tools/spectators) deny through {@link LatticeGame}. */
    private static boolean mayDrop(Player player, ItemStack stack, Games games) {
        if (Lobby.isInLobby(player)
                && (LobbyItems.kind(stack) != null || Cosmetics.isCosmeticItem(stack))) return false;
        Games registry = games != null ? games : Games.current();
        Object running = registry == null || player.getInstance() == null ? null
                : registry.gameAt(player.getInstance());
        if (running instanceof LatticeGame rule) {
            String denial = rule.itemDropDenial(player, stack);
            if (denial != null) {
                if (!denial.isEmpty()) player.sendMessage(Component.text(denial));
                return false;
            }
        }
        return true;
    }

    /** Spawn a player-attributed drop: 1.8 throw velocity is per-tick, Minestom's velocity is blocks/second. */
    public static DroppedItemEntity spawn(Instance instance, Pos at, double eyeHeight, ItemStack stack) {
        Pos position = new Pos(at.x(), at.y() + eyeHeight - THROW_EYE_OFFSET, at.z(), at.yaw(), at.pitch());
        DroppedItemEntity item = new DroppedItemEntity(stack);
        item.setPickupDelay(Duration.of(PICKUP_DELAY_TICKS, TimeUnit.SERVER_TICK));
        item.setInstance(instance, position);
        item.setVelocity(throwVelocity(at.yaw(), at.pitch()).mul(TICKS_PER_SECOND));
        return item;
    }

    /** The 1.8 throw vector (blocks/tick) for a yaw/pitch, with the two random spreads EntityHuman.a applies. */
    static Vec throwVelocity(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        var rnd = ThreadLocalRandom.current();
        double vx = -Math.sin(yawRad) * Math.cos(pitchRad) * THROW_SPEED;
        double vz = Math.cos(yawRad) * Math.cos(pitchRad) * THROW_SPEED;
        double vy = -Math.sin(pitchRad) * THROW_SPEED + THROW_UPWARDS;
        double angle = rnd.nextFloat() * Math.PI * 2;
        double scatter = THROW_SPREAD * rnd.nextFloat();
        vx += Math.cos(angle) * scatter;
        vy += (rnd.nextFloat() - rnd.nextFloat()) * THROW_VERTICAL_SPREAD;
        vz += Math.sin(angle) * scatter;
        return new Vec(vx, vy, vz);
    }
}
