package net.h2020.minestom.ai.compat.event.entity;

import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.event.Event;

public class EntityShootBowEvent extends Event {
    private Entity entity;
    public EntityShootBowEvent() {}
    public EntityShootBowEvent(Entity e) { entity = e; }
    public Entity getEntity() { return entity; }
    public boolean isCancelled() { return false; }
}
