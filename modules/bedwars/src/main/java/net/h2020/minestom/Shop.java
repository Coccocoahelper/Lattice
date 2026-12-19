package net.h2020.minestom;

import net.minestom.server.inventory.AbstractInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * The purchase rule: pay the currency, get the item.
 *
 * <p>Kept separate from any menu so the rule can be checked without a client, and so the GUI (when it lands) only has to
 * decide what to show and when to call this. Counting and removing are done over the stacks directly because this
 * Minestom version has no count-by-material helper.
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
     * Buy one purchase of an item: take its cost in its currency and hand over the goods.
     *
     * @return false (and change nothing) when the inventory cannot afford it
     */
    public static boolean buy(AbstractInventory inventory, ShopItem item) {
        Material currency = item.currency.material;
        if (count(inventory, currency) < item.cost) return false;
        remove(inventory, currency, item.cost);
        inventory.addItemStack(ItemStack.of(item.material, item.amount));
        return true;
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
}
