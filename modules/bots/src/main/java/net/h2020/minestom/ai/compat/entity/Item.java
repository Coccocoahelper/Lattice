package net.h2020.minestom.ai.compat.entity;

public class Item extends Entity {
    private final net.h2020.minestom.ai.compat.inventory.ItemStack stack;
    public Item(net.h2020.minestom.ai.compat.inventory.ItemStack stack) { super(null, "item"); this.stack = stack; }
    public net.h2020.minestom.ai.compat.inventory.ItemStack getItemStack() { return stack; }
}
