package net.h2020.minestom.ai.compat.event.entity;

import net.h2020.minestom.ai.compat.entity.Entity;

public class EntityDamageByEntityEvent extends EntityDamageEvent {
    private Entity damager;
    public EntityDamageByEntityEvent() {}
    public EntityDamageByEntityEvent(Entity damager, Entity victim, double damage) {
        super(victim, DamageCause.ENTITY_ATTACK, damage); this.damager = damager;
    }
    public Entity getDamager() { return damager; }
}
