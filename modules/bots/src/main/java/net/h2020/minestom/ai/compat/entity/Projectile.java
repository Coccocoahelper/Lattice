package net.h2020.minestom.ai.compat.entity;

public class Projectile extends Entity {
    private Object shooter;
    protected Projectile(net.minestom.server.entity.Entity raw, String type) { super(raw, type); }
    public Projectile() { super(null, "projectile"); }
    public Object getShooter() { return shooter; }
    public void setShooter(Object o) { shooter = o; }
}
