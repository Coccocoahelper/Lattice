package net.h2020.minestom;

import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.network.packet.server.play.BlockChangePacket;

/**
 * Reverts the client's block-breaking prediction when the server refuses a break.
 *
 * <p>Minestom acknowledges the digging action but does not send the untouched block back, so a cancelled break
 * can leave the client showing the block as air until the next chunk update. One {@link BlockChangePacket}
 * restores the server's block state at that position.
 */
public final class BlockResync {

    private BlockResync() { }

    /** Send the server's block state at {@code pos} back to {@code p}. */
    public static void send(Player p, Instance instance, BlockVec pos, Block block) {
        if (p == null || pos == null) return;
        Block state = block;
        if (state == null && instance != null) state = instance.getBlock(pos);
        if (state == null) return;
        try {
            p.sendPacket(new BlockChangePacket(pos, state));
        } catch (Throwable ignored) {
            // a closing/fake connection has nowhere to send the correction
        }
    }

    /** Cancel a denied block break and resync that position to the client. */
    public static void deny(PlayerBlockBreakEvent event) {
        if (event == null) return;
        event.setCancelled(true);
        send(event.getPlayer(), event.getInstance(), event.getBlockPosition(), event.getBlock());
    }
}
