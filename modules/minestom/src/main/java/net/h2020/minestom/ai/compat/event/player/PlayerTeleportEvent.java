package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class PlayerTeleportEvent extends Event {
    private Player player;
    private Location from, to;
    public PlayerTeleportEvent() {}
    public PlayerTeleportEvent(Player p, Location from, Location to) { player = p; this.from = from; this.to = to; }
    public Player getPlayer() { return player; }
    public Location getFrom() { return from; }
    public Location getTo() { return to; }
    public boolean isCancelled() { return false; }
}
