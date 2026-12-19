package net.h2020.minestom.ai.compat.event.entity;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.event.Event;

public class EntityExplodeEvent extends Event {
    private Location location;
    public EntityExplodeEvent() {}
    public EntityExplodeEvent(Location l) { location = l; }
    public Location getLocation() { return location; }
    public boolean isCancelled() { return false; }
}
