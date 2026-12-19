package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.registry.RegistryKey;

/**
 * What a Bed Wars player spawns with, from the Bukkit {@code giveKit}: a wooden sword (sharpened by the team's
 * Sharpened Swords tier) and leather armour (protected by the team's Reinforced Armor tier).
 *
 * <p>The per-player tool tiers (pickaxe, axe) and shears are bought, not part of the base spawn kit, so they are
 * not here.
 */
public final class BedwarsKits {

    private BedwarsKits() { }

    /** Clear the inventory and put the team's spawn kit in it. */
    public static void apply(BedwarsGame game, String team, PlayerInventory inv) {
        apply(game, team, null, inv);
    }

    /** The same, with the player's bought tool tiers in slots 1 and 2 (pickaxe, axe). */
    public static void apply(BedwarsGame game, String team, java.util.UUID player, PlayerInventory inv) {
        inv.clear();
        int sharpness = game.upgradeLevel(team, Upgrades.SHARPNESS);
        int protection = game.upgradeLevel(team, Upgrades.PROTECTION);

        inv.setItemStack(0, ench(ItemStack.of(Material.WOODEN_SWORD), Enchantment.SHARPNESS, sharpness));

        inv.setEquipment(EquipmentSlot.BOOTS, (byte) 0,
                ench(ItemStack.of(Material.LEATHER_BOOTS), Enchantment.PROTECTION, protection));
        inv.setEquipment(EquipmentSlot.LEGGINGS, (byte) 0,
                ench(ItemStack.of(Material.LEATHER_LEGGINGS), Enchantment.PROTECTION, protection));
        inv.setEquipment(EquipmentSlot.CHESTPLATE, (byte) 0,
                ench(ItemStack.of(Material.LEATHER_CHESTPLATE), Enchantment.PROTECTION, protection));
        inv.setEquipment(EquipmentSlot.HELMET, (byte) 0,
                ench(ItemStack.of(Material.LEATHER_HELMET), Enchantment.PROTECTION, protection));

        if (player != null) {
            int sharp = game.upgradeLevel(team, Upgrades.SHARPNESS);
            ToolTiers.Tier pick = game.tool(player, true);
            if (pick != null) inv.setItemStack(1, ToolTiers.build(pick, sharp));
            ToolTiers.Tier axe = game.tool(player, false);
            if (axe != null) inv.setItemStack(2, ToolTiers.build(axe, sharp));
        }
    }

    private static ItemStack ench(ItemStack s, RegistryKey<Enchantment> e, int level) {
        if (level <= 0) return s;
        EnchantmentList cur = s.get(DataComponents.ENCHANTMENTS);
        return s.with(DataComponents.ENCHANTMENTS, (cur == null ? EnchantmentList.EMPTY : cur).with(e, level));
    }
}
