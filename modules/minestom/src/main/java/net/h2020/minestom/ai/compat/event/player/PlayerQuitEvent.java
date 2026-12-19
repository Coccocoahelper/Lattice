package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class PlayerQuitEvent extends Event {
    private Player player;
    public PlayerQuitEvent() {}
    public PlayerQuitEvent(Player p) { player = p; }
    public Player getPlayer() { return player; }
}
