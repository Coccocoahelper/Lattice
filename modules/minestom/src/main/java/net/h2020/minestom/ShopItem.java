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
    WOOL(Currency.IRON, 4, 16, Material.WHITE_WOOL),
    HARDENED_CLAY(Currency.IRON, 12, 16, Material.TERRACOTTA),
    BLAST_PROOF_GLASS(Currency.IRON, 12, 4, Material.GLASS),
    END_STONE(Currency.IRON, 24, 12, Material.END_STONE),
    LADDER(Currency.IRON, 4, 16, Material.LADDER),
    WOOD(Currency.GOLD, 4, 16, Material.OAK_PLANKS),
    OBSIDIAN(Currency.EMERALD, 4, 4, Material.OBSIDIAN),

    // Melee
    STONE_SWORD(Currency.IRON, 10, 1, Material.STONE_SWORD),
    IRON_SWORD(Currency.GOLD, 7, 1, Material.IRON_SWORD),
    DIAMOND_SWORD(Currency.EMERALD, 4, 1, Material.DIAMOND_SWORD),
    KNOCKBACK_STICK(Currency.GOLD, 5, 1, Material.STICK),

    // Armour (permanent)
    CHAINMAIL_ARMOR(Currency.IRON, 40, 1, Material.CHAINMAIL_LEGGINGS),
    IRON_ARMOR(Currency.GOLD, 12, 1, Material.IRON_LEGGINGS),
    DIAMOND_ARMOR(Currency.EMERALD, 6, 1, Material.DIAMOND_LEGGINGS),

    // Tools (tiered)
    SHEARS(Currency.IRON, 20, 1, Material.SHEARS),
    PICKAXE(Currency.IRON, 10, 1, Material.WOODEN_PICKAXE),
    AXE(Currency.IRON, 10, 1, Material.WOODEN_AXE),

    // Ranged
    ARROW(Currency.GOLD, 2, 8, Material.ARROW),
    BOW(Currency.GOLD, 12, 1, Material.BOW),
    POWER_BOW(Currency.GOLD, 24, 1, Material.BOW),
    PUNCH_BOW(Currency.EMERALD, 6, 1, Material.BOW),

    // Potions
    SPEED_POTION(Currency.EMERALD, 1, 1, Material.POTION),
    JUMP_POTION(Currency.EMERALD, 1, 1, Material.POTION),
    INVISIBILITY_POTION(Currency.EMERALD, 2, 1, Material.POTION),

    // Utility
    GOLDEN_APPLE(Currency.GOLD, 3, 1, Material.GOLDEN_APPLE),
    BEDBUG(Currency.IRON, 40, 1, Material.SNOWBALL),
    DREAM_DEFENDER(Currency.IRON, 120, 1, Material.SNOWBALL),
    FIREBALL(Currency.IRON, 40, 1, Material.FIRE_CHARGE),
    TNT(Currency.GOLD, 4, 1, Material.TNT),
    ENDER_PEARL(Currency.EMERALD, 4, 1, Material.ENDER_PEARL),
    WATER_BUCKET(Currency.GOLD, 3, 1, Material.WATER_BUCKET),
    BRIDGE_EGG(Currency.EMERALD, 2, 1, Material.EGG),
    MAGIC_MILK(Currency.GOLD, 4, 1, Material.MILK_BUCKET),
    SPONGE(Currency.GOLD, 3, 4, Material.SPONGE),
    POPUP_TOWER(Currency.IRON, 24, 1, Material.CHEST);

    public enum Currency {
        IRON(Material.IRON_INGOT), GOLD(Material.GOLD_INGOT), DIAMOND(Material.DIAMOND), EMERALD(Material.EMERALD);

        public final Material material;
        Currency(Material material) { this.material = material; }
    }

    public final Currency currency;
    /** Cost in that currency for one purchase. */
    public final int cost;
    /** Items handed over per purchase. */
    public final int amount;
    public final Material material;

    ShopItem(Currency currency, int cost, int amount, Material material) {
        this.currency = currency;
        this.cost = cost;
        this.amount = amount;
        this.material = material;
    }
}
