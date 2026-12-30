package net.h2020.minestom;

import net.minestom.server.item.Material;

/**
 * The Bed Wars item shop catalogue, ported from the Bukkit {@code BedwarsShopItem} enum and {@code ShopCatalog}
 * (names, descriptions, prices and amounts).
 *
 * <p>Prices and amounts are the 2020 shop's and are copied across unchanged; only the item itself changes, from a
 * legacy Bukkit Material to a modern Minestom one. That is the whole of the translation - the numbers are data.
 */
public enum ShopItem {

    // Blocks
    WOOL(Currency.IRON, 4, 16, Material.WHITE_WOOL, ShopCategory.BLOCKS, "Wool",
            "Great for bridging across islands. Turns into your team's color."),
    HARDENED_CLAY(Currency.IRON, 12, 16, Material.TERRACOTTA, ShopCategory.BLOCKS, "Hardened Clay",
            "Basic block to defend your bed."),
    BLAST_PROOF_GLASS(Currency.IRON, 12, 4, Material.GLASS, ShopCategory.BLOCKS, "Blast-Proof Glass",
            "Immune to explosions."),
    END_STONE(Currency.IRON, 24, 12, Material.END_STONE, ShopCategory.BLOCKS, "End Stone",
            "Solid block to defend your bed."),
    LADDER(Currency.IRON, 4, 16, Material.LADDER, ShopCategory.BLOCKS, "Ladder",
            "Useful to save cats stuck in trees."),
    WOOD(Currency.GOLD, 4, 16, Material.OAK_PLANKS, ShopCategory.BLOCKS, "Oak Wood Planks",
            "Good block to defend your bed. Strong against pickaxes."),
    OBSIDIAN(Currency.EMERALD, 4, 4, Material.OBSIDIAN, ShopCategory.BLOCKS, "Obsidian",
            "Extreme protection for your bed."),

    // Melee
    STONE_SWORD(Currency.IRON, 10, 1, Material.STONE_SWORD, ShopCategory.MELEE, "Stone Sword", ""),
    IRON_SWORD(Currency.GOLD, 7, 1, Material.IRON_SWORD, ShopCategory.MELEE, "Iron Sword", ""),
    DIAMOND_SWORD(Currency.EMERALD, 4, 1, Material.DIAMOND_SWORD, ShopCategory.MELEE, "Diamond Sword", ""),
    KNOCKBACK_STICK(Currency.GOLD, 5, 1, Material.STICK, ShopCategory.MELEE, "Stick (Knockback I)", ""),

    // Armour (permanent)
    CHAINMAIL_ARMOR(Currency.IRON, 40, 1, Material.CHAINMAIL_BOOTS, ShopCategory.ARMOR,
            "Permanent Chainmail Armor", "Chainmail leggings and boots which you will always spawn with."),
    IRON_ARMOR(Currency.GOLD, 12, 1, Material.IRON_BOOTS, ShopCategory.ARMOR,
            "Permanent Iron Armor", "Iron leggings and boots which you will always spawn with."),
    DIAMOND_ARMOR(Currency.EMERALD, 6, 1, Material.DIAMOND_BOOTS, ShopCategory.ARMOR,
            "Permanent Diamond Armor", "Diamond leggings and boots which you will always spawn with."),

    // Tools (tiered)
    SHEARS(Currency.IRON, 20, 1, Material.SHEARS, ShopCategory.TOOLS, "Permanent Shears",
            "Great to get rid of wool. You will always spawn with these shears."),
    PICKAXE(Currency.IRON, 10, 1, Material.WOODEN_PICKAXE, ShopCategory.TOOLS, "Pickaxe", ""),
    AXE(Currency.IRON, 10, 1, Material.WOODEN_AXE, ShopCategory.TOOLS, "Axe", ""),

    // Ranged
    ARROW(Currency.GOLD, 2, 8, Material.ARROW, ShopCategory.RANGED, "Arrow", ""),
    BOW(Currency.GOLD, 12, 1, Material.BOW, ShopCategory.RANGED, "Bow", ""),
    POWER_BOW(Currency.GOLD, 24, 1, Material.BOW, ShopCategory.RANGED, "Bow (Power I)", ""),
    PUNCH_BOW(Currency.EMERALD, 6, 1, Material.BOW, ShopCategory.RANGED, "Bow (Power I, Punch I)", ""),

    // Potions
    SPEED_POTION(Currency.EMERALD, 1, 1, Material.POTION, ShopCategory.POTIONS,
            "Speed II Potion (45 seconds)", "Speed II (0:45)"),
    JUMP_POTION(Currency.EMERALD, 1, 1, Material.POTION, ShopCategory.POTIONS,
            "Jump V Potion (45 seconds)", "Jump Boost V (0:45)"),
    INVISIBILITY_POTION(Currency.EMERALD, 2, 1, Material.POTION, ShopCategory.POTIONS,
            "Invisibility Potion (30 seconds)", "Complete Invisibility (0:30)"),

