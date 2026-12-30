package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The mode picker behind a hub NPC: one clickable item per mode of that family.
 *
 * <p>Each open builds its own inventory and keeps a slot-to-mode map, because the click event (not cancellable in
 * this Minestom version) carries the inventory it was clicked in and that is what tells the menu which mode was
 * meant.
 */
public final class ModeMenu {

    private static final Map<Inventory, Map<Integer, GameModes.Mode>> MENUS =
            new WeakHashMap<Inventory, Map<Integer, GameModes.Mode>>();

    /** Slots used, in reading order: the middle run of the first row, then the same spread across the second. */
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 21, 23, 25};
    /** Bottom-right item returning to the main lobby from a family lobby's mode menu. */
    public static final int MAIN_LOBBY_SLOT = 26;

    private ModeMenu() { }

    /** Build the mode picker for a family (BEDWARS, SKYWARS, DUELS). */
    public static Inventory build(String family) {
        List<GameModes.Mode> modes = GameModes.of(family);
        boolean anyOrder = false;
        for (GameModes.Mode m : modes) if (GameModes.menuOrder(m) != null) anyOrder = true;
        if (anyOrder) {
            modes = new java.util.ArrayList<GameModes.Mode>(modes);
            modes.sort((a, b) -> Integer.compare(
                    GameModes.menuOrder(a) != null ? GameModes.menuOrder(a) : 50,
                    GameModes.menuOrder(b) != null ? GameModes.menuOrder(b) : 50));
        }
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW,
                Component.text("Play " + family.charAt(0) + family.substring(1).toLowerCase(java.util.Locale.ROOT),
                        NamedTextColor.DARK_GRAY));
        Map<Integer, GameModes.Mode> bySlot = new LinkedHashMap<Integer, GameModes.Mode>();
        for (int i = 0; i < modes.size() && i < SLOTS.length; i++) {
            GameModes.Mode m = modes.get(i);
            String customName = GameModes.menuName(m);
            Component name = customName != null
                    ? LatticeConfig.component(LatticeConfig.color(customName))
                    : Component.text(m.displayName(), NamedTextColor.GREEN);
            String subtitle = GameModes.menuSubtitle(m);
            String description = GameModes.menuDescription(m);
            if (subtitle == null) subtitle = GameModes.defaultSubtitle(m);
            if (description == null) description = GameModes.defaultDescription(m);
            Material icon = switch (m.family()) {
                case "BEDWARS" -> Material.RED_BED;
                case "SKYWARS" -> Material.ENDER_EYE;
                default -> Material.PAPER;
            };
            if (m.id().startsWith("practice_")) icon = switch (m.id()) {
                case "practice_fireball", "practice_fireballjump" -> Material.FIRE_CHARGE;
                case "practice_bow" -> Material.BOW;
                case "practice_gamesense" -> Material.BOOK;
                case "practice_bridge", "practice_bridge_diagonal" -> Material.SANDSTONE;
                case "practice_beddefence" -> Material.RED_BED;
                case "practice_blockin", "practice_blockclutch" -> Material.WHITE_WOOL;
                default -> Material.PAPER;
            };
            if (GameModes.menuIcon(m) != null) icon = GameModes.menuIcon(m);
            ItemStack stack = ItemStack.of(icon).withCustomName(name);
            if (subtitle != null || description != null) {
                List<Component> lore = new java.util.ArrayList<Component>();
                if (subtitle != null) lore.add(LatticeConfig.component(LatticeConfig.color("\u00a78" + subtitle)));
                if (subtitle != null && description != null) lore.add(Component.empty());
                if (description != null) lore.add(LatticeConfig.component(LatticeConfig.color("\u00a77" + description)));
                stack = stack.withLore(lore);
            } else {
                stack = stack.withLore(Component.text(m.id() + "  " + m.teamSize() + "x" + m.teams(),
                        NamedTextColor.GRAY));
            }
            inv.setItemStack(SLOTS[i], stack);
            bySlot.put(SLOTS[i], m);
        }
        inv.setItemStack(MAIN_LOBBY_SLOT, ItemStack.of(Material.BOOKSHELF)
                .withCustomName(Component.text("Main Lobby", NamedTextColor.GREEN))
                .withLore(Component.text("Return to the main lobby.", NamedTextColor.GRAY)));
        MENUS.put(inv, bySlot);
        return inv;
    }

    public static void open(net.minestom.server.entity.Player p, String family) {
        MenuStyle.open(p, "play-" + family.toLowerCase(java.util.Locale.ROOT), build(family));
    }

    /** The mode at a clicked slot of one of our menus, or null. */
    public static GameModes.Mode modeAt(Inventory inv, int slot) {
        Map<Integer, GameModes.Mode> bySlot = MENUS.get(inv);
        return bySlot == null ? null : bySlot.get(slot);
    }

    public static boolean isMenu(Inventory inv) { return MENUS.containsKey(inv); }
}
