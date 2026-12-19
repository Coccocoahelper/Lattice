package net.h2020.minestom.ai.compat.event.entity;

import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.event.Event;

public class EntityDamageEvent extends Event {
    public enum DamageCause { CONTACT, ENTITY_ATTACK, PROJECTILE, SUFFOCATION, FALL, FIRE, FIRE_TICK, MELTING,
        LAVA, DROWNING, BLOCK_EXPLOSION, ENTITY_EXPLOSION, VOID, LIGHTNING, SUICIDE, STARVATION, POISON,
        MAGIC, WITHER, FALLING_BLOCK, THORNS, CUSTOM }
    private Entity entity;
    private double damage = 1, finalDamage = 1;
    private DamageCause cause = DamageCause.CUSTOM;
    public EntityDamageEvent() {}
    public EntityDamageEvent(Entity e, DamageCause c, double d) { entity = e; cause = c; damage = finalDamage = d; }
    public Entity getEntity() { return entity; }
    public double getDamage() { return damage; }
    public double getFinalDamage() { return finalDamage; }
    public DamageCause getCause() { return cause; }
    public boolean isCancelled() { return false; }
    public void setCancelled(boolean b) { }
}
