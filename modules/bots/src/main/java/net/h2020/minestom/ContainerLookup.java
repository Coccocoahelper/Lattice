package net.h2020.minestom;

import net.minestom.server.instance.Instance;
import net.minestom.server.inventory.AbstractInventory;

import java.util.UUID;

/** Resolves a container block in a running game to the real Minestom inventory behind it. */
public final class ContainerLookup {

    private ContainerLookup() { }

    /**
     * The inventory a chest / ender chest block opens, or null when none is bound.
     * Bed Wars chests map to the real per-block-position inventory; other games use the chest handler or the game's
     * own chest map. teamHint is the interacting player's team (null when unknown); a chest on another team's base
     * refuses.
     */
    public static AbstractInventory containerAt(Instance instance, int x, int y, int z, String teamHint) {
        return containerAt(instance, x, y, z, teamHint, null);
    }

    /** As above, with the player UUID so ender chests resolve to that player's own ender chest. */
    public static AbstractInventory containerAt(Instance instance, int x, int y, int z, String teamHint,
                                                UUID player) {
        if (instance == null) return null;
        Object game = Games.gameAtInstance(instance);
        net.minestom.server.instance.block.Block raw = instance.getBlock(x, y, z);
        boolean ender = raw != null && "minecraft:ender_chest".equals(raw.name());
        if (game instanceof BedwarsGame bw) {
            if (ender) return player == null ? null : bw.enderChest(player);
            String owner = bw.chestOwnerAt(x, y, z);
            if (owner != null && teamHint != null && !owner.equals(teamHint)) return null;
            return bw.chestInventory(x, y, z);
        }
        if (raw != null && raw.handler() instanceof ChestHandler ch) {
            net.minestom.server.inventory.Inventory inv = ch.getAt(x, y, z);
            if (inv != null) return inv;
        }
        if (game instanceof SkywarsGame sw) return sw.chestAt(x, y, z);
        return null;
    }
}