    // Utility
    GOLDEN_APPLE(Currency.GOLD, 3, 1, Material.GOLDEN_APPLE, ShopCategory.UTILITY, "Golden Apple",
            "Well-rounded healing."),
    BEDBUG(Currency.IRON, 40, 1, Material.SNOWBALL, ShopCategory.UTILITY, "Bedbug",
            "Spawns silverfish where the snowball lands to distract your enemies. Lasts 15 seconds."),
    DREAM_DEFENDER(Currency.IRON, 120, 1, Material.IRON_GOLEM_SPAWN_EGG, ShopCategory.UTILITY,
            "Dream Defender", "Iron Golem to help defend your base. Lasts 4 minutes."),
    FIREBALL(Currency.IRON, 40, 1, Material.FIRE_CHARGE, ShopCategory.UTILITY, "Fireball",
            "Right-click to launch! Great to knock back enemies walking on thin bridges."),
    TNT(Currency.GOLD, 4, 1, Material.TNT, ShopCategory.UTILITY, "TNT",
            "Instantly ignites, appropriate to explode things!"),
    ENDER_PEARL(Currency.EMERALD, 4, 1, Material.ENDER_PEARL, ShopCategory.UTILITY, "Ender Pearl",
            "The quickest way to invade enemy bases."),
    WATER_BUCKET(Currency.GOLD, 3, 1, Material.WATER_BUCKET, ShopCategory.UTILITY, "Water Bucket",
            "Great to slow down approaching enemies. Can also protect against TNT."),
    BRIDGE_EGG(Currency.EMERALD, 2, 1, Material.EGG, ShopCategory.UTILITY, "Bridge Egg",
            "This egg creates a bridge in its trail after being thrown."),
    MAGIC_MILK(Currency.GOLD, 4, 1, Material.MILK_BUCKET, ShopCategory.UTILITY, "Magic Milk",
            "Avoid triggering traps for 30 seconds after consuming."),
    SPONGE(Currency.GOLD, 3, 4, Material.SPONGE, ShopCategory.UTILITY, "Sponge",
            "Great tool for soaking up water."),
    POPUP_TOWER(Currency.IRON, 24, 1, Material.CHEST, ShopCategory.UTILITY, "Pop-up Tower",
            "A tower in a box: 3x3 walls, a ladder shaft and a roofed firing step.");

    public enum Currency {
        IRON(Material.IRON_INGOT), GOLD(Material.GOLD_INGOT), DIAMOND(Material.DIAMOND), EMERALD(Material.EMERALD);

        public final Material material;
        Currency(Material material) { this.material = material; }
    }

    public final Currency currency;
    /** The shop category this item is bought from. */
    public final ShopCategory category;
    /** Cost in that currency for one purchase (Solo/Doubles pricing). */
    public final int cost;
    /** Items handed over per purchase. */
    public final int amount;
    public final Material material;
    /** Catalogue name shown in the shop ("Permanent Shears", "Bow (Power I)"). */
    public final String displayName;
    /** Catalogue description (empty for gear with no tooltip text). */
    public final String description;

    ShopItem(Currency currency, int cost, int amount, Material material, ShopCategory category,
             String displayName, String description) {
        this.currency = currency;
        this.cost = cost;
        this.amount = amount;
        this.material = material;
        this.category = category;
        this.displayName = displayName;
        this.description = description;
    }

    // shops/bedwars.yml overrides (reloadable): a price wins over the code table, enabled=false hides the item.
    private static final java.util.Map<ShopItem, Integer> COST_OVERRIDE =
            new java.util.EnumMap<ShopItem, Integer>(ShopItem.class);
    private static final java.util.Map<ShopItem, Currency> CURRENCY_OVERRIDE =
            new java.util.EnumMap<ShopItem, Currency>(ShopItem.class);
    private static final java.util.Set<ShopItem> DISABLED =
            java.util.EnumSet.noneOf(ShopItem.class);

    /** What shops/bedwars.yml shows a player; what is handed over does not change. Null keeps the code table's. */
    record Look(String name, String description, Material icon, ShopCategory category) { }

    private static final java.util.Map<ShopItem, Look> LOOK = new java.util.EnumMap<ShopItem, Look>(ShopItem.class);

    static void setLook(ShopItem item, Look look) { LOOK.put(item, look); }

    public String shownName() { Look l = LOOK.get(this); return l == null || l.name == null ? displayName : l.name; }

    public String shownDescription() {
        Look l = LOOK.get(this);
        return l == null || l.description == null ? description : l.description;
    }

    public ShopCategory shownCategory() {
        Look l = LOOK.get(this);
        return l == null || l.category == null ? category : l.category;
    }

    /** The icon from shops/bedwars.yml, or null. */
    public Material iconOverride() { Look l = LOOK.get(this); return l == null ? null : l.icon; }

    public static void resetOverrides() {
        LOOK.clear();
        COST_OVERRIDE.clear();
        CURRENCY_OVERRIDE.clear();
        DISABLED.clear();
    }

    public static void overridePrice(ShopItem item, Currency currency, int price) {
        if (item == null) return;
        if (currency != null) CURRENCY_OVERRIDE.put(item, currency);
        if (price > 0) COST_OVERRIDE.put(item, price);
    }

    public static void setEnabled(ShopItem item, boolean enabled) {
        if (item == null) return;
        if (enabled) DISABLED.remove(item); else DISABLED.add(item);
    }

    public boolean isEnabled() { return !DISABLED.contains(this); }

    public Currency effectiveCurrency() { return CURRENCY_OVERRIDE.getOrDefault(this, currency); }

    /** Price for the mode: 3s/4s has its own prices for the items the 2020 shop marks up/down. */
    public int price(boolean bigMode) {
        Integer over = COST_OVERRIDE.get(this);
        if (over != null) return over;
        if (bigMode) {
            switch (this) {
                case TNT: return 8;
                case WATER_BUCKET: return 6;
                case SPONGE: return 6;
                case BRIDGE_EGG: return 1;
                case DIAMOND_SWORD: return 3;
                default: break;
            }
        }
        return cost;
    }
}
