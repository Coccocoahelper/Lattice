package net.h2020.minestom.ai.compat.event.block;

import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class BlockBreakEvent extends Event {
    private Player player;
    private Block block;
    public BlockBreakEvent() {}
    public BlockBreakEvent(Player p, Block b) { player = p; block = b; }
    public Player getPlayer() { return player; }
    public Block getBlock() { return block; }
    public boolean isCancelled() { return false; }
    public void setCancelled(boolean b) { }
}
