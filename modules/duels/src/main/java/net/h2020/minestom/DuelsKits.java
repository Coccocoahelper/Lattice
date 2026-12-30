package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.potion.PotionType;
import net.minestom.server.registry.RegistryKey;

/**
 * The Duels kits, ported from the Bukkit {@code DuelsKit}: every mode's starting inventory in one place, hotbar
 * order included (sword in slot 0, rod in 1, arrow/pearl at 7-8 - the order the modes were played with).
 *
 * <p>Armour goes into the equipment slots. Potion effects a mode keeps up (Boxing's Speed II) are not applied yet;
 * the potion items themselves are.
 */
public final class DuelsKits {

    private DuelsKits() { }

    /** Mode effects kept up for the whole duel: Boxing's permanent Speed II. */
    public static void applyEffects(DuelsModes.Mode mode, net.minestom.server.entity.Player p) {
        if (p == null) return;
        if ("duels_boxing".equals(mode.id())) {
            p.removeEffect(net.minestom.server.potion.PotionEffect.SPEED);
            p.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.SPEED,
                    1, 20 * 60 * 600));
        }
    }

    /** Fill an inventory for this mode, clearing whatever was there. */
    public static void apply(DuelsModes.Mode mode, PlayerInventory inv) {
        inv.clear();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HELMET, EquipmentSlot.CHESTPLATE,
                EquipmentSlot.LEGGINGS, EquipmentSlot.BOOTS}) {
            inv.setEquipment(slot, (byte) 0, ItemStack.AIR);
        }

        switch (mode.id()) {
            case "duels_classic" -> classic(inv);
            case "duels_sumo" -> sumo(inv);
            case "duels_boxing" -> boxing(inv);
            case "duels_nodebuff" -> noDebuff(inv);
            case "duels_combo" -> combo(inv);
            case "duels_uhc" -> uhc(inv);
            case "duels_op" -> op(inv);
            case "duels_bow" -> bow(inv);
            default -> classic(inv);
        }
    }

    private static void classic(PlayerInventory inv) {
        armour(inv, item(Material.IRON_BOOTS), item(Material.IRON_LEGGINGS),
                item(Material.IRON_CHESTPLATE), item(Material.IRON_HELMET));
        inv.setItemStack(0, item(Material.IRON_SWORD));
        inv.setItemStack(1, item(Material.FISHING_ROD));
        inv.setItemStack(2, item(Material.BOW));
        inv.setItemStack(8, ItemStack.of(Material.ARROW, 5));
    }

    private static void sumo(PlayerInventory inv) {
        // nothing at all: the punch is the whole kit
    }

    private static void boxing(PlayerInventory inv) {
        inv.setItemStack(0, item(Material.DIAMOND_SWORD));
        inv.setItemStack(1, item(Material.PUFFERFISH));      // the fish, as Hypixel had it (1.8 RAW_FISH)
    }

    private static void noDebuff(PlayerInventory inv) {
        armour(inv,
                ench(item(Material.DIAMOND_BOOTS), Enchantment.PROTECTION, 2),
                ench(item(Material.DIAMOND_LEGGINGS), Enchantment.PROTECTION, 2),
                ench(item(Material.DIAMOND_CHESTPLATE), Enchantment.PROTECTION, 2),
                ench(item(Material.DIAMOND_HELMET), Enchantment.PROTECTION, 2));
        inv.setItemStack(0, ench(ench(item(Material.DIAMOND_SWORD), Enchantment.SHARPNESS, 1),
                Enchantment.FIRE_ASPECT, 1));
        inv.setItemStack(1, potion(PotionType.STRONG_HEALING, true, 28));
        inv.setItemStack(2, potion(PotionType.STRONG_SWIFTNESS, false, 4));
        inv.setItemStack(3, potion(PotionType.FIRE_RESISTANCE, false, 1));
        inv.setItemStack(8, ItemStack.of(Material.COOKED_BEEF, 64));
        inv.setItemStack(7, ItemStack.of(Material.ENDER_PEARL, 12));
    }

    private static void combo(PlayerInventory inv) {
        armour(inv,
                ench(ench(item(Material.DIAMOND_BOOTS), Enchantment.PROTECTION, 5), Enchantment.FEATHER_FALLING, 2),
                ench(item(Material.DIAMOND_LEGGINGS), Enchantment.PROTECTION, 5),
                ench(item(Material.DIAMOND_CHESTPLATE), Enchantment.PROTECTION, 5),
                ench(item(Material.DIAMOND_HELMET), Enchantment.PROTECTION, 5));
        inv.setItemStack(0, ench(item(Material.DIAMOND_SWORD), Enchantment.SHARPNESS, 2));
        inv.setItemStack(1, ItemStack.of(Material.ENCHANTED_GOLDEN_APPLE, 32));
        inv.setItemStack(2, potion(PotionType.STRONG_STRENGTH, false, 1));
        inv.setItemStack(3, potion(PotionType.STRONG_SWIFTNESS, false, 1));
        inv.setItemStack(7, ItemStack.of(Material.ENDER_PEARL, 5));
    }

    private static void uhc(PlayerInventory inv) {
        armour(inv,
                ench(item(Material.DIAMOND_BOOTS), Enchantment.PROTECTION, 2),
                ench(item(Material.DIAMOND_LEGGINGS), Enchantment.PROTECTION, 2),
                ench(item(Material.DIAMOND_CHESTPLATE), Enchantment.PROJECTILE_PROTECTION, 2),
                ench(item(Material.DIAMOND_HELMET), Enchantment.PROTECTION, 2));
        inv.setItemStack(0, ench(item(Material.DIAMOND_SWORD), Enchantment.SHARPNESS, 3));
        inv.setItemStack(1, item(Material.FISHING_ROD));
        inv.setItemStack(2, ench(item(Material.BOW), Enchantment.POWER, 2));
        inv.setItemStack(3, ItemStack.of(Material.GOLDEN_APPLE, 6));
        inv.setItemStack(4, ItemStack.of(Material.ENCHANTED_GOLDEN_APPLE, 3));
        inv.setItemStack(5, ItemStack.of(Material.LAVA_BUCKET, 2));
        inv.setItemStack(6, ItemStack.of(Material.WATER_BUCKET, 2));
        inv.setItemStack(7, item(Material.DIAMOND_AXE));
        inv.setItemStack(8, ItemStack.of(Material.ARROW, 16));
        inv.setItemStack(9, ItemStack.of(Material.COBBLESTONE, 64));
        inv.setItemStack(10, ItemStack.of(Material.COBBLESTONE, 64));
    }

    private static void op(PlayerInventory inv) {
        armour(inv,
                ench(item(Material.DIAMOND_BOOTS), Enchantment.PROTECTION, 3),
                ench(item(Material.DIAMOND_LEGGINGS), Enchantment.PROTECTION, 3),
                ench(item(Material.DIAMOND_CHESTPLATE), Enchantment.PROTECTION, 4),
                ench(item(Material.DIAMOND_HELMET), Enchantment.PROTECTION, 3));
        inv.setItemStack(0, ench(item(Material.DIAMOND_SWORD), Enchantment.SHARPNESS, 5));
        inv.setItemStack(1, item(Material.FISHING_ROD));
        inv.setItemStack(2, ench(item(Material.BOW), Enchantment.POWER, 4));
        inv.setItemStack(3, ench(item(Material.FLINT_AND_STEEL), Enchantment.UNBREAKING, 3));
        inv.setItemStack(4, ItemStack.of(Material.GOLDEN_APPLE, 6));
        inv.setItemStack(5, potion(PotionType.STRONG_SWIFTNESS, true, 2));
        inv.setItemStack(6, potion(PotionType.REGENERATION, true, 2));
        inv.setItemStack(8, ItemStack.of(Material.ARROW, 20));
    }

    private static void bow(PlayerInventory inv) {
        armour(inv, item(Material.CHAINMAIL_BOOTS), item(Material.CHAINMAIL_LEGGINGS),
                item(Material.CHAINMAIL_CHESTPLATE), item(Material.CHAINMAIL_HELMET));
        ItemStack b = ench(ench(ench(item(Material.BOW), Enchantment.POWER, 1),
                Enchantment.INFINITY, 1), Enchantment.PUNCH, 1);
        inv.setItemStack(0, b);
        inv.setItemStack(1, ItemStack.of(Material.ARROW, 1));
        inv.setItemStack(7, ItemStack.of(Material.ENDER_PEARL, 1));
    }

    // ---- helpers -------------------------------------------------------------------------------------

    private static ItemStack item(Material m) { return ItemStack.of(m); }

    private static void armour(PlayerInventory inv, ItemStack boots, ItemStack leggings, ItemStack chest,
                               ItemStack helmet) {
        inv.setEquipment(EquipmentSlot.BOOTS, (byte) 0, boots);
        inv.setEquipment(EquipmentSlot.LEGGINGS, (byte) 0, leggings);
        inv.setEquipment(EquipmentSlot.CHESTPLATE, (byte) 0, chest);
        inv.setEquipment(EquipmentSlot.HELMET, (byte) 0, helmet);
    }

    private static ItemStack ench(ItemStack s, RegistryKey<Enchantment> e, int level) {
        EnchantmentList cur = s.get(DataComponents.ENCHANTMENTS);
        return s.with(DataComponents.ENCHANTMENTS, (cur == null ? EnchantmentList.EMPTY : cur).with(e, level));
    }

    private static ItemStack potion(PotionType type, boolean splash, int amount) {
        return ItemStack.of(splash ? Material.SPLASH_POTION : Material.POTION, amount)
                .with(DataComponents.POTION_CONTENTS, new PotionContents(type));
    }
}
