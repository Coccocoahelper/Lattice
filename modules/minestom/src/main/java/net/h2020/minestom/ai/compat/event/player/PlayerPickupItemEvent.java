package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.entity.Item;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class PlayerPickupItemEvent extends Event {
    private Player player;
    private Item item;
    public PlayerPickupItemEvent() {}
    public PlayerPickupItemEvent(Player p, Item i) { player = p; item = i; }
    public Player getPlayer() { return player; }
    public Item getItem() { return item; }
    public boolean isCancelled() { return false; }
}
