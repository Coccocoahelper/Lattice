package net.h2020.minestom.ai.compat.inventory;

/** Minimal container-inventory view for the AI's chest interaction code. */
public class Inventory {
    private final ItemStack[] items;
    private Object holder;

    public Inventory(int size) { this.items = new ItemStack[size]; }

    public int getSize() { return items.length; }
    public ItemStack getItem(int slot) { return slot >= 0 && slot < items.length ? items[slot] : null; }
    public void setItem(int slot, ItemStack item) { if (slot >= 0 && slot < items.length) items[slot] = item; }
    public ItemStack[] getContents() { return items.clone(); }
    public Object getHolder() { return holder; }
    public void setHolder(Object h) { this.holder = h; }
}
