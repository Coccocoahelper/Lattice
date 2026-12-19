package net.h2020.minestom;

import net.minestom.server.inventory.AbstractInventory;
import net.minestom.server.inventory.TransactionOption;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.HashSet;
import java.util.Set;

/**
 * The Bed Wars team chest rules, ported from the Bukkit {@code TeamChest}: what you cannot use again (swords,
 * tools, shears, compass, armour) stays with you; everything else can be deposited into the shared chest, and the
 * confirmation is Hypixel's deposit line.
 */
public final class TeamChest {

    private static final Set<Material> KEEP = new HashSet<Material>();

    static {
        KEEP.add(Material.WOODEN_SWORD); KEEP.add(Material.STONE_SWORD); KEEP.add(Material.IRON_SWORD);
        KEEP.add(Material.DIAMOND_SWORD); KEEP.add(Material.GOLDEN_SWORD);
        KEEP.add(Material.WOODEN_PICKAXE); KEEP.add(Material.STONE_PICKAXE); KEEP.add(Material.IRON_PICKAXE);
        KEEP.add(Material.DIAMOND_PICKAXE); KEEP.add(Material.GOLDEN_PICKAXE);
        KEEP.add(Material.WOODEN_AXE); KEEP.add(Material.STONE_AXE); KEEP.add(Material.IRON_AXE);
        KEEP.add(Material.DIAMOND_AXE); KEEP.add(Material.GOLDEN_AXE);
        KEEP.add(Material.SHEARS); KEEP.add(Material.COMPASS);
        KEEP.add(Material.LEATHER_HELMET); KEEP.add(Material.LEATHER_CHESTPLATE);
        KEEP.add(Material.LEATHER_LEGGINGS); KEEP.add(Material.LEATHER_BOOTS);
        KEEP.add(Material.CHAINMAIL_HELMET); KEEP.add(Material.CHAINMAIL_CHESTPLATE);
        KEEP.add(Material.CHAINMAIL_LEGGINGS); KEEP.add(Material.CHAINMAIL_BOOTS);
        KEEP.add(Material.IRON_HELMET); KEEP.add(Material.IRON_CHESTPLATE);
        KEEP.add(Material.IRON_LEGGINGS); KEEP.add(Material.IRON_BOOTS);
        KEEP.add(Material.DIAMOND_HELMET); KEEP.add(Material.DIAMOND_CHESTPLATE);
        KEEP.add(Material.DIAMOND_LEGGINGS); KEEP.add(Material.DIAMOND_BOOTS);
    }

    private TeamChest() { }

    /** True for the things a player keeps: swords, tools, shears, compass and armour. */
    public static boolean keep(Material m) { return m != null && KEEP.contains(m); }

    /**
     * Deposit a held stack into the chest.
     *
     * @return what did not fit (a stack of the same item); air when the whole stack went in, and the stack untouched
     *         when the item is one the player keeps
     */
    public static ItemStack deposit(AbstractInventory chest, ItemStack held) {
        if (held == null || held.isAir()) return ItemStack.AIR;
        if (keep(held.material())) return held;
        ItemStack left = chest.addItemStack(held, TransactionOption.ALL);
        return left == null ? ItemStack.AIR : left;
    }

    /** Hypixel's deposit line: "Deposited x16 Iron Ingots into Team Chest! (64 Total)". */
    static String line(Material m, int amount, int total, boolean ender) {
        String name;
        boolean plural;
        if (m == Material.IRON_INGOT) { name = "Iron Ingot"; plural = true; }
        else if (m == Material.GOLD_INGOT) { name = "Gold Ingot"; plural = true; }
        else if (m == Material.DIAMOND) { name = "Diamond"; plural = true; }
        else if (m == Material.EMERALD) { name = "Emerald"; plural = true; }
        else { name = pretty(m); plural = false; }   // everything else is a mass noun: "16 Wool", never "Wools"
        return "Deposited x" + amount + " " + name + (plural && amount != 1 ? "s" : "")
                + " into " + (ender ? "Ender Chest" : "Team Chest") + "! (" + total + " Total)";
    }

    private static String pretty(Material m) {
        String n = m.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }
}
