package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.inventory.AbstractInventory;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.inventory.click.ClickType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The Bed Wars item shop as the Bukkit 2020 layout: a top row of the eight category tabs (Quick Buy first), a
 * separator bar with the selected tab highlighted, and the 21 item slots (19..25, 28..34, 37..43) as in
 * {@code ItemShop}. Quick Buy is the player's own 21-slot layout, persisted under the profile namespace
 * {@code bedwars.quickbuy}; shift-clicking an item on a category page opens the "Adding to Quick Buy..." picker and
 * shift-clicking a Quick Buy slot clears it.
 */
public final class ShopMenu {

    /** The 21 item slots of every shop page (same as Bukkit's ItemShop.SLOTS). */
    public static final int[] SLOTS = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
    public static final String QUICK_BUY_KEY = "bedwars.quickbuy";

    /** One open page: its inventory, the items in it and the category buttons in it. */
    public static final class Page {
        public final Inventory inventory;
        public final ShopCategory category;
        public final boolean addPage;
        public final ShopItem addItem;
        public final Map<Integer, ShopItem> items = new LinkedHashMap<Integer, ShopItem>();
        public final Map<Integer, ShopCategory> categories = new LinkedHashMap<Integer, ShopCategory>();
        /** Quick Buy slot -> layout index. */
        public final Map<Integer, Integer> quickIndex = new LinkedHashMap<Integer, Integer>();
        /** Add-to-Quick-Buy slot -> layout index. */
        public final Map<Integer, Integer> addIndex = new LinkedHashMap<Integer, Integer>();
        public final Map<Integer, ItemStack> display = new LinkedHashMap<Integer, ItemStack>();

        Page(Inventory inventory, ShopCategory category, boolean addPage, ShopItem addItem) {
            this.inventory = inventory;
            this.category = category;
            this.addPage = addPage;
            this.addItem = addItem;
        }
    }

    private static final Map<Inventory, Page> PAGES = new LinkedHashMap<Inventory, Page>();
    private static final Map<UUID, ShopItem[]> QUICK_BUY = new ConcurrentHashMap<UUID, ShopItem[]>();

    private ShopMenu() { }

    // ---------------------------------------------------------------- quick buy layouts

    /** The default 2020 Quick Buy layout (21 slots, null = empty slot), copied from Bukkit ShopCatalog. */
    public static ShopItem[] defaultQuickBuy() {
        return new ShopItem[]{
                ShopItem.WOOL, ShopItem.STONE_SWORD, ShopItem.CHAINMAIL_ARMOR, ShopItem.PICKAXE,
                ShopItem.BOW, ShopItem.SPEED_POTION, ShopItem.TNT,
                ShopItem.WOOD, ShopItem.IRON_SWORD, ShopItem.IRON_ARMOR, ShopItem.SHEARS,
                ShopItem.ARROW, ShopItem.JUMP_POTION, ShopItem.WATER_BUCKET,
                ShopItem.HARDENED_CLAY, ShopItem.GOLDEN_APPLE, ShopItem.FIREBALL,
                ShopItem.ENDER_PEARL, ShopItem.AXE, ShopItem.INVISIBILITY_POTION, null};
    }

    /** A player's Quick Buy layout: the persisted one when present, else the stock layout. */
    public static ShopItem[] quickBuy(UUID id) {
        ShopItem[] cached = id == null ? null : QUICK_BUY.get(id);
        if (cached != null) return cached;
        ShopItem[] saved = id == null ? null : fromStored(Profiles.playerData(id, QUICK_BUY_KEY));
        ShopItem[] out = saved != null ? saved : defaultQuickBuy();
        if (id != null) QUICK_BUY.put(id, out);
        return out;
    }

    /** Persist a player's current layout under their profile namespace. */
    public static void saveQuickBuy(UUID id) {
        if (id == null) return;
        ShopItem[] qb = QUICK_BUY.get(id);
        if (qb == null) return;
        Profiles.setPlayerData(id, QUICK_BUY_KEY, toStored(qb));
    }

