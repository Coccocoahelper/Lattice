package net.h2020.minestom.ai.compat.entity;

import net.h2020.minestom.ai.compat.GameMode;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.command.CommandSender;
import net.h2020.minestom.ai.compat.inventory.ItemStack;
import net.h2020.minestom.ai.compat.inventory.PlayerInventory;
import net.h2020.minestom.ai.compat.potion.PotionEffect;
import net.h2020.minestom.ai.compat.potion.PotionEffectType;
import net.h2020.minestom.ai.compat.util.Vector;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A Minestom Player seen through the Bukkit Player methods the bot AI uses. */
public class Player extends LivingEntity implements CommandSender {

    private static final Map<UUID, Player> BY_ID = new HashMap<>();
    private static final java.util.WeakHashMap<net.minestom.server.entity.Player, Player> BY_RAW = new java.util.WeakHashMap<>();

    private final net.minestom.server.entity.Player mp;
    private final PlayerInventory inv;
    private final Map<PotionEffectType, PotionEffect> effects = new HashMap<>();
    private Object botRef;
    private net.h2020.minestom.ai.compat.inventory.InventoryView openView =
            new net.h2020.minestom.ai.compat.inventory.InventoryView(
                    net.h2020.minestom.ai.compat.event.inventory.InventoryType.CRAFTING);
    private net.minestom.server.inventory.Inventory mirroredInv;
    private net.h2020.minestom.ai.compat.inventory.InventoryView mirroredView;

    private Player(net.minestom.server.entity.Player mp) {
        super(mp, "player");
        this.mp = mp;
        this.inv = new PlayerInventory(this);
    }

    public static synchronized Player of(net.minestom.server.entity.Player mp) {
        if (mp == null) return null;
        Player p = BY_RAW.get(mp);
        if (p == null) {
            p = new Player(mp);
            BY_RAW.put(mp, p);
            BY_ID.put(mp.getUuid(), p);
        }
        return p;
    }

    /** Lets go of somebody who left: the view keeps their last world, game and brain alive otherwise. */
    public static synchronized void forget(net.minestom.server.entity.Player mp) {
        Player p = BY_RAW.remove(mp);
        if (p != null) BY_ID.remove(mp.getUuid(), p);
    }

    public net.minestom.server.entity.Player raw() { return mp; }
    public Player bindBot(Object bot) { this.botRef = bot; return this; }
    public Object bot() { return botRef; }

