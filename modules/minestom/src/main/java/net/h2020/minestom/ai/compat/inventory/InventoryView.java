package net.h2020.minestom.ai.compat.inventory;

import net.h2020.minestom.ai.compat.event.inventory.InventoryType;

/** The view of the player's open container (usually their own inventory). */
public class InventoryView {
    private final Inventory top;
    private final InventoryType type;
    public InventoryView(InventoryType type) { this(type, new Inventory(36)); }
    public InventoryView(InventoryType type, Inventory top) {
        this.type = type;
        this.top = top == null ? new Inventory(36) : top;
    }
    public Inventory getTopInventory() { return top; }
    public Inventory getBottomInventory() { return top; }
    public InventoryType getType() { return type; }
}
