package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.registry.RegistryKey;
import net.minestom.server.utils.Unit;

/**
 * What a Bed Wars player spawns with, from the Bukkit {@code giveKit}: a wooden sword (sharpened by the team's
 * Sharpened Swords tier), permanent armour (protected by the team's Reinforced Armor tier and upgraded by the
 * shop), the bought tool tiers and shears, and team-coloured leather armour dye.
 */
public final class BedwarsKits {

    private static final Material[][] ARMOR = {
            {Material.LEATHER_BOOTS, Material.LEATHER_LEGGINGS},
            {Material.CHAINMAIL_BOOTS, Material.CHAINMAIL_LEGGINGS},
            {Material.IRON_BOOTS, Material.IRON_LEGGINGS},
            {Material.DIAMOND_BOOTS, Material.DIAMOND_LEGGINGS}};

    private BedwarsKits() { }

    /** Clear the inventory and put the team's spawn kit in it. */
    public static void apply(BedwarsGame game, String team, PlayerInventory inv) {
        apply(game, team, null, inv);
    }

    /** The same, with the player's bought tool tiers in slots 1 and 2 (pickaxe, axe). */
    public static void apply(BedwarsGame game, String team, java.util.UUID player, PlayerInventory inv) {
        inv.clear();
        int sharpness = game.upgradeLevel(team, Upgrades.SHARPNESS);

        inv.setItemStack(0, Shop.sword(Material.WOODEN_SWORD, sharpness));
        applyArmor(game, team, player, inv);
        inv.setItemStack(8, ItemStack.of(Material.COMPASS)
                .withCustomName(net.kyori.adventure.text.Component.text("\u00a7a\u00a7lCompass \u00a77(Right Click)"))
                .withLore(net.kyori.adventure.text.Component.text(
                        "\u00a77Right-click to open Tracker & Communications!")));

        if (player != null) {
            ToolTiers.Tier pick = game.tool(player, true);
            if (pick != null) inv.setItemStack(1, ToolTiers.build(pick, sharpness));
            ToolTiers.Tier axe = game.tool(player, false);
            if (axe != null) inv.setItemStack(2, ToolTiers.build(axe, sharpness));
            if (game.ownsShears(player)) inv.addItemStack(Shop.deliver(ShopItem.SHEARS, team, 0));
        }
    }

    /** Re-apply the player's permanent armour (tier, team dye and Protection) to the equipped slots. */
    public static void applyArmor(BedwarsGame game, String team, java.util.UUID player, PlayerInventory inv) {
        int protection = game.upgradeLevel(team, Upgrades.PROTECTION);
        int feather = game.upgradeLevel(team, Upgrades.CUSHIONED_BOOTS);
        int tier = player == null ? 0 : game.armorTier(player);
        Material[] lower = ARMOR[Math.max(0, Math.min(3, tier))];
        inv.setEquipment(EquipmentSlot.BOOTS, (byte) 0, ench(armorPiece(lower[0], team, protection),
                Enchantment.FEATHER_FALLING, feather));
        inv.setEquipment(EquipmentSlot.LEGGINGS, (byte) 0, armorPiece(lower[1], team, protection));
        inv.setEquipment(EquipmentSlot.CHESTPLATE, (byte) 0,
                armorPiece(Material.LEATHER_CHESTPLATE, team, protection));
        inv.setEquipment(EquipmentSlot.HELMET, (byte) 0, armorPiece(Material.LEATHER_HELMET, team, protection));
    }

    private static ItemStack armorPiece(Material m, String team, int protection) {
        ItemStack s = ItemStack.of(m).with(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        if (m.name().startsWith("minecraft:leather_") || m.name().startsWith("leather_"))
            s = s.with(DataComponents.DYED_COLOR, TeamColors.armor(team));
        return ench(s, Enchantment.PROTECTION, protection);
    }

    private static ItemStack ench(ItemStack s, RegistryKey<Enchantment> e, int level) {
        if (level <= 0) return s;
        EnchantmentList cur = s.get(DataComponents.ENCHANTMENTS);
        return s.with(DataComponents.ENCHANTMENTS, (cur == null ? EnchantmentList.EMPTY : cur).with(e, level));
    }
}
