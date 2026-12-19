package net.h2020.minestom;

import net.minestom.server.entity.Player;

/** Core hook for item-pickup stat listeners (kept free of the api module, which core does not depend on). */
public final class ItemPickupHook {

    public interface Listener {
        void onPickup(Player player, net.minestom.server.item.Material material, Object runningGame);
    }

    private static volatile Listener listener;

    private ItemPickupHook() { }

    public static void set(Listener l) { listener = l; }

    public static void fire(Player p, net.minestom.server.item.Material m, Object runningGame) {
        Listener l = listener;
        if (l != null) l.onPickup(p, m, runningGame);
    }
}
