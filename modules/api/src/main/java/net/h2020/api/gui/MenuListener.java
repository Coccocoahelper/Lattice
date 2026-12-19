package net.h2020.api.gui;

import net.minestom.server.MinecraftServer;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.timer.TaskSchedule;

/** Routes clicks in API menus and keeps their items in place. Register with the global event handler. */
public final class MenuListener {
    private MenuListener() {}

    public static void onClick(InventoryPreClickEvent e) {
        if (!(e.getInventory() instanceof Inventory inv)) return;
        Menu menu = Menu.byInventory(inv);
        if (menu == null) return;
        e.setCancelled(true);
        if (e.getPlayer() == null) return;
        final int slot = e.getSlot();
        final boolean right = e.getClick() != null
                && e.getClick().getClass().getSimpleName().startsWith("Right");
        final var p = e.getPlayer();
        // handled next tick: opening/closing windows from inside the click is safer after the packet is processed
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            if (p.isRemoved()) return;
            if (p.getOpenInventory() == null || !(p.getOpenInventory() instanceof Inventory open)
                    || open != inv) return;
            menu.handle(p, slot, right);
        }).delay(TaskSchedule.tick(1)).schedule();
    }
}
