package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.component.DataComponents;
import net.minestom.server.inventory.AbstractInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.EnchantmentList;
import net.minestom.server.item.component.PotionContents;
import net.minestom.server.item.enchant.Enchantment;
import net.minestom.server.potion.CustomPotionEffect;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.potion.PotionType;
import net.minestom.server.registry.RegistryKey;
import net.minestom.server.utils.Unit;

import java.util.List;
import java.util.UUID;

/**
 * The purchase rule: pay the currency, get the item.
 *
 * <p>Kept separate from any menu so the rule can be checked without a client, and so the GUI only has to decide
 * what to show and when to call this. Counting and removing are done over the stacks directly because this
 * Minestom version has no count-by-material helper.
 *
 * <p>The delivered stacks follow Bukkit's {@code ShopCatalog.give}: team-coloured wool, hardened clay and
 * blast-proof glass, unbreakable enchanted bows and swords, the Knockback I stick, and potions carrying their
 * custom effect, name and lore.
 */
public final class Shop {

    private Shop() { }

    /** How many of a material an inventory holds. */
    public static int count(AbstractInventory inventory, Material material) {
        int n = 0;
        for (ItemStack s : inventory.getItemStacks())
            if (s != null && s.material() == material) n += s.amount();
        return n;
    }

    /**
     * Buy one purchase of an item with no team context: take its cost and hand over the goods (white team
     * colour, no Sharpness).
     */
    public static boolean buy(AbstractInventory inventory, ShopItem item) {
        return buy(inventory, item, null, 0, false);
    }

    /** Buy one purchase for a team: team-coloured blocks and the team's Sharpness on swords. */
    public static boolean buy(AbstractInventory inventory, ShopItem item, String team, int sharpness) {
        return buy(inventory, item, team, sharpness, false);
    }

    public static boolean buy(AbstractInventory inventory, ShopItem item, String team, int sharpness, boolean bigMode) {
        if (!item.isEnabled()) return false;
        Material currency = item.effectiveCurrency().material;
        int cost = item.price(bigMode);
        if (count(inventory, currency) < cost) return false;
        remove(inventory, currency, cost);
        inventory.addItemStack(deliver(item, team, sharpness));
        return true;
    }

    /** Material of a currency symbol. */
    public static Material material(ShopItem.Currency c) { return c.material; }

    public static Material material(ToolTiers.Currency c) {
        return switch (c) {
            case IRON -> Material.IRON_INGOT;
            case GOLD -> Material.GOLD_INGOT;
            case DIAMOND -> Material.DIAMOND;
            case EMERALD -> Material.EMERALD;
        };
    }

    /** "Iron", "Gold", "Diamond"/"Diamonds", "Emerald"/"Emeralds". */
    public static String currencyName(Material currency, int amount) {
        if (currency == Material.IRON_INGOT) return "Iron";
        if (currency == Material.GOLD_INGOT) return "Gold";
        if (currency == Material.DIAMOND) return amount == 1 ? "Diamond" : "Diamonds";
        return amount == 1 ? "Emerald" : "Emeralds";
    }

    /** Take {@code amount} of a material out of the inventory, stack by stack. */
    static void remove(AbstractInventory inventory, Material material, int amount) {
        ItemStack[] stacks = inventory.getItemStacks();
        for (int i = 0; i < stacks.length && amount > 0; i++) {
            ItemStack s = stacks[i];
            if (s == null || s.material() != material) continue;
            int take = Math.min(amount, s.amount());
            int left = s.amount() - take;
            inventory.setItemStack(i, left == 0 ? ItemStack.AIR : s.withAmount(left));
            amount -= take;
        }
    }

