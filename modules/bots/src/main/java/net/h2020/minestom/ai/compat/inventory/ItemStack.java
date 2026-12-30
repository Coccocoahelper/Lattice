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

    private static final Map<String, Enchantment> ENCHANTMENTS = Map.ofEntries(
            Map.entry("protection", Enchantment.PROTECTION_ENVIRONMENTAL), Map.entry("fire_protection", Enchantment.PROTECTION_FIRE),
            Map.entry("feather_falling", Enchantment.PROTECTION_FALL), Map.entry("blast_protection", Enchantment.PROTECTION_EXPLOSIONS),
            Map.entry("projectile_protection", Enchantment.PROTECTION_PROJECTILE), Map.entry("respiration", Enchantment.OXYGEN),
            Map.entry("aqua_affinity", Enchantment.WATER_WORKER), Map.entry("thorns", Enchantment.THORNS),
            Map.entry("sharpness", Enchantment.DAMAGE_ALL), Map.entry("smite", Enchantment.DAMAGE_UNDEAD),
            Map.entry("bane_of_arthropods", Enchantment.DAMAGE_ARTHROPODS), Map.entry("knockback", Enchantment.KNOCKBACK),
            Map.entry("fire_aspect", Enchantment.FIRE_ASPECT), Map.entry("looting", Enchantment.LOOT_BONUS_MOBS),
            Map.entry("efficiency", Enchantment.DIG_SPEED), Map.entry("silk_touch", Enchantment.SILK_TOUCH),
            Map.entry("unbreaking", Enchantment.DURABILITY), Map.entry("fortune", Enchantment.LOOT_BONUS_BLOCKS),
            Map.entry("power", Enchantment.ARROW_DAMAGE), Map.entry("punch", Enchantment.ARROW_KNOCKBACK),
            Map.entry("flame", Enchantment.ARROW_FIRE), Map.entry("infinity", Enchantment.ARROW_INFINITE));

    /** The 1.8 number of a potion's kind (its strength does not matter here), 0 for water and kinds nobody uses. */
    private static short potion(net.minestom.server.item.ItemStack ms) {
        net.minestom.server.item.component.PotionContents c = ms.get(net.minestom.server.component.DataComponents.POTION_CONTENTS);
        if (c == null) return 0;
        String kind = c.potion() != null ? c.potion().key().value()
                : c.customEffects() != null && !c.customEffects().isEmpty() ? c.customEffects().get(0).id().key().value() : "";
        return switch (kind.replace("long_", "").replace("strong_", "")) {
            case "regeneration" -> 8193;
            case "swiftness", "speed" -> 8194;
            case "fire_resistance" -> 8195;
            case "poison" -> 8196;
            case "healing", "instant_health" -> 8197;
            case "harming", "instant_damage" -> 8198;
            case "weakness" -> 8200;
            case "strength" -> 8201;
            case "slowness" -> 8202;
            case "leaping", "jump_boost" -> 8203;
            case "invisibility" -> 8206;
            case "night_vision" -> 8208;
            default -> 0;
        };
    }

    /** Wrap a Minestom item stack. */
    public static ItemStack fromMinestom(net.minestom.server.item.ItemStack ms) {
        if (ms == null || ms.isAir()) return null;
        String key = ms.material().key().value();
        Material m;
        short dur = 0;
        if (key.equals("potion")) { m = Material.POTION; dur = potion(ms); }
        else if (key.equals("splash_potion") || key.equals("lingering_potion")) { m = Material.POTION; dur = (short) (16384 | potion(ms)); }
        else if (key.equals("enchanted_golden_apple")) { m = Material.GOLDEN_APPLE; dur = 1; }
        else if (key.equals("fire_charge")) { m = Material.FIREBALL; }
        else if (key.equals("snowball")) { m = Material.SNOW_BALL; }
        else if (key.equals("sugar_cane")) { m = Material.SUGAR_CANE; }
        else m = Material.fromItemKey(key);
        ItemStack out = new ItemStack(m, ms.amount(), dur);
        net.minestom.server.item.component.EnchantmentList list = ms.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        if (list != null) list.enchantments().forEach((e, level) -> {
            Enchantment old = ENCHANTMENTS.get(e.key().value());
            if (old != null) out.ench.put(old, level);
        });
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