    public UUID getUniqueId() { return mp.getUuid(); }
    public String getName() { return mp.getUsername(); }
    public boolean isOnline() { return !mp.isRemoved(); }
    public boolean isDead() { return mp.isRemoved() || mp.isDead(); }
    public double getHealth() { return mp.getHealth(); }
    public void setHealth(double h) { mp.setHealth((float) h); }
    public World getWorld() { return World.of(mp.getInstance()); }
    public Location getLocation() {
        Pos p = mp.getPosition();
        return new Location(getWorld(), p.x(), p.y(), p.z(), p.yaw(), p.pitch());
    }
    public Location getEyeLocation() {
        Pos p = mp.getPosition();
        double eye = mp.isSneaking() ? 1.54 : 1.62;
        return new Location(getWorld(), p.x(), p.y() + eye, p.z(), p.yaw(), p.pitch());
    }
    public boolean teleport(Location l) {
        if (l == null) return false;
        mp.teleport(l.toPos());
        return true;
    }
    public boolean teleport(Location l, Object cause) { return teleport(l); }
    public void setVelocity(Vector v) {
        if (v == null) return;
        mp.setVelocity(v.toVec().mul(
                net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get()));
    }
    public Vector getVelocity() {
        double tps = net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get();
        Vec v = mp.getVelocity();
        return new Vector(v.x() / tps, v.y() / tps, v.z() / tps);
    }
    public boolean isSneaking() { return mp.isSneaking(); }
    public void setSneaking(boolean b) { mp.setSneaking(b); }
    public boolean isSprinting() { return mp.isSprinting(); }
    public void setSprinting(boolean b) { mp.setSprinting(b); }
    public int getFireTicks() { return mp.getFireTicks(); }
    public int getFoodLevel() { return mp.getFood(); }
    public boolean isFlying() { return mp.getGameMode() == net.minestom.server.entity.GameMode.CREATIVE || mp.getGameMode() == net.minestom.server.entity.GameMode.SPECTATOR; }
    public boolean isInsideVehicle() { return mp.getVehicle() != null; }
    public void updateInventory() { }
    public GameMode getGameMode() {
        switch (mp.getGameMode()) {
            case CREATIVE: return GameMode.CREATIVE;
            case ADVENTURE: return GameMode.ADVENTURE;
            case SPECTATOR: return GameMode.SPECTATOR;
            default: return GameMode.SURVIVAL;
        }
    }
    public void setGameMode(GameMode m) {
        if (m == null) return;
        switch (m) {
            case CREATIVE: mp.setGameMode(net.minestom.server.entity.GameMode.CREATIVE); break;
            case ADVENTURE: mp.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE); break;
            case SPECTATOR: mp.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR); break;
            default: mp.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL); break;
        }
    }

    public PlayerInventory getInventory() { return inv; }
    public ItemStack getItemInHand() { return inv.getItemInHand(); }
    public void setItemInHand(ItemStack i) { inv.setItemInHand(i); }

    public List<Entity> getNearbyEntities(double dx, double dy, double dz) {
        List<Entity> out = new ArrayList<>();
        if (mp.getInstance() == null) return out;
        Location at = getLocation();
        for (net.minestom.server.entity.Entity e : mp.getInstance().getNearbyEntities(mp.getPosition(), Math.max(dx, Math.max(dy, dz)))) {
            if (e == mp) continue;
            Location l = Entity.locationOf(e);
            if (Math.abs(l.getX() - at.getX()) <= dx && Math.abs(l.getY() - at.getY()) <= dy
                    && Math.abs(l.getZ() - at.getZ()) <= dz) out.add(Entity.of(e));
        }
        return out;
    }

    public boolean hasPotionEffect(PotionEffectType t) {
        if (t == null) return false;
        if (effects.containsKey(t)) return true;
        net.minestom.server.potion.PotionEffect raw = rawEffect(t);
        if (raw == null || mp == null) return false;
        for (net.minestom.server.potion.TimedPotion e : mp.getActiveEffects()) {
            int d = e.potion().duration();
            if (e.potion().effect() == raw && (d > 0 || d == -1)) return true;
        }
        return false;
    }

    /** Map a compat effect type onto the Minestom effect applied by the server's consumables. */
    private static net.minestom.server.potion.PotionEffect rawEffect(PotionEffectType t) {
        switch (t) {
            case SPEED: return net.minestom.server.potion.PotionEffect.SPEED;
            case SLOW: return net.minestom.server.potion.PotionEffect.SLOWNESS;
            case FAST_DIGGING: return net.minestom.server.potion.PotionEffect.HASTE;
            case SLOW_DIGGING: return net.minestom.server.potion.PotionEffect.MINING_FATIGUE;
            case INCREASE_DAMAGE: return net.minestom.server.potion.PotionEffect.STRENGTH;
            case HEAL: return net.minestom.server.potion.PotionEffect.INSTANT_HEALTH;
            case HARM: return net.minestom.server.potion.PotionEffect.INSTANT_DAMAGE;
            case JUMP: return net.minestom.server.potion.PotionEffect.JUMP_BOOST;
            case NAUSEA: return net.minestom.server.potion.PotionEffect.NAUSEA;
            case REGENERATION: return net.minestom.server.potion.PotionEffect.REGENERATION;
            case RESISTANCE: case DAMAGE_RESISTANCE: return net.minestom.server.potion.PotionEffect.RESISTANCE;
            case FIRE_RESISTANCE: return net.minestom.server.potion.PotionEffect.FIRE_RESISTANCE;
            case WATER_BREATHING: return net.minestom.server.potion.PotionEffect.WATER_BREATHING;
            case INVISIBILITY: return net.minestom.server.potion.PotionEffect.INVISIBILITY;
            case BLINDNESS: return net.minestom.server.potion.PotionEffect.BLINDNESS;
            case NIGHT_VISION: return net.minestom.server.potion.PotionEffect.NIGHT_VISION;
            case HUNGER: return net.minestom.server.potion.PotionEffect.HUNGER;
            case WEAKNESS: return net.minestom.server.potion.PotionEffect.WEAKNESS;
            case POISON: return net.minestom.server.potion.PotionEffect.POISON;
            case WITHER: return net.minestom.server.potion.PotionEffect.WITHER;
            case HEALTH_BOOST: return net.minestom.server.potion.PotionEffect.HEALTH_BOOST;
            case ABSORPTION: return net.minestom.server.potion.PotionEffect.ABSORPTION;
            case SATURATION: return net.minestom.server.potion.PotionEffect.SATURATION;
            default: return null;
        }
    }
    public void addPotionEffect(PotionEffect e) { addPotionEffect(e, false); }
    public void addPotionEffect(PotionEffect e, boolean force) {
        if (e != null && e.getType() != null) effects.put(e.getType(), e);
    }
    public void removePotionEffect(PotionEffectType t) { if (t != null) effects.remove(t); }
    public Collection<PotionEffect> getActivePotionEffects() { return new ArrayList<>(effects.values()); }

    public void chat(String message) {
        if (message == null) return;
        System.out.println("[say] " + getName() + ": " + message);
        for (net.minestom.server.entity.Player p : mp.getInstance() == null
                ? java.util.Collections.<net.minestom.server.entity.Player>emptySet() : mp.getInstance().getPlayers()) {
            p.sendMessage(net.kyori.adventure.text.Component.text("<" + getName() + "> " + message));
        }
    }

    @Override public void sendMessage(String msg) {
        mp.sendMessage(net.kyori.adventure.text.Component.text(msg == null ? "" : msg));
    }

    public net.h2020.minestom.ai.compat.inventory.InventoryView getOpenInventory() {
        if (botRef == null) {
            net.minestom.server.inventory.AbstractInventory raw = mp.getOpenInventory();
            if (raw instanceof net.minestom.server.inventory.Inventory inv
                    && net.h2020.minestom.ShopMenu.pageOf(inv) != null) {
                if (mirroredInv != inv) {
                    net.h2020.minestom.ai.compat.inventory.Inventory top =
                            new net.h2020.minestom.ai.compat.inventory.Inventory(inv.getSize());
                    top.setHolder(new net.h2020.minestom.ai.api.gui.Menu());
                    mirroredInv = inv;
                    mirroredView = new net.h2020.minestom.ai.compat.inventory.InventoryView(
                            net.h2020.minestom.ai.compat.event.inventory.InventoryType.CHEST, top);
                }
                for (int i = 0; i < inv.getSize(); i++)
                    mirroredView.getTopInventory().setItem(i,
                            net.h2020.minestom.ai.compat.inventory.ItemStack.fromMinestom(inv.getItemStack(i)));
                return mirroredView;
            }
        }
        return openView;
    }

    public void setOpenInventoryView(net.h2020.minestom.ai.compat.inventory.InventoryView view) {
        this.openView = view == null
                ? new net.h2020.minestom.ai.compat.inventory.InventoryView(
                        net.h2020.minestom.ai.compat.event.inventory.InventoryType.CRAFTING)
                : view;
    }
    public net.h2020.minestom.ai.compat.event.entity.EntityDamageEvent getLastDamageCause() { return null; }

    @Override public String toString() { return "Player(" + getName() + ")"; }
}
