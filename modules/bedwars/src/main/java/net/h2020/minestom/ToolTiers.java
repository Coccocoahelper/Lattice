package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.registry.RegistryKey;

/**
 * The Bed Wars tiered tools (pickaxe and axe), ported from the Bukkit {@code ShopCatalog.PICKAXES}/{@code AXES}:
 * the same tiers, prices, materials, efficiency and sharpness values.
 */
public final class ToolTiers {

    public enum Currency { IRON, GOLD, DIAMOND, EMERALD }

    public record Tier(String name, Material material, Currency currency, int cost, int efficiency, int sharpness) { }

    public static final Tier[] PICKAXES = {
            new Tier("Wooden Pickaxe", Material.WOODEN_PICKAXE, Currency.IRON, 10, 1, 0),
            new Tier("Iron Pickaxe", Material.IRON_PICKAXE, Currency.IRON, 10, 2, 0),
            new Tier("Golden Pickaxe", Material.GOLDEN_PICKAXE, Currency.GOLD, 3, 3, 2),
            new Tier("Diamond Pickaxe", Material.DIAMOND_PICKAXE, Currency.GOLD, 6, 3, 0),
    };

    public static final Tier[] AXES = {
            new Tier("Wooden Axe", Material.WOODEN_AXE, Currency.IRON, 10, 1, 0),
            new Tier("Stone Axe", Material.STONE_AXE, Currency.IRON, 10, 1, 0),
            new Tier("Iron Axe", Material.IRON_AXE, Currency.GOLD, 3, 2, 0),
            new Tier("Diamond Axe", Material.DIAMOND_AXE, Currency.GOLD, 6, 3, 0),
    };

    private ToolTiers() { }

    /** The item for a tier, with its own efficiency and the team's Sharpened Swords tier on top. */
    public static ItemStack build(Tier tier, int sharpness) {
        ItemStack s = ItemStack.of(tier.material());
        if (tier.efficiency() > 0) s = ench(s, Enchantment.EFFICIENCY, tier.efficiency());
        int sharp = Math.max(tier.sharpness(), sharpness);
        if (sharp > 0) s = ench(s, Enchantment.SHARPNESS, sharp);
        return s;
    }

    private static ItemStack ench(ItemStack s, RegistryKey<Enchantment> e, int level) {
        EnchantmentList cur = s.get(DataComponents.ENCHANTMENTS);
        return s.with(DataComponents.ENCHANTMENTS, (cur == null ? EnchantmentList.EMPTY : cur).with(e, level));
    }
}
