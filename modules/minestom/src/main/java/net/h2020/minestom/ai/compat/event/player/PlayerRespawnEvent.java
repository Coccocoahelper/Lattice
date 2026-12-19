package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class PlayerRespawnEvent extends Event {
    private Player player;
    private Location location;
    public PlayerRespawnEvent() {}
    public PlayerRespawnEvent(Player p, Location l) { player = p; location = l; }
    public Player getPlayer() { return player; }
    public Location getRespawnLocation() { return location; }
}
