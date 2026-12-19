package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class PlayerJoinEvent extends Event {
    private Player player;
    public PlayerJoinEvent() {}
    public PlayerJoinEvent(Player p) { player = p; }
    public Player getPlayer() { return player; }
}
