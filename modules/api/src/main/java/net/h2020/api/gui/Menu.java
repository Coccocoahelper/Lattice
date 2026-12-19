package net.h2020.api.gui;

import net.h2020.api.core.Colors;
import net.h2020.api.core.Messages;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** A chest GUI whose clicks are cancelled and routed to per-slot handlers. */
public class Menu {
    public interface Click { void click(Player p, boolean rightClick); }

    private static final Map<Inventory, Menu> MENUS = new HashMap<>();

    private final Inventory inventory;
    private final Map<Integer, Click> handlers = new HashMap<>();

    public Menu(String title, int rows) {
        InventoryType type;
        switch (Math.max(1, Math.min(6, rows))) {
            case 1: type = InventoryType.CHEST_1_ROW; break;
            case 2: type = InventoryType.CHEST_2_ROW; break;
            case 3: type = InventoryType.CHEST_3_ROW; break;
            case 4: type = InventoryType.CHEST_4_ROW; break;
            case 5: type = InventoryType.CHEST_5_ROW; break;
            default: type = InventoryType.CHEST_6_ROW; break;
        }
        this.inventory = new Inventory(type, Messages.component(Colors.translate(title)));
        MENUS.put(inventory, this);
    }

    public Menu set(int slot, ItemStack item, Click handler) {
        inventory.setItemStack(slot, item);
        if (handler != null) handlers.put(slot, handler);
        else handlers.remove(slot);
        return this;
    }

    public Menu set(int slot, ItemStack item) { return set(slot, item, null); }

    public void open(Player p) { p.openInventory(inventory); }

    public void handle(Player p, int rawSlot, boolean rightClick) {
        if (rawSlot < 0 || rawSlot >= inventory.getSize()) return;
        Click c = handlers.get(rawSlot);
        if (c != null) c.click(p, rightClick);
    }

    public Inventory inventory() { return inventory; }

    public int size() { return inventory.getSize(); }

    public static Menu byInventory(Inventory inv) { return inv == null ? null : MENUS.get(inv); }
}
