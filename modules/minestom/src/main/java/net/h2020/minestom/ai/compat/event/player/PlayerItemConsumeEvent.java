package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;
import net.h2020.minestom.ai.compat.inventory.ItemStack;

public class PlayerItemConsumeEvent extends Event {
    private Player player;
    private ItemStack item;
    public PlayerItemConsumeEvent() {}
    public PlayerItemConsumeEvent(Player p, ItemStack i) { player = p; item = i; }
    public Player getPlayer() { return player; }
    public ItemStack getItem() { return item; }
    public boolean isCancelled() { return false; }
}
