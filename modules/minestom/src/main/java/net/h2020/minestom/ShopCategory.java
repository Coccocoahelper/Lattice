package net.h2020.minestom;

import net.minestom.server.item.Material;

/** The 2020 item shop's top-row categories. */
public enum ShopCategory {

    QUICK_BUY("Quick Buy", Material.NETHER_STAR),
    BLOCKS("Blocks", Material.TERRACOTTA),
    MELEE("Melee", Material.GOLDEN_SWORD),
    ARMOR("Armor", Material.CHAINMAIL_BOOTS),
    TOOLS("Tools", Material.STONE_PICKAXE),
    RANGED("Ranged", Material.BOW),
    POTIONS("Potions", Material.BREWING_STAND),
    UTILITY("Utility", Material.TNT);

    public final String displayName;
    public final Material icon;

    ShopCategory(String displayName, Material icon) {
        this.displayName = displayName; this.icon = icon;
    }

    /** The categories an item can be bought from, Quick Buy excluded (it is a player's own layout). */
    public static ShopCategory[] shopping() {
        return new ShopCategory[]{BLOCKS, MELEE, ARMOR, TOOLS, RANGED, POTIONS, UTILITY};
    }
}
