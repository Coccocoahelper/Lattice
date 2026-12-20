package net.h2020.minestom;

import net.minestom.server.item.Material;

/**
 * Team upgrades (diamond-priced), ported from the Bukkit {@code Upgrade} enum: the same ids, names, descriptions,
 * icons, tier counts and small/big pricing (3s/4s costs more).
 */
public enum Upgrades {

    SHARPNESS("sharpness", "Sharpened Swords", Material.IRON_SWORD,
            "Your team permanently gains Sharpness I on all swords and axes!",
            new int[]{4}, new int[]{8}, new String[]{"Sharpness I"}),
    PROTECTION("protection", "Reinforced Armor", Material.IRON_CHESTPLATE,
            "Your team permanently gains Protection on all armor pieces!",
            new int[]{2, 4, 8, 16}, new int[]{5, 10, 20, 30},
            new String[]{"Protection I", "Protection II", "Protection III", "Protection IV"}),
    HASTE("haste", "Maniac Miner", Material.GOLDEN_PICKAXE,
            "All players on your team permanently gain Haste.",
            new int[]{2, 4}, new int[]{4, 6}, new String[]{"Haste I", "Haste II"}),
    FORGE("forge", "Forge", Material.FURNACE,
            "Upgrade resource spawning on your island.",
            new int[]{2, 4, 6, 8}, new int[]{4, 8, 12, 16},
            new String[]{"+50% Resources", "+100% Resources", "Spawn emeralds", "+200% Resources"}),
    HEAL_POOL("heal_pool", "Heal Pool", Material.BEACON,
            "Creates a Regeneration field around your base!",
            new int[]{1}, new int[]{3}, new String[]{"Heal Pool"}),
    CUSHIONED_BOOTS("cushioned_boots", "Cushioned Boots", Material.IRON_BOOTS,
            "Your team permanently gains Feather Falling on all boots!",
            new int[]{2, 4}, new int[]{2, 4}, new String[]{"Feather Falling I", "Feather Falling II"}),
    DRAGON_BUFF("dragon_buff", "Dragon Buff", Material.DRAGON_EGG,
            "Your team will have 2 dragons instead of 1 during deathmatch!",
            new int[]{5}, new int[]{5}, new String[]{"Dragon Buff"});

    /** The forge tier names, in order. */
    public static final String[] FORGE_NAMES = {"Iron Forge", "Golden Forge", "Emerald Forge", "Molten Forge"};

    public final String id;
    public final String displayName;
    public final Material icon;
    public final String description;
    private final int[] smallCosts, bigCosts;
    public final String[] tierNames;

    Upgrades(String id, String displayName, Material icon, String description,
             int[] smallCosts, int[] bigCosts, String[] tierNames) {
        this.id = id; this.displayName = displayName; this.icon = icon; this.description = description;
        this.smallCosts = smallCosts; this.bigCosts = bigCosts; this.tierNames = tierNames;
    }

    public int maxLevel() { return smallCosts.length; }

    /** Diamond cost of reaching {@code level} (1-based); big = 3v3v3v3 / 4v4v4v4 pricing. */
    public int cost(int level, boolean big) {
        int[] c = big ? bigCosts : smallCosts;
        return c[Math.max(0, Math.min(c.length - 1, level - 1))];
    }

    /** Name used in "X purchased Y" for the given new level. */
    public String purchaseName(int level) {
        if (this == FORGE) return FORGE_NAMES[Math.max(0, Math.min(3, level - 1))];
        if (maxLevel() == 1) return displayName;
        return displayName + " " + roman(level);
    }

    private static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V"};
        return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
    }

    public static Upgrades byId(String id) {
        for (Upgrades u : values()) if (u.id.equalsIgnoreCase(id)) return u;
        return null;
    }
}