    /**
     * Buy an item from the shop in a running game: tools walk the tier ladder (replacing the old tool), armour
     * upgrades the permanent tier and is equipped, shears are permanent, swords replace the wooden sword, and
     * everything else is delivered with the team colour and the team's Sharpness.
     *
     * @return null on success, or the player-facing reason it was refused
     */
    public static String purchase(BedwarsGame game, UUID playerId, AbstractInventory inventory, ShopItem item) {
        if (game == null) {
            if (buy(inventory, item)) return null;
            return "§cYou don't have enough " + currencyName(item.currency.material, 2) + "! Need "
                    + item.cost + " more!";
        }
        if (!item.isEnabled()) return "\u00a7cThis item is disabled in the shop.";
        String team = game.teamOf(playerId);
        int sharpness = team == null ? 0 : game.upgradeLevel(team, Upgrades.SHARPNESS);
        boolean big = game.bigMode();
        Material currency = item.effectiveCurrency().material;
        if (item == ShopItem.PICKAXE || item == ShopItem.AXE) {
            boolean pick = item == ShopItem.PICKAXE;
            int curTier = game.toolTier(playerId, pick);
            ToolTiers.Tier[] ladder = pick ? ToolTiers.PICKAXES : ToolTiers.AXES;
            if (curTier >= ladder.length) return "§cYou already have this!";
            ToolTiers.Tier next = ladder[curTier];
            Material toolCurrency = material(next.currency());
            if (count(inventory, toolCurrency) < next.cost())
                return "§cYou don't have enough " + currencyName(toolCurrency, 2) + "! Need "
                        + (next.cost() - count(inventory, toolCurrency)) + " more!";
            remove(inventory, toolCurrency, next.cost());
            game.buyTool(playerId, pick);
            ToolTiers.Tier tier = game.tool(playerId, pick);
            replaceTool(inventory, ToolTiers.build(tier, sharpness), pick);
            return null;
        }
        int cost = item.price(big);
        String notEnough = "§cYou don't have enough " + currencyName(currency, 2) + "! Need "
                + Math.max(0, cost - count(inventory, currency)) + " more!";
        if (item == ShopItem.CHAINMAIL_ARMOR || item == ShopItem.IRON_ARMOR || item == ShopItem.DIAMOND_ARMOR) {
            int target = item == ShopItem.CHAINMAIL_ARMOR ? 1 : item == ShopItem.IRON_ARMOR ? 2 : 3;
            if (game.armorTier(playerId) >= target) return "§cYou already have this!";
            if (count(inventory, currency) < cost) return notEnough;
            remove(inventory, currency, cost);
            game.buyArmor(playerId);
            net.minestom.server.entity.Player p =
                    net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(playerId);
            if (p != null) BedwarsKits.applyArmor(game, team, playerId, p.getInventory());
            else if (inventory instanceof net.minestom.server.inventory.PlayerInventory pi)
                BedwarsKits.applyArmor(game, team, playerId, pi);
            return null;
        }
        if (item == ShopItem.SHEARS) {
            if (game.ownsShears(playerId)) return "§cYou already have this!";
            if (count(inventory, currency) < cost) return notEnough;
            remove(inventory, currency, cost);
            game.buyShears(playerId);
            inventory.addItemStack(deliver(item, team, sharpness));
            return null;
        }
        if (count(inventory, currency) < cost) return notEnough;
        remove(inventory, currency, cost);
        ItemStack stack = deliver(item, team, sharpness, playerId);
        if (item == ShopItem.STONE_SWORD || item == ShopItem.IRON_SWORD || item == ShopItem.DIAMOND_SWORD) {
            int woodSlot = -1;
            ItemStack[] stacks = inventory.getItemStacks();
            for (int i = 0; i < stacks.length; i++) {
                ItemStack s = stacks[i];
                if (s != null && s.material() == Material.WOODEN_SWORD) {
                    if (woodSlot < 0) woodSlot = i;
                    inventory.setItemStack(i, ItemStack.AIR);
                }
            }
            if (woodSlot >= 0) inventory.setItemStack(woodSlot, stack);
            else inventory.addItemStack(stack);
        } else {
            inventory.addItemStack(stack);
        }
        return null;
    }

    /** True when the player already owns this permanent item (armour at/above its tier, shears, maxed tool). */
    public static boolean owned(BedwarsGame game, UUID playerId, ShopItem item) {
        if (game == null) return false;
        return switch (item) {
            case CHAINMAIL_ARMOR -> game.armorTier(playerId) >= 1;
            case IRON_ARMOR -> game.armorTier(playerId) >= 2;
            case DIAMOND_ARMOR -> game.armorTier(playerId) >= 3;
            case SHEARS -> game.ownsShears(playerId);
            case PICKAXE -> game.toolTier(playerId, true) >= ToolTiers.PICKAXES.length;
            case AXE -> game.toolTier(playerId, false) >= ToolTiers.AXES.length;
            default -> false;
        };
    }

    private static void replaceTool(AbstractInventory inventory, ItemStack tool, boolean pickaxe) {
        ItemStack[] stacks = inventory.getItemStacks();
        for (int i = 0; i < stacks.length; i++) {
            ItemStack s = stacks[i];
            if (s == null) continue;
            String name = s.material().name();
            boolean matches = pickaxe ? name.endsWith("_pickaxe") : name.endsWith("_axe");
            if (matches) {
                inventory.setItemStack(i, tool);
                return;
            }
        }
        inventory.addItemStack(tool);
    }

    /** The physical stack a shop purchase hands over, matching Bukkit's {@code ShopCatalog.give}. */
    public static ItemStack deliver(ShopItem item, String team, int sharpness) {
        return deliver(item, team, sharpness, null);
    }

