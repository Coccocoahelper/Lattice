package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.TransactionOption;
import net.minestom.server.item.ItemStack;
import net.minestom.server.tag.Tag;

/**
 * Server-side item pickup: Minestom never puts a walked-over ItemEntity into an inventory.
 *
 * <p>Stacks are inserted partially when the inventory has only some room, so a full inventory leaves the item
 * entity on the ground (with its remaining stack) instead of deleting it or stalling every pickup.
 */
public final class ItemPickup {

    /** Pickup reach around the player's position. */
    public static final double RADIUS = 2.0;

    private static final Tag<String> FORGE_TEAM = Tag.String("bw_forge");

    private ItemPickup() { }

    /** One pickup pass for every online player, called every 4 ticks. */
    public static void tick(Games games) {
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            pickup(p, games.gameAt(p.getInstance()));
    }

    /** Try to pick up nearby dropped items for one player; returns how many item entities changed. */
    public static int pickup(Player p, Object runningGame) {
        if (p == null || p.getInstance() == null) return 0;
        if (runningGame instanceof LatticeGame rule && !rule.canPickupItem(p)) return 0;
        int changed = 0;
        for (Entity e : p.getInstance().getNearbyEntities(p.getPosition(), RADIUS)) {
            if (!(e instanceof ItemEntity item) || item.isRemoved() || !item.isPickable()) continue;
            if (item.getInstance() != p.getInstance()) continue;
            if (item.getTimeSinceSpawn() < item.getPickupDelay()) continue;   // the forge's 500 ms delay
            ItemStack st = item.getItemStack();
            if (st == null || st.isAir() || st.amount() <= 0) continue;
            String forgeTeam = item.getTag(FORGE_TEAM);
            int amount = st.amount();
            ItemStack left = p.getInventory().addItemStack(st, TransactionOption.ALL);
            int remaining = left == null || left.isAir() ? 0 : Math.max(0, left.amount());
            int picked = amount - remaining;
            if (picked <= 0) continue;
            if (remaining <= 0) item.remove();
            else item.setItemStack(left);
            changed++;
            if (runningGame instanceof LatticeGame ruleGame) {
                if (forgeTeam != null) ruleGame.onForgeItemPicked(p, st.withAmount(picked), forgeTeam);
                ItemPickupHook.fire(p, st.material(), ruleGame);
            }
        }
        return changed;
    }
}
