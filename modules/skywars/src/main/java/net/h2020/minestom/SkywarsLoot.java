package net.h2020.minestom;

import net.h2020.minestom.LootTable.Category;
import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.potion.PotionType;
import net.minestom.server.registry.RegistryKey;

/**
 * Hypixel SkyWars (summer 2020) chest loot, ported from the Bukkit {@code SkywarsLoot}: the same four tables, the
 * same weights and the same item rolls. Only the item construction changes - legacy numeric materials and
 * enchantments to Minestom's item components.
 *
 * <p>Potions carry their base type only; the amplifer a Bukkit potion encoded in its durability is not applied yet.
 */
public final class SkywarsLoot {

    public static final LootTable NORMAL_ISLAND = new LootTable("normal_island");
    public static final LootTable NORMAL_MID = new LootTable("normal_mid");
    public static final LootTable INSANE_ISLAND = new LootTable("insane_island");
    public static final LootTable INSANE_MID = new LootTable("insane_mid");

    public static LootTable island(boolean insane) { return insane ? INSANE_ISLAND : NORMAL_ISLAND; }
    public static LootTable mid(boolean insane) { return insane ? INSANE_MID : NORMAL_MID; }

    private static int rnd(int min, int max) { return java.util.concurrent.ThreadLocalRandom.current().nextInt(min, max + 1); }
    private static boolean chance(double p) { return java.util.concurrent.ThreadLocalRandom.current().nextDouble() < p; }

    private static ItemStack item(Material m, int min, int max) { return ItemStack.of(m, rnd(min, max)); }

    private static ItemStack ench(ItemStack stack, RegistryKey<Enchantment> enchantment, int level) {
        EnchantmentList current = stack.get(DataComponents.ENCHANTMENTS);
        EnchantmentList next = (current == null ? EnchantmentList.EMPTY : current).with(enchantment, level);
        return stack.with(DataComponents.ENCHANTMENTS, next);
    }

    private static ItemStack armor(Material m, double enchChance, int minLvl, int maxLvl) {
        ItemStack s = ItemStack.of(m);
        return chance(enchChance) ? ench(s, Enchantment.PROTECTION, rnd(minLvl, maxLvl)) : s;
    }

    private static ItemStack sword(Material m, double sharpChance, int minLvl, int maxLvl, double fireChance) {
        ItemStack s = ItemStack.of(m);
        if (chance(sharpChance)) s = ench(s, Enchantment.SHARPNESS, rnd(minLvl, maxLvl));
        if (chance(fireChance)) s = ench(s, Enchantment.FIRE_ASPECT, 1);
        return s;
    }

    private static ItemStack bow(double powerChance, int minLvl, int maxLvl, double punchChance, double flameChance) {
        ItemStack s = ItemStack.of(Material.BOW);
        if (chance(powerChance)) s = ench(s, Enchantment.POWER, rnd(minLvl, maxLvl));
        if (chance(punchChance)) s = ench(s, Enchantment.PUNCH, 1);
        if (chance(flameChance)) s = ench(s, Enchantment.FLAME, 1);
        return s;
    }

    private static ItemStack tool(Material m, int effMin, int effMax) {
        return ench(ItemStack.of(m), Enchantment.EFFICIENCY, rnd(effMin, effMax));
    }

