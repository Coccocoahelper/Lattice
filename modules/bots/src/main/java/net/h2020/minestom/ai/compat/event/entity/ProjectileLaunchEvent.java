package net.h2020.minestom.ai.compat.event.entity;

import net.h2020.minestom.ai.compat.entity.Projectile;
import net.h2020.minestom.ai.compat.event.Event;

public class ProjectileLaunchEvent extends Event {
    private Projectile entity;
    public ProjectileLaunchEvent() {}
    public ProjectileLaunchEvent(Projectile p) { entity = p; }
    public Projectile getEntity() { return entity; }
    public boolean isCancelled() { return false; }
}
