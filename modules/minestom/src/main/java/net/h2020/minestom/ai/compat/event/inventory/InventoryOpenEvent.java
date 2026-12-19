package net.h2020.minestom.ai.compat.event.inventory;

import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;
import net.h2020.minestom.ai.compat.inventory.Inventory;

public class InventoryOpenEvent extends Event {
    private Player player;
    private Inventory inventory;
    public InventoryOpenEvent() {}
    public InventoryOpenEvent(Player p, Inventory inv) { player = p; inventory = inv; }
    public Player getPlayer() { return player; }
    public Inventory getInventory() { return inventory; }
    public boolean isCancelled() { return false; }
}
