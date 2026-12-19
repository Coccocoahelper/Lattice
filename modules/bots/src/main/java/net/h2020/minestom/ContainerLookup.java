package net.h2020.minestom;

import net.minestom.server.instance.Instance;
import net.minestom.server.inventory.AbstractInventory;

/** Resolves a container block in a running game to the real Minestom inventory behind it. */
public final class ContainerLookup {

    private ContainerLookup() { }

    /**
     * The inventory a chest / ender chest block opens, or null when none is bound.
     * Bed Wars chests map to the team chest; other games use the chest handler or the game's own chest map.
     * teamHint is the interacting player's team (null when unknown); a chest on another team's base refuses.
     */
    public static AbstractInventory containerAt(Instance instance, int x, int y, int z, String teamHint) {
        if (instance == null) return null;
        Object game = Games.gameAtInstance(instance);
        if (game instanceof BedwarsGame bw) {
            String owner = bw.teamAtBlock(x, y, z);
            if (owner != null && teamHint != null && !owner.equals(teamHint)) return null;
            String team = owner != null ? owner : teamHint;
            return team == null ? null : bw.teamChest(team);
        }
        net.minestom.server.instance.block.Block raw = instance.getBlock(x, y, z);
        if (raw != null && raw.handler() instanceof ChestHandler ch) {
            net.minestom.server.inventory.Inventory inv = ch.getAt(x, y, z);
            if (inv != null) return inv;
        }
        if (game instanceof SkywarsGame sw) return sw.chestAt(x, y, z);
        return null;
    }
}