    private static ItemStack potion(PotionType t, int lvl, boolean splash) {
        return ItemStack.of(splash ? Material.SPLASH_POTION : Material.POTION)
                .with(DataComponents.POTION_CONTENTS, new PotionContents(t));
    }

static {
        // ============================== NORMAL - ISLAND ==============================
        NORMAL_ISLAND
                // armor
                .add(Category.ARMOR, 9, () -> armor(Material.IRON_HELMET, 0.05, 1, 1))
                .add(Category.ARMOR, 5, () -> armor(Material.IRON_CHESTPLATE, 0.05, 1, 1))
                .add(Category.ARMOR, 6, () -> armor(Material.IRON_LEGGINGS, 0.05, 1, 1))
                .add(Category.ARMOR, 9, () -> armor(Material.IRON_BOOTS, 0.05, 1, 1))
                .add(Category.ARMOR, 7, () -> armor(Material.CHAINMAIL_HELMET, 0.1, 1, 1))
                .add(Category.ARMOR, 7, () -> armor(Material.CHAINMAIL_CHESTPLATE, 0.1, 1, 1))
                .add(Category.ARMOR, 7, () -> armor(Material.CHAINMAIL_LEGGINGS, 0.1, 1, 1))
                .add(Category.ARMOR, 7, () -> armor(Material.CHAINMAIL_BOOTS, 0.1, 1, 1))
                .add(Category.ARMOR, 5, () -> armor(Material.GOLDEN_HELMET, 0.15, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.GOLDEN_CHESTPLATE, 0.15, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.GOLDEN_LEGGINGS, 0.15, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.GOLDEN_BOOTS, 0.15, 1, 2))
                .add(Category.ARMOR, 3, () -> armor(Material.DIAMOND_HELMET, 0, 0, 0))
                .add(Category.ARMOR, 3, () -> armor(Material.DIAMOND_BOOTS, 0, 0, 0))
                .add(Category.ARMOR, 1, () -> armor(Material.DIAMOND_CHESTPLATE, 0, 0, 0))
                // swords
                .add(Category.SWORD, 14, () -> sword(Material.STONE_SWORD, 0.08, 1, 1, 0))
                .add(Category.SWORD, 7, () -> sword(Material.IRON_SWORD, 0.1, 1, 1, 0))
                .add(Category.SWORD, 1, () -> sword(Material.DIAMOND_SWORD, 0, 0, 0, 0))
                // blocks
                .add(Category.BLOCKS, 12, () -> item(Material.STONE, 16, 32))
                .add(Category.BLOCKS, 12, () -> item(Material.OAK_PLANKS, 16, 32))
                .add(Category.BLOCKS, 4, () -> ItemStack.of(Material.STONE, 64))
                .add(Category.BLOCKS, 3, () -> item(Material.OAK_LOG, 4, 8))
                // projectiles
                .add(Category.PROJECTILE, 8, () -> ItemStack.of(Material.SNOWBALL, 16))
                .add(Category.PROJECTILE, 8, () -> ItemStack.of(Material.EGG, 16))
                .add(Category.BOW, 4, () -> bow(0.1, 1, 1, 0, 0))
                .add(Category.PROJECTILE, 5, () -> item(Material.ARROW, 8, 16))
                // food
                .add(Category.FOOD, 8, () -> item(Material.COOKED_BEEF, 3, 8))
                .add(Category.FOOD, 5, () -> item(Material.COOKED_CHICKEN, 3, 8))
                .add(Category.FOOD, 4, () -> item(Material.BREAD, 4, 10))
                .add(Category.FOOD, 3, () -> item(Material.GOLDEN_APPLE, 1, 2))
                // utility
                .add(Category.UTILITY, 2, () -> ItemStack.of(Material.ENDER_PEARL, 1))
                .add(Category.UTILITY, 4, () -> ItemStack.of(Material.LAVA_BUCKET, 1))
                .add(Category.UTILITY, 5, () -> ItemStack.of(Material.WATER_BUCKET, 1))
                .add(Category.UTILITY, 4, () -> ItemStack.of(Material.FISHING_ROD, 1))
                .add(Category.UTILITY, 2, () -> ItemStack.of(Material.FLINT_AND_STEEL, 1))
                .add(Category.UTILITY, 3, () -> item(Material.EXPERIENCE_BOTTLE, 4, 8))
                .add(Category.UTILITY, 2, () -> item(Material.TNT, 1, 2))
                // tools
                .add(Category.TOOL, 5, () -> ItemStack.of(Material.IRON_PICKAXE, 1))
                .add(Category.TOOL, 2, () -> tool(Material.DIAMOND_PICKAXE, 1, 1))
                .add(Category.TOOL, 4, () -> ItemStack.of(Material.IRON_AXE, 1))
                .add(Category.TOOL, 3, () -> ItemStack.of(Material.STONE_PICKAXE, 1))
                // potions
                .add(Category.POTION, 2, () -> potion(PotionType.SWIFTNESS, 2, false))
                .add(Category.POTION, 1, () -> potion(PotionType.FIRE_RESISTANCE, 1, false))
                .add(Category.POTION, 1, () -> potion(PotionType.HEALING, 1, true));

        // ============================== NORMAL - MID ==============================
        NORMAL_MID
                .add(Category.ARMOR, 6, () -> armor(Material.DIAMOND_HELMET, 0.25, 1, 1))
                .add(Category.ARMOR, 4, () -> armor(Material.DIAMOND_CHESTPLATE, 0.25, 1, 1))
                .add(Category.ARMOR, 4, () -> armor(Material.DIAMOND_LEGGINGS, 0.25, 1, 1))
                .add(Category.ARMOR, 6, () -> armor(Material.DIAMOND_BOOTS, 0.25, 1, 1))
                .add(Category.ARMOR, 3, () -> armor(Material.IRON_CHESTPLATE, 0.6, 1, 2))
                .add(Category.ARMOR, 3, () -> armor(Material.IRON_LEGGINGS, 0.6, 1, 2))
                .add(Category.SWORD, 5, () -> sword(Material.DIAMOND_SWORD, 0.3, 1, 1, 0))
                .add(Category.SWORD, 6, () -> sword(Material.IRON_SWORD, 0.7, 1, 2, 0))
                .add(Category.BOW, 5, () -> bow(0.8, 1, 2, 0.15, 0))
                .add(Category.PROJECTILE, 6, () -> item(Material.ARROW, 12, 24))
                .add(Category.PROJECTILE, 3, () -> ItemStack.of(Material.SNOWBALL, 16))
                .add(Category.UTILITY, 7, () -> item(Material.ENDER_PEARL, 1, 2))
                .add(Category.FOOD, 6, () -> item(Material.GOLDEN_APPLE, 2, 3))
                .add(Category.FOOD, 3, () -> item(Material.COOKED_BEEF, 6, 12))
                .add(Category.POTION, 4, () -> potion(PotionType.SWIFTNESS, 2, false))
                .add(Category.POTION, 3, () -> potion(PotionType.HEALING, 2, true))
                .add(Category.POTION, 3, () -> potion(PotionType.REGENERATION, 2, false))
                .add(Category.POTION, 2, () -> potion(PotionType.FIRE_RESISTANCE, 1, false))
                .add(Category.POTION, 2, () -> potion(PotionType.POISON, 1, true))
                .add(Category.UTILITY, 4, () -> item(Material.TNT, 2, 4))
                .add(Category.UTILITY, 3, () -> ItemStack.of(Material.LAVA_BUCKET, 1))
                .add(Category.UTILITY, 3, () -> ItemStack.of(Material.FISHING_ROD, 1))
                .add(Category.UTILITY, 2, () -> ItemStack.of(Material.FLINT_AND_STEEL, 1))
                .add(Category.UTILITY, 3, () -> item(Material.EXPERIENCE_BOTTLE, 8, 16))
                .add(Category.TOOL, 3, () -> tool(Material.DIAMOND_PICKAXE, 1, 2))
                .add(Category.TOOL, 2, () -> tool(Material.DIAMOND_AXE, 1, 2))
                .add(Category.BLOCKS, 3, () -> ItemStack.of(Material.OAK_PLANKS, 32));

        // ============================== INSANE - ISLAND ==============================
        INSANE_ISLAND
                .add(Category.ARMOR, 8, () -> armor(Material.DIAMOND_HELMET, 0.6, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.DIAMOND_CHESTPLATE, 0.6, 1, 2))
                .add(Category.ARMOR, 6, () -> armor(Material.DIAMOND_LEGGINGS, 0.6, 1, 2))
                .add(Category.ARMOR, 8, () -> armor(Material.DIAMOND_BOOTS, 0.6, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.IRON_HELMET, 0.9, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.IRON_CHESTPLATE, 0.9, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.IRON_LEGGINGS, 0.9, 1, 2))
                .add(Category.ARMOR, 5, () -> armor(Material.IRON_BOOTS, 0.9, 1, 2))
                .add(Category.SWORD, 6, () -> sword(Material.DIAMOND_SWORD, 0.7, 1, 2, 0))
                .add(Category.SWORD, 8, () -> sword(Material.IRON_SWORD, 0.9, 1, 2, 0))
                .add(Category.BLOCKS, 12, () -> ItemStack.of(Material.STONE, 64))
                .add(Category.BLOCKS, 12, () -> ItemStack.of(Material.OAK_PLANKS, 64))
                .add(Category.PROJECTILE, 6, () -> ItemStack.of(Material.SNOWBALL, 16))
                .add(Category.PROJECTILE, 6, () -> ItemStack.of(Material.EGG, 16))
                .add(Category.BOW, 5, () -> bow(0.8, 1, 2, 0.1, 0))
                .add(Category.PROJECTILE, 6, () -> item(Material.ARROW, 12, 24))
                .add(Category.UTILITY, 6, () -> item(Material.ENDER_PEARL, 1, 2))
                .add(Category.FOOD, 8, () -> item(Material.GOLDEN_APPLE, 2, 3))
                .add(Category.FOOD, 5, () -> item(Material.COOKED_BEEF, 8, 16))
                .add(Category.UTILITY, 5, () -> ItemStack.of(Material.LAVA_BUCKET, 1))
                .add(Category.UTILITY, 5, () -> ItemStack.of(Material.WATER_BUCKET, 1))
                .add(Category.UTILITY, 4, () -> ItemStack.of(Material.FISHING_ROD, 1))
                .add(Category.UTILITY, 3, () -> item(Material.EXPERIENCE_BOTTLE, 8, 16))
                .add(Category.TOOL, 4, () -> tool(Material.DIAMOND_PICKAXE, 2, 3))
                .add(Category.TOOL, 3, () -> tool(Material.DIAMOND_AXE, 2, 3))
                .add(Category.POTION, 3, () -> potion(PotionType.HEALING, 2, true))
                .add(Category.POTION, 3, () -> potion(PotionType.SWIFTNESS, 2, false))
                .add(Category.POTION, 2, () -> potion(PotionType.FIRE_RESISTANCE, 1, false));

        // ============================== INSANE - MID ==============================
        INSANE_MID
                .add(Category.SWORD, 6, () -> sword(Material.DIAMOND_SWORD, 1.0, 3, 4, 0.3))
                .add(Category.SWORD, 3, () -> sword(Material.DIAMOND_SWORD, 1.0, 5, 5, 0.0))
                .add(Category.ARMOR, 5, () -> armor(Material.DIAMOND_HELMET, 1.0, 3, 4))
                .add(Category.ARMOR, 4, () -> armor(Material.DIAMOND_CHESTPLATE, 1.0, 3, 4))
                .add(Category.ARMOR, 4, () -> armor(Material.DIAMOND_LEGGINGS, 1.0, 3, 4))
                .add(Category.ARMOR, 5, () -> armor(Material.DIAMOND_BOOTS, 1.0, 3, 4))
                .add(Category.BOW, 6, () -> bow(1.0, 3, 5, 0.35, 0.3))
                .add(Category.PROJECTILE, 6, () -> item(Material.ARROW, 24, 32))
                .add(Category.UTILITY, 7, () -> item(Material.ENDER_PEARL, 2, 4))
                .add(Category.FOOD, 6, () -> item(Material.GOLDEN_APPLE, 4, 6))
                .add(Category.FOOD, 1, () -> ItemStack.of(Material.GOLDEN_APPLE, 1))
                .add(Category.POTION, 3, () -> potion(PotionType.STRENGTH, 2, false))
                .add(Category.POTION, 4, () -> potion(PotionType.HEALING, 2, true))
                .add(Category.POTION, 3, () -> potion(PotionType.REGENERATION, 2, false))
                .add(Category.POTION, 3, () -> potion(PotionType.SWIFTNESS, 2, false))
                .add(Category.POTION, 2, () -> potion(PotionType.FIRE_RESISTANCE, 1, false))
                .add(Category.POTION, 2, () -> potion(PotionType.POISON, 2, true))
                .add(Category.UTILITY, 3, () -> item(Material.TNT, 4, 8))
                .add(Category.UTILITY, 3, () -> ItemStack.of(Material.LAVA_BUCKET, 1))
                .add(Category.UTILITY, 2, () -> ItemStack.of(Material.FISHING_ROD, 1))
                .add(Category.UTILITY, 3, () -> item(Material.EXPERIENCE_BOTTLE, 16, 32))
                .add(Category.UTILITY, 2, () -> ench(ItemStack.of(Material.STICK), Enchantment.KNOCKBACK, 2))
                .add(Category.TOOL, 3, () -> tool(Material.DIAMOND_PICKAXE, 3, 4))
                .add(Category.TOOL, 2, () -> ench(ItemStack.of(Material.DIAMOND_AXE), Enchantment.SHARPNESS, rnd(2, 3)))
                .add(Category.BLOCKS, 2, () -> ItemStack.of(Material.OAK_PLANKS, 64));
    }
}