    public static String toStored(ShopItem[] qb) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < qb.length; i++) {
            if (i > 0) sb.append(',');
            if (qb[i] != null) sb.append(qb[i].name());
        }
        return sb.toString();
    }

    public static ShopItem[] fromStored(String stored) {
        if (stored == null || stored.trim().isEmpty()) return null;
        String[] parts = stored.split(",", -1);
        ShopItem[] out = new ShopItem[Math.max(parts.length, 21)];
        boolean any = false;
        for (int i = 0; i < parts.length; i++) {
            ShopItem item = parseItem(parts[i]);
            out[i] = item;
            if (item != null) any = true;
        }
        return any ? out : null;
    }

    public static ShopItem parseItem(String name) {
        if (name == null || name.trim().isEmpty()) return null;
        try {
            return ShopItem.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The layout as enum names (null for an empty slot), like Bukkit's BedwarsTools.quickBuyLayout. */
    public static List<String> layoutNames(UUID id) {
        List<String> out = new ArrayList<String>();
        for (ShopItem i : quickBuy(id)) out.add(i == null ? null : i.name());
        return out;
    }

    /** Replace a player's layout from enum names; returns null on success or an error message. */
    public static String setLayoutNames(UUID id, List<String> names) {
        if (names == null) return "no layout given";
        ShopItem[] layout = new ShopItem[Math.max(names.size(), 21)];
        List<String> unknown = new ArrayList<String>();
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            if (n == null || n.trim().isEmpty()) continue;
            ShopItem item = parseItem(n);
            if (item == null) unknown.add(n);
            else layout[i] = item;
        }
        if (!unknown.isEmpty()) return "unknown shop item(s): " + String.join(", ", unknown);
        QUICK_BUY.put(id, layout);
        saveQuickBuy(id);
        return null;
    }

    // ---------------------------------------------------------------- pages

    /** The Quick Buy page for a player: category tabs, the separator bar and their 21-slot layout. */
    public static Inventory home(Player p) {
        return page(p == null ? null : p.getUuid(), ShopCategory.QUICK_BUY);
    }

    /** The Quick Buy page for a known player id (headless tests and the bot adapter). */
    public static Inventory home(UUID id) {
        return page(id, ShopCategory.QUICK_BUY);
    }

    /** The stock Quick Buy page (no player cache), used by the bot container adapter and tests. */
    public static Inventory home() {
        return page(null, ShopCategory.QUICK_BUY);
    }

    /** A category page for a player (with the 6-row Bukkit layout). */
    public static Inventory category(Player p, ShopCategory cat) {
        return page(p == null ? null : p.getUuid(), cat);
    }

    /** A category page for the stock layout (no player cache). */
    public static Inventory category(ShopCategory cat) {
        return page(null, cat);
    }

    /** The "Adding to Quick Buy..." slot picker. */
    public static Inventory addQuickBuy(Player p, ShopItem item) {
        return addQuickBuy(p == null ? null : p.getUuid(), item);
    }

    public static Inventory addQuickBuy(UUID id, ShopItem item) {
        Inventory inv = new Inventory(InventoryType.CHEST_6_ROW, Component.text("Adding to Quick Buy...", NamedTextColor.DARK_GRAY));
        Page page = new Page(inv, null, true, item);
        ItemStack icon = icon(id, item, false);
        inv.setItemStack(4, icon);
        page.display.put(4, icon);
        ShopItem[] qb = quickBuy(id);
        for (int i = 0; i < SLOTS.length; i++) {
            int slot = SLOTS[i];
            ShopItem cur = i < qb.length ? qb[i] : null;
            ItemStack shown;
            if (cur == null) {
                shown = ItemStack.of(Material.RED_STAINED_GLASS_PANE)
                        .withCustomName(Component.text("\u00a7cEmpty slot!"))
                        .withLore(Component.text("\u00a7eClick to set!"));
            } else {
                shown = icon(id, cur, true).withLore(Component.text("\u00a7eClick to replace!"));
            }
            inv.setItemStack(slot, shown);
            page.display.put(slot, shown);
            page.addIndex.put(slot, i);
        }
        PAGES.put(inv, page);
        return inv;
    }

    private static Inventory page(UUID id, ShopCategory cat) {
        Inventory inv = new Inventory(InventoryType.CHEST_6_ROW, Component.text(
                cat == ShopCategory.QUICK_BUY ? "Quick Buy" : cat.displayName, NamedTextColor.DARK_GRAY));
        Page page = new Page(inv, cat, false, null);
        // category tabs: slots 0..7 in enum order (Quick Buy, Blocks, Melee, Armor, Tools, Ranged, Potions, Utility)
        for (ShopCategory c : ShopCategory.values()) {
            ItemStack icon = ItemStack.of(c.icon)
                    .withCustomName(Component.text(c.displayName, NamedTextColor.GREEN))
                    .withLore(Component.text("Click to view!", NamedTextColor.YELLOW));
            inv.setItemStack(c.ordinal(), icon);
            page.display.put(c.ordinal(), icon);
            page.categories.put(c.ordinal(), c);
        }
        // separator bar: slots 9..17, selected tab highlighted with lime glass (Bukkit pane data 13)
        for (int i = 0; i < 9; i++) {
            boolean sel = i == cat.ordinal();
            ItemStack pane = ItemStack.of(sel ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE)
                    .withCustomName(Component.text("\u00a78\u2b06 \u00a77Categories"))
                    .withLore(Component.text("\u00a78\u2b07 \u00a77Items"));
            inv.setItemStack(9 + i, pane);
            page.display.put(9 + i, pane);
        }
        if (cat == ShopCategory.QUICK_BUY) {
            ShopItem[] qb = quickBuy(id);
            for (int i = 0; i < SLOTS.length; i++) {
                int slot = SLOTS[i];
                ShopItem item = i < qb.length ? qb[i] : null;
                ItemStack shown;
                if (item == null) {
                    shown = ItemStack.of(Material.RED_STAINED_GLASS_PANE)
                            .withCustomName(Component.text("\u00a7cEmpty slot!"))
                            .withLore(Component.text("\u00a77This is a Quick Buy Slot!"),
                                    Component.text("\u00a7bSneak Click \u00a77any item in"),
                                    Component.text("\u00a77the shop to add it here."));
                } else {
                    shown = icon(id, item, true);
                    page.items.put(slot, item);
                    page.quickIndex.put(slot, i);
                }
                inv.setItemStack(slot, shown);
                page.display.put(slot, shown);
            }
        } else {
            int i = 0;
            for (ShopItem item : ShopItem.values()) {
                if (item.category != cat || !item.isEnabled() || i >= SLOTS.length) continue;
                int slot = SLOTS[i++];
                ItemStack shown = icon(id, item, false);
                inv.setItemStack(slot, shown);
                page.display.put(slot, shown);
                page.items.put(slot, item);
            }
        }
        PAGES.put(inv, page);
        return inv;
    }

    private static ItemStack icon(ShopItem item, boolean quickBuyPage) {
        return icon(item, quickBuyPage, false);
    }

    private static ItemStack icon(ShopItem item, boolean quickBuyPage, boolean bigMode) {
        return buildIcon(null, null, item, quickBuyPage, bigMode);
    }

    /** The Bukkit shop icon for a viewer: tiered tools show the next tier, permanent items show owned/maxed. */
    private static ItemStack icon(UUID playerId, ShopItem item, boolean quickBuyPage) {
        net.minestom.server.entity.Player online = playerId == null ? null
                : net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(playerId);
        BedwarsGame game = online == null || online.getInstance() == null ? null
                : (Games.gameAtInstance(online.getInstance()) instanceof BedwarsGame g ? g : null);
        return buildIcon(game, online, item, quickBuyPage, game != null && game.bigMode());
    }

    private static ItemStack buildIcon(BedwarsGame game, net.minestom.server.entity.Player online, ShopItem item,
                                       boolean quickBuyPage, boolean bigMode) {
        Material material = item.material;
        String name = item.shownName();
        ShopItem.Currency currency = item.effectiveCurrency();
        int cost = item.price(bigMode);
        boolean tiered = item == ShopItem.PICKAXE || item == ShopItem.AXE;
        int tierShown = 0;
        boolean owned;
        if (tiered) {
            boolean pick = item == ShopItem.PICKAXE;
            int cur = game == null ? 0 : game.toolTier(online == null ? null : online.getUuid(), pick);
            ToolTiers.Tier[] arr = pick ? ToolTiers.PICKAXES : ToolTiers.AXES;
            ToolTiers.Tier t = arr[Math.min(cur, arr.length - 1)];
            tierShown = Math.min(cur + 1, arr.length);
            material = t.material();
            name = t.name();
            cost = t.cost();
            currency = switch (t.currency()) {
                case IRON -> ShopItem.Currency.IRON;
                case GOLD -> ShopItem.Currency.GOLD;
                case DIAMOND -> ShopItem.Currency.DIAMOND;
                case EMERALD -> ShopItem.Currency.EMERALD;
            };
            owned = cur >= arr.length;
        } else if (item == ShopItem.CHAINMAIL_ARMOR || item == ShopItem.IRON_ARMOR || item == ShopItem.DIAMOND_ARMOR) {
            material = item == ShopItem.CHAINMAIL_ARMOR ? Material.CHAINMAIL_BOOTS
                    : item == ShopItem.IRON_ARMOR ? Material.IRON_BOOTS : Material.DIAMOND_BOOTS;
            owned = game != null && online != null && Shop.owned(game, online.getUuid(), item);
        } else {
            owned = game != null && online != null && Shop.owned(game, online.getUuid(), item);
        }
        boolean afford = !owned && (online == null || Shop.count(online.getInventory(), currency.material) >= cost);
        String costColor = switch (currency) {
            case IRON -> "\u00a7f";
            case GOLD -> "\u00a76";
            case DIAMOND -> "\u00a7b";
            default -> "\u00a72";
        };
        String costText = costColor + cost + " " + Shop.currencyName(currency.material, cost);
        List<Component> lore = new ArrayList<Component>();
        lore.add(Component.text("\u00a77Cost: " + costText));
        if (tiered) lore.add(Component.text("\u00a77Tier: \u00a7e" + roman(tierShown)));
        lore.add(Component.text(""));
        if (tiered) {
            lore.add(Component.text("\u00a77This is an upgradable item."));
            lore.add(Component.text("\u00a77It will lose 1 tier upon"));
            lore.add(Component.text("\u00a77death!"));
            lore.add(Component.text(""));
            lore.add(Component.text("\u00a77You will permanently"));
            lore.add(Component.text("\u00a77respawn with at least the"));
            lore.add(Component.text("\u00a77lowest tier."));
            lore.add(Component.text(""));
        } else if (!item.shownDescription().isEmpty()) {
            lore.add(Component.text("\u00a77" + item.shownDescription()));
            lore.add(Component.text(""));
        }
        lore.add(Component.text(quickBuyPage ? "\u00a7bSneak Click to remove from Quick Buy"
                : "\u00a7bSneak Click to add to Quick Buy"));
        if (owned) lore.add(Component.text(tiered ? "\u00a7aMAXED!" : "\u00a7aUNLOCKED"));
        else if (afford) lore.add(Component.text("\u00a7eClick to purchase!"));
        else lore.add(Component.text("\u00a7cYou don't have enough " + Shop.currencyName(currency.material, 2) + "!"));
        if (item.iconOverride() != null) material = item.iconOverride();
        return ItemStack.of(material, Math.max(1, item.amount))
                .withCustomName(Component.text(((owned || afford) ? "\u00a7a" : "\u00a7c") + name))
                .withLore(lore);
    }

    private static String roman(int n) {
        return n <= 1 ? "I" : n == 2 ? "II" : n == 3 ? "III" : n == 4 ? "IV" : String.valueOf(n);
    }

    public static Page pageOf(Inventory inv) { return PAGES.get(inv); }

    /** Put the display stack back so a click cannot take it out of the menu. */
    public static void restore(Page page, int slot) {
        ItemStack s = page.display.get(slot);
        if (s != null) page.inventory.setItemStack(slot, s);
    }

    /** Old entry point kept for the bot adapter: a normal left click. */
    public static Inventory click(Instance instance, java.util.UUID playerId, AbstractInventory playerInventory,
                                  Page page, int slot, Consumer<String> reply) {
        return click(instance, playerId, playerInventory, page, slot, ClickType.LEFT_CLICK, reply);
    }

    /**
     * Handle a click on a shop page: a category click returns that category's page; a shift-click adds/removes
     * Quick Buy slots; an item click buys it (or walks the tool tier ladder) and reports the result. The display
     * slot is restored first.
     */
    public static Inventory click(Instance instance, java.util.UUID playerId, AbstractInventory playerInventory,
                                  Page page, int slot, ClickType clickType, Consumer<String> reply) {
        restore(page, slot);
        boolean shift = clickType == ClickType.SHIFT_CLICK || clickType == ClickType.START_SHIFT_CLICK;
        if (page.addPage) {
            Integer index = page.addIndex.get(slot);
            if (index == null) return null;
            ShopItem[] qb = quickBuy(playerId);
            if (index >= qb.length) return null;
            qb[index] = page.addItem;
            saveQuickBuy(playerId);
            reply.accept("Added " + pretty(page.addItem) + " to Quick Buy");
            return page(playerId, ShopCategory.QUICK_BUY);
        }
        ShopCategory cat = page.categories.get(slot);
        if (cat != null) {
            if (cat != page.category) return page(playerId, cat);
            return null;
        }
        ShopItem item = page.items.get(slot);
        if (item == null) return null;
        if (shift) {
            if (page.category == ShopCategory.QUICK_BUY) {
                Integer index = page.quickIndex.get(slot);
                if (index == null) return null;
                ShopItem[] qb = quickBuy(playerId);
                if (index < qb.length) qb[index] = null;
                saveQuickBuy(playerId);
                reply.accept("Removed " + pretty(item) + " from Quick Buy");
                return page(playerId, page.category);
            }
            return addQuickBuy(playerId, item);
        }
        BedwarsGame bw = Games.gameAtInstance(instance) instanceof BedwarsGame g ? g : null;
        net.minestom.server.entity.Player online =
                net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(playerId);
        if (Shop.owned(bw, playerId, item)) {
            reply.accept("\u00a7cYou already have this!");
            if (online != null) BedwarsSounds.play(online, BedwarsSounds.ENDERMAN_TELEPORT);
            return page(playerId, page.category == null ? ShopCategory.QUICK_BUY : page.category);
        }
        String problem = Shop.purchase(bw, playerId, playerInventory, item);
        if (problem == null) {
            reply.accept("\u00a7aYou purchased \u00a76" + item.shownName() + "\u00a7a!");
            if (online != null) BedwarsSounds.play(online, BedwarsSounds.NOTE_PLING);
        } else {
            reply.accept(problem);
            if (online != null) BedwarsSounds.play(online, BedwarsSounds.ENDERMAN_TELEPORT);
        }
        return page(playerId, page.category == null ? ShopCategory.QUICK_BUY : page.category);
    }

    // buying a pickaxe or axe walks the ToolTiers ladder for that player instead of handing over a flat item
    private static void buyTool(Instance instance, UUID playerId, AbstractInventory inventory,
                                ShopItem item, Consumer<String> reply) {
        BedwarsGame bw = Games.gameAtInstance(instance) instanceof BedwarsGame g ? g : null;
        if (bw == null) {
            reply.accept("Tools are bought in a Bed Wars game.");
            return;
        }
        String problem = Shop.purchase(bw, playerId, inventory, item);
        reply.accept(problem == null ? "Bought " + pretty(item) : problem);
    }

    /** WOOL -> "Wool", IRON_SWORD -> "Iron Sword". */
    static String pretty(ShopItem item) {
        String[] words = item.name().split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.charAt(0)).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    /** Every item in a category, in catalogue order (for menus and checks). */
    public static List<ShopItem> itemsOf(ShopCategory cat) {
        List<ShopItem> out = new ArrayList<ShopItem>();
        for (ShopItem i : ShopItem.values()) if (i.shownCategory() == cat && i.isEnabled()) out.add(i);
        return out;
    }
}
