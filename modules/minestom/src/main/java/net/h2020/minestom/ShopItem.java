package net.h2020.minestom;

import net.minestom.server.item.Material;

/**
 * The Bed Wars item shop catalogue, ported from the Bukkit {@code BedwarsShopItem} enum.
 *
 * <p>Prices and amounts are the 2020 shop's and are copied across unchanged; only the item itself changes, from a
 * legacy Bukkit Material to a modern Minestom one. That is the whole of the translation - the numbers are data.
 */
public enum ShopItem {

    // Blocks
    WOOL(Currency.IRON, 4, 16, Material.WHITE_WOOL, ShopCategory.BLOCKS),
    HARDENED_CLAY(Currency.IRON, 12, 16, Material.TERRACOTTA, ShopCategory.BLOCKS),
    BLAST_PROOF_GLASS(Currency.IRON, 12, 4, Material.GLASS, ShopCategory.BLOCKS),
    END_STONE(Currency.IRON, 24, 12, Material.END_STONE, ShopCategory.BLOCKS),
    LADDER(Currency.IRON, 4, 16, Material.LADDER, ShopCategory.BLOCKS),
    WOOD(Currency.GOLD, 4, 16, Material.OAK_PLANKS, ShopCategory.BLOCKS),
    OBSIDIAN(Currency.EMERALD, 4, 4, Material.OBSIDIAN, ShopCategory.BLOCKS),

    // Melee
    STONE_SWORD(Currency.IRON, 10, 1, Material.STONE_SWORD, ShopCategory.MELEE),
    IRON_SWORD(Currency.GOLD, 7, 1, Material.IRON_SWORD, ShopCategory.MELEE),
    DIAMOND_SWORD(Currency.EMERALD, 4, 1, Material.DIAMOND_SWORD, ShopCategory.MELEE),
    KNOCKBACK_STICK(Currency.GOLD, 5, 1, Material.STICK, ShopCategory.MELEE),

    // Armour (permanent)
    CHAINMAIL_ARMOR(Currency.IRON, 40, 1, Material.CHAINMAIL_LEGGINGS, ShopCategory.ARMOR),
    IRON_ARMOR(Currency.GOLD, 12, 1, Material.IRON_LEGGINGS, ShopCategory.ARMOR),
    DIAMOND_ARMOR(Currency.EMERALD, 6, 1, Material.DIAMOND_LEGGINGS, ShopCategory.ARMOR),

    // Tools (tiered)
    SHEARS(Currency.IRON, 20, 1, Material.SHEARS, ShopCategory.TOOLS),
    PICKAXE(Currency.IRON, 10, 1, Material.WOODEN_PICKAXE, ShopCategory.TOOLS),
    AXE(Currency.IRON, 10, 1, Material.WOODEN_AXE, ShopCategory.TOOLS),

    // Ranged
    ARROW(Currency.GOLD, 2, 8, Material.ARROW, ShopCategory.RANGED),
    BOW(Currency.GOLD, 12, 1, Material.BOW, ShopCategory.RANGED),
    POWER_BOW(Currency.GOLD, 24, 1, Material.BOW, ShopCategory.RANGED),
    PUNCH_BOW(Currency.EMERALD, 6, 1, Material.BOW, ShopCategory.RANGED),

    // Potions
    SPEED_POTION(Currency.EMERALD, 1, 1, Material.POTION, ShopCategory.POTIONS),
    JUMP_POTION(Currency.EMERALD, 1, 1, Material.POTION, ShopCategory.POTIONS),
    INVISIBILITY_POTION(Currency.EMERALD, 2, 1, Material.POTION, ShopCategory.POTIONS),

    // Utility
    GOLDEN_APPLE(Currency.GOLD, 3, 1, Material.GOLDEN_APPLE, ShopCategory.UTILITY),
    BEDBUG(Currency.IRON, 40, 1, Material.SNOWBALL, ShopCategory.UTILITY),
    DREAM_DEFENDER(Currency.IRON, 120, 1, Material.IRON_GOLEM_SPAWN_EGG, ShopCategory.UTILITY),
    FIREBALL(Currency.IRON, 40, 1, Material.FIRE_CHARGE, ShopCategory.UTILITY),
    TNT(Currency.GOLD, 4, 1, Material.TNT, ShopCategory.UTILITY),
    ENDER_PEARL(Currency.EMERALD, 4, 1, Material.ENDER_PEARL, ShopCategory.UTILITY),
    WATER_BUCKET(Currency.GOLD, 3, 1, Material.WATER_BUCKET, ShopCategory.UTILITY),
    BRIDGE_EGG(Currency.EMERALD, 2, 1, Material.EGG, ShopCategory.UTILITY),
    MAGIC_MILK(Currency.GOLD, 4, 1, Material.MILK_BUCKET, ShopCategory.UTILITY),
    SPONGE(Currency.GOLD, 3, 4, Material.SPONGE, ShopCategory.UTILITY),
    POPUP_TOWER(Currency.IRON, 24, 1, Material.CHEST, ShopCategory.UTILITY);

    public enum Currency {
        IRON(Material.IRON_INGOT), GOLD(Material.GOLD_INGOT), DIAMOND(Material.DIAMOND), EMERALD(Material.EMERALD);

        public final Material material;
        Currency(Material material) { this.material = material; }
    }

    public final Currency currency;
    /** The shop category this item is bought from. */
    public final ShopCategory category;
    /** Cost in that currency for one purchase. */
    public final int cost;
    /** Items handed over per purchase. */
    public final int amount;
    public final Material material;

    ShopItem(Currency currency, int cost, int amount, Material material, ShopCategory category) {
        this.currency = currency;
        this.cost = cost;
        this.amount = amount;
        this.material = material;
        this.category = category;
    }
}
