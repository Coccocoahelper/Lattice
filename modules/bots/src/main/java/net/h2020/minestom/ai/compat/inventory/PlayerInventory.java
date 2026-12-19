package net.h2020.minestom.ai.compat.inventory;

import net.h2020.minestom.ai.compat.entity.Player;

/** The bot's own inventory (0-8 hotbar, 9-35 main, armour via equipment). */
public class PlayerInventory {

    private final Player p;

    public PlayerInventory(Player p) { this.p = p; }

    private net.minestom.server.inventory.PlayerInventory raw() { return p.raw().getInventory(); }

    public ItemStack getItem(int slot) {
        if (slot < 0 || slot >= 36) return null;
        return ItemStack.fromMinestom(raw().getItemStack(slot));
    }

    public void setItem(int slot, ItemStack item) {
        if (slot < 0 || slot >= 36) return;
        raw().setItemStack(slot, item == null ? net.minestom.server.item.ItemStack.AIR : item.toMinestom());
    }

    public ItemStack getItemInHand() { return getItem(getHeldItemSlot()); }
    public void setItemInHand(ItemStack item) { setItem(getHeldItemSlot(), item); }

    public int getHeldItemSlot() { return p.raw().getHeldSlot(); }
    public void setHeldItemSlot(int slot) { p.raw().setHeldItemSlot((byte) slot); }

    public ItemStack[] getContents() {
        ItemStack[] out = new ItemStack[36];
        for (int i = 0; i < 36; i++) out[i] = getItem(i);
        return out;
    }

    public void setContents(ItemStack[] items) {
        for (int i = 0; i < 36; i++) setItem(i, i < items.length ? items[i] : null);
    }

    /** boots, legs, chest, helmet like Bukkit's armour contents order? Bukkit getArmorContents is boots..helmet. */
    public ItemStack[] getArmorContents() {
        return new ItemStack[]{getBoots(), getLeggings(), getChestplate(), getHelmet()};
    }

    public ItemStack getBoots() {
        return ItemStack.fromMinestom(p.raw().getEquipment(net.minestom.server.entity.EquipmentSlot.BOOTS));
    }
    public ItemStack getLeggings() {
        return ItemStack.fromMinestom(p.raw().getEquipment(net.minestom.server.entity.EquipmentSlot.LEGGINGS));
    }
    public ItemStack getChestplate() {
        return ItemStack.fromMinestom(p.raw().getEquipment(net.minestom.server.entity.EquipmentSlot.CHESTPLATE));
    }
    public ItemStack getHelmet() {
        return ItemStack.fromMinestom(p.raw().getEquipment(net.minestom.server.entity.EquipmentSlot.HELMET));
    }
    public ItemStack getArmor(int slot) {
        switch (slot) {
            case 0: return getBoots();
            case 1: return getLeggings();
            case 2: return getChestplate();
            default: return getHelmet();
        }
    }

    public void setBoots(ItemStack i) { setArmor(net.minestom.server.entity.EquipmentSlot.BOOTS, i); }
    public void setLeggings(ItemStack i) { setArmor(net.minestom.server.entity.EquipmentSlot.LEGGINGS, i); }
    public void setChestplate(ItemStack i) { setArmor(net.minestom.server.entity.EquipmentSlot.CHESTPLATE, i); }
    public void setHelmet(ItemStack i) { setArmor(net.minestom.server.entity.EquipmentSlot.HELMET, i); }

    private void setArmor(net.minestom.server.entity.EquipmentSlot slot, ItemStack i) {
        p.raw().setEquipment(slot, i == null ? net.minestom.server.item.ItemStack.AIR : i.toMinestom());
    }

    public void setArmorContents(ItemStack[] armor) {
        if (armor == null) return;
        if (armor.length > 0) setBoots(armor[0]);
        if (armor.length > 1) setLeggings(armor[1]);
        if (armor.length > 2) setChestplate(armor[2]);
        if (armor.length > 3) setHelmet(armor[3]);
    }

    public int firstEmpty() {
        for (int i = 0; i < 36; i++) {
            net.minestom.server.item.ItemStack ms = raw().getItemStack(i);
            if (ms == null || ms.isAir()) return i;
        }
        return -1;
    }

    public void clear() { raw().clear(); }

    public boolean addItem(ItemStack... items) {
        for (ItemStack it : items) {
            if (it == null || it.getAmount() <= 0) continue;
            int slot = firstEmpty();
            if (slot < 0) return false;
            setItem(slot, it);
        }
        return true;
    }
}
