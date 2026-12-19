package net.h2020.minestom.ai.compat.inventory;

import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.enchantments.Enchantment;

import java.util.HashMap;
import java.util.Map;

/** A compat item stack carrying the material/amount/durability/enchantments the AI reasons about. */
public class ItemStack implements Cloneable {

    private Material type;
    private int amount;
    private short durability;
    private final Map<Enchantment, Integer> ench = new HashMap<>();

    public ItemStack(Material type) { this(type, 1); }
    public ItemStack(Material type, int amount) { this(type, amount, (short) 0); }
    public ItemStack(Material type, int amount, short durability) {
        this.type = type == null ? Material.AIR : type;
        this.amount = amount;
        this.durability = durability;
    }
    public ItemStack(Material type, int amount, short durability, byte data) { this(type, amount, durability); }

    public Material getType() { return type; }
    public void setType(Material m) { this.type = m == null ? Material.AIR : m; }
    public int getAmount() { return amount; }
    public void setAmount(int n) { this.amount = n; }
    public short getDurability() { return durability; }
    public void setDurability(short d) { this.durability = d; }
    public int getEnchantmentLevel(Enchantment e) { return e == null ? 0 : ench.getOrDefault(e, 0); }
    public void addEnchantment(Enchantment e, int level) { if (e != null) ench.put(e, level); }
    public boolean containsEnchantment(Enchantment e) { return getEnchantmentLevel(e) > 0; }
    public Map<Enchantment, Integer> getEnchantments() { return ench; }
    public boolean hasEnchantments() { return !ench.isEmpty(); }
    public ItemStack withAmount(int n) { return new ItemStack(type, n, durability); }

    @Override public ItemStack clone() {
        ItemStack c = new ItemStack(type, amount, durability);
        c.ench.putAll(ench);
        return c;
    }

    @Override public boolean equals(Object o) {
        if (!(o instanceof ItemStack)) return false;
        ItemStack i = (ItemStack) o;
        return type == i.type && amount == i.amount && durability == i.durability && ench.equals(i.ench);
    }
    @Override public int hashCode() { return type.hashCode() * 31 + amount; }
    @Override public String toString() { return type + " x" + amount; }

    /** Wrap a Minestom item stack. */
    public static ItemStack fromMinestom(net.minestom.server.item.ItemStack ms) {
        if (ms == null || ms.isAir()) return null;
        String key = ms.material().key().value();
        Material m;
        short dur = 0;
        if (key.equals("potion")) { m = Material.POTION; dur = 8193; }
        else if (key.equals("splash_potion") || key.equals("lingering_potion")) { m = Material.POTION; dur = (short) (16384 | 8193); }
        else if (key.equals("fire_charge")) { m = Material.FIREBALL; }
        else if (key.equals("snowball")) { m = Material.SNOW_BALL; }
        else if (key.equals("sugar_cane")) { m = Material.SUGAR_CANE; }
        else m = Material.fromBlockKey(key);
        ItemStack out = new ItemStack(m, ms.amount(), dur);
        return out;
    }

    /** Convert to a Minestom item stack (material + amount; enchantments are not written yet). */
    public net.minestom.server.item.ItemStack toMinestom() {
        String key = type.blockKey();
        if (type == Material.FIREBALL) key = "fire_charge";
        if (type == Material.SNOW_BALL) key = "snowball";
        if (type == Material.POTION) key = (durability & 16384) != 0 ? "splash_potion" : "potion";
        net.minestom.server.item.Material mm = net.minestom.server.item.Material.fromKey(key);
        if (mm == null) mm = net.minestom.server.item.Material.AIR;
        return net.minestom.server.item.ItemStack.of(mm, Math.max(1, amount));
    }
}
