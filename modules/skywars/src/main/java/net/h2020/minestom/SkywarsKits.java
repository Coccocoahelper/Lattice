package net.h2020.minestom;

import net.minestom.server.component.DataComponents;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.potion.PotionType;
import net.minestom.server.registry.RegistryKey;

import java.util.ArrayList;
import java.util.List;

/**
 * The 2020 SkyWars starter kits, ported from the Bukkit {@code Kit} enum: the same kits, the same contents per
 * normal/insane, on Minestom item stacks.
 *
 * <p>Potion amplifier levels are not applied (the base type is); everything else is the kit's own item.
 */
public enum SkywarsKits {

    DEFAULT("Default", Material.WOODEN_PICKAXE, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ItemStack.of(Material.WOODEN_PICKAXE));
            l.add(ItemStack.of(Material.WOODEN_AXE));
            l.add(ItemStack.of(Material.WOODEN_SHOVEL));
            return l;
        }
    },
    ARMORER("Armorer", Material.GOLDEN_CHESTPLATE, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ench(ItemStack.of(Material.GOLDEN_HELMET), Enchantment.PROTECTION, insane ? 2 : 0));
            l.add(ench(ItemStack.of(Material.GOLDEN_CHESTPLATE), Enchantment.PROTECTION, insane ? 2 : 1));
            l.add(ench(ItemStack.of(Material.GOLDEN_LEGGINGS), Enchantment.PROTECTION, insane ? 2 : 0));
            l.add(ench(ItemStack.of(Material.GOLDEN_BOOTS), Enchantment.PROTECTION, insane ? 2 : 0));
            return l;
        }
    },
    SCOUT("Scout", Material.DIAMOND_BOOTS, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ench(ItemStack.of(Material.CHAINMAIL_BOOTS), Enchantment.FEATHER_FALLING, insane ? 2 : 1));
            l.add(potion(PotionType.SWIFTNESS, true, insane ? 3 : 2));
            return l;
        }
    },
    KNIGHT("Knight", Material.GOLDEN_SWORD, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ench(ench(ItemStack.of(Material.GOLDEN_SWORD), Enchantment.SHARPNESS, insane ? 3 : 2),
                    Enchantment.UNBREAKING, 3));
            l.add(ench(ItemStack.of(Material.GOLDEN_HELMET), Enchantment.PROTECTION, insane ? 1 : 0));
            return l;
        }
    },
    ARCHER("Archer", Material.BOW, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ench(ItemStack.of(Material.BOW), Enchantment.POWER, insane ? 1 : 0));
            l.add(ItemStack.of(Material.ARROW, insane ? 16 : 10));
            l.add(potion(PotionType.HEALING, true, 1));
            return l;
        }
    },
    ECOLOGIST("Ecologist", Material.OAK_SAPLING, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ench(ItemStack.of(Material.IRON_AXE), Enchantment.EFFICIENCY, insane ? 2 : 1));
            l.add(ItemStack.of(Material.OAK_SAPLING, 16));
            l.add(ItemStack.of(Material.BLACK_DYE, 8));
            return l;
        }
    },
    HEALER("Healer", Material.POTION, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(potion(PotionType.HEALING, true, insane ? 3 : 2));
            l.add(potion(PotionType.REGENERATION, false, 1));
            return l;
        }
    },
    SNOWMAN("Snowman", Material.SNOWBALL, "Common") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ench(ItemStack.of(Material.DIAMOND_SHOVEL), Enchantment.EFFICIENCY, 1));
            l.add(ItemStack.of(Material.SNOWBALL, 16));
            l.add(ItemStack.of(Material.SNOW_BLOCK, insane ? 32 : 16));
            return l;
        }
    },
    PYRO("Pyro", Material.FLINT_AND_STEEL, "Rare") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ItemStack.of(Material.FLINT_AND_STEEL));
            l.add(ItemStack.of(Material.LAVA_BUCKET));
            l.add(potion(PotionType.FIRE_RESISTANCE, false, 1));
            return l;
        }
    },
    ENDERMAN("Enderman", Material.ENDER_PEARL, "Rare") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            l.add(ItemStack.of(Material.ENDER_PEARL, insane ? 2 : 1));
            l.add(ItemStack.of(Material.END_STONE, insane ? 32 : 16));
            return l;
        }
    },
    BASEBALL_PLAYER("Baseball Player", Material.WOODEN_SWORD, "Rare") {
        @Override List<ItemStack> items(boolean insane) {
            List<ItemStack> l = new ArrayList<ItemStack>();
            ItemStack bat = ItemStack.of(Material.WOODEN_SWORD).withCustomName(
                    net.kyori.adventure.text.Component.text("Baseball Bat"));
            bat = ench(ench(bat, Enchantment.KNOCKBACK, insane ? 2 : 1), Enchantment.UNBREAKING, 3);
            l.add(bat);
            l.add(ench(ItemStack.of(Material.IRON_HELMET), Enchantment.PROJECTILE_PROTECTION, 1));
            return l;
        }
    };

    public final String displayName;
    public final Material icon;
    public final String rarity;

    SkywarsKits(String displayName, Material icon, String rarity) {
        this.displayName = displayName; this.icon = icon; this.rarity = rarity;
    }

    abstract List<ItemStack> items(boolean insane);

    public List<ItemStack> contents(boolean insane) { return items(insane); }

    /** Put the kit into an inventory - a player's on cage open, or a test chest to count it. */
    public void apply(net.minestom.server.inventory.AbstractInventory inventory, boolean insane) {
        for (ItemStack s : items(insane)) inventory.addItemStack(s);
    }

    private static ItemStack ench(ItemStack stack, RegistryKey<Enchantment> enchantment, int level) {
        if (level <= 0) return stack;
        EnchantmentList current = stack.get(DataComponents.ENCHANTMENTS);
        EnchantmentList next = (current == null ? EnchantmentList.EMPTY : current).with(enchantment, level);
        return stack.with(DataComponents.ENCHANTMENTS, next);
    }

    private static ItemStack potion(PotionType type, boolean splash, int level) {
        return ItemStack.of(splash ? Material.SPLASH_POTION : Material.POTION)
                .with(DataComponents.POTION_CONTENTS, new PotionContents(type));
    }

    public static SkywarsKits byName(String s) {
        for (SkywarsKits k : values()) if (k.name().equalsIgnoreCase(s) || k.displayName.equalsIgnoreCase(s)) return k;
        return null;
    }

    /** Session kit choice per player (Bukkit SkywarsModule.selectedKit). */
    private static final java.util.Map<java.util.UUID, SkywarsKits> SELECTED =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, SkywarsKits>();

    public static SkywarsKits selected(java.util.UUID player) {
        String choice = Cosmetics.skywarsKitChoice(player);
        if (choice != null) {
            SkywarsKits shop = byName(choice);
            if (shop != null) return shop;
        }
        return SELECTED.getOrDefault(player, DEFAULT);
    }

    public static void select(java.util.UUID player, SkywarsKits kit) {
        if (player != null && kit != null) SELECTED.put(player, kit);
    }
}