    /** The same, with a buyer id so wood purchases use the player's selected wood skin. */
    public static ItemStack deliver(ShopItem item, String team, int sharpness, UUID playerId) {
        if (item == ShopItem.WOOD && playerId != null)
            return ItemStack.of(Cosmetics.woodPlankMaterial(playerId), item.amount);
        return switch (item) {
            case WOOL -> ItemStack.of(TeamColors.wool(team), item.amount);
            case HARDENED_CLAY -> ItemStack.of(TeamColors.terracotta(team), item.amount);
            case BLAST_PROOF_GLASS -> ItemStack.of(TeamColors.glass(team), item.amount);
            case END_STONE, LADDER, ARROW, GOLDEN_APPLE, TNT, ENDER_PEARL, WATER_BUCKET, SPONGE ->
                    ItemStack.of(item.material, item.amount);
            case WOOD -> ItemStack.of(Material.OAK_PLANKS, item.amount);
            case OBSIDIAN -> ItemStack.of(Material.OBSIDIAN, item.amount);
            case STONE_SWORD -> sword(Material.STONE_SWORD, sharpness);
            case IRON_SWORD -> sword(Material.IRON_SWORD, sharpness);
            case DIAMOND_SWORD -> sword(Material.DIAMOND_SWORD, sharpness);
            case KNOCKBACK_STICK -> ench(ItemStack.of(Material.STICK), Enchantment.KNOCKBACK, 1);
            case SHEARS -> ItemStack.of(Material.SHEARS).with(DataComponents.UNBREAKABLE, Unit.INSTANCE);
            case BOW -> ItemStack.of(Material.BOW).with(DataComponents.UNBREAKABLE, Unit.INSTANCE);
            case POWER_BOW -> ench(ItemStack.of(Material.BOW).with(DataComponents.UNBREAKABLE, Unit.INSTANCE),
                    Enchantment.POWER, 1);
            case PUNCH_BOW -> ench(ench(ItemStack.of(Material.BOW).with(DataComponents.UNBREAKABLE, Unit.INSTANCE),
                    Enchantment.POWER, 1), Enchantment.PUNCH, 1);
            case SPEED_POTION -> potion(PotionType.SWIFTNESS, PotionEffect.SPEED, 45 * 20, 1,
                    "Speed II Potion (45 seconds)", "Speed II (0:45)");
            case JUMP_POTION -> potion(PotionType.LEAPING, PotionEffect.JUMP_BOOST, 45 * 20, 4,
                    "Jump V Potion (45 seconds)", "Jump Boost V (0:45)");
            case INVISIBILITY_POTION -> potion(PotionType.INVISIBILITY, PotionEffect.INVISIBILITY, 30 * 20, 0,
                    "Invisibility Potion (30 seconds)", "Invisibility (0:30)");
            case BEDBUG -> named(Material.SNOWBALL, "Bedbug");
            case DREAM_DEFENDER -> named(Material.IRON_GOLEM_SPAWN_EGG, "Dream Defender");
            case FIREBALL -> named(Material.FIRE_CHARGE, "Fireball");
            case BRIDGE_EGG -> named(Material.EGG, "Bridge Egg");
            case MAGIC_MILK -> named(Material.MILK_BUCKET, "Magic Milk");
            case POPUP_TOWER -> named(Material.CHEST, "Pop-up Tower");
            case PICKAXE, AXE, CHAINMAIL_ARMOR, IRON_ARMOR, DIAMOND_ARMOR ->
                    ItemStack.of(item.material, item.amount);
        };
    }

    public static ItemStack sword(Material m, int sharpness) {
        ItemStack s = ItemStack.of(m).with(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        return ench(s, Enchantment.SHARPNESS, sharpness);
    }

    private static ItemStack named(Material m, String name) {
        return ItemStack.of(m).withCustomName(Component.text(name));
    }

    private static ItemStack potion(PotionType type, PotionEffect effect, int ticks, int amp, String name,
                                   String effectLine) {
        CustomPotionEffect custom = new CustomPotionEffect(effect, amp, ticks, true, true, true);
        PotionContents contents = new PotionContents(type, null, List.of(custom), null);
        return ItemStack.of(Material.POTION)
                .with(DataComponents.POTION_CONTENTS, contents)
                .withCustomName(Component.text(name))
                .withLore(LegacyComponentSerializer.legacySection().deserialize("\u00a79" + effectLine));
    }

    private static ItemStack ench(ItemStack s, RegistryKey<Enchantment> e, int level) {
        if (level <= 0) return s;
        EnchantmentList cur = s.get(DataComponents.ENCHANTMENTS);
        return s.with(DataComponents.ENCHANTMENTS, (cur == null ? EnchantmentList.EMPTY : cur).with(e, level));
    }
}
