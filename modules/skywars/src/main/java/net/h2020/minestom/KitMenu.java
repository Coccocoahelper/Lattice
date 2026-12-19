package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.LinkedHashMap;
import java.util.Map;

/** The waiting-cage "Kit Selector" chest GUI, ported from the Bukkit {@code KitMenu}. */
public final class KitMenu {

    private static final int[] LAYOUT = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34};
    private static final Map<Inventory, Map<Integer, SkywarsKits>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, SkywarsKits>>();

    private KitMenu() { }

    public static Inventory build(java.util.UUID selectedId, boolean insane) {
        Inventory inv = new Inventory(InventoryType.CHEST_5_ROW, Component.text("Kit Selector"));
        SkywarsKits selected = SkywarsKits.selected(selectedId);
        Map<Integer, SkywarsKits> slots = new LinkedHashMap<Integer, SkywarsKits>();
        SkywarsKits[] kits = SkywarsKits.values();
        for (int i = 0; i < kits.length && i < LAYOUT.length; i++) {
            SkywarsKits k = kits[i];
            boolean on = k == selected;
            ItemStack icon = ItemStack.of(k.icon)
                    .withCustomName(Component.text(k.displayName, on ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            java.util.List<Component> lore = new java.util.ArrayList<Component>();
            lore.add(Component.text("Rarity: " + k.rarity,
                    "Rare".equals(k.rarity) ? NamedTextColor.BLUE : NamedTextColor.WHITE));
            lore.add(Component.text(""));
            lore.add(Component.text("Contents:", NamedTextColor.GRAY));
            for (ItemStack s : k.contents(insane)) lore.add(Component.text(" - " + describe(s), NamedTextColor.DARK_GRAY));
            lore.add(Component.text(""));
            lore.add(Component.text(on ? "SELECTED!" : "Click to select!",
                    on ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            icon = icon.withLore(lore);
            if (on) icon = icon.with(net.minestom.server.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            inv.setItemStack(LAYOUT[i], icon);
            slots.put(LAYOUT[i], k);
        }
        inv.setItemStack(40, ItemStack.of(Material.ARROW)
                .withCustomName(Component.text("Close", NamedTextColor.GREEN)));
        MENUS.put(inv, slots);
        return inv;
    }

    public static boolean isMenu(Inventory inv) { return MENUS.containsKey(inv); }

    /** Handle a click; returns true when the click was in a kit menu. */
    public static boolean click(Player p, Inventory inv, int slot, boolean insane) {
        Map<Integer, SkywarsKits> slots = MENUS.remove(inv);
        if (slots == null) return false;
        if (slot == 40) { p.closeInventory(); return true; }
        SkywarsKits kit = slots.get(slot);
        if (kit != null) {
            SkywarsKits.select(p.getUuid(), kit);
            p.closeInventory();
            p.sendMessage(Component.text("\u00a7aSelected kit: \u00a7e" + kit.displayName));
        }
        return true;
    }

    static String describe(ItemStack s) {
        String name = s.material().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        StringBuilder sb = new StringBuilder();
        for (String part : name.split(" ")) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return (s.amount() > 1 ? s.amount() + "x " : "") + sb;
    }
}
