package net.h2020.minestom.ai.compat.event.block;

import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class BlockPlaceEvent extends Event {
    private Player player;
    private Block block, blockPlaced;
    public BlockPlaceEvent() {}
    public BlockPlaceEvent(Player p, Block b) { player = p; block = b; blockPlaced = b; }
    public Player getPlayer() { return player; }
    public Block getBlock() { return block; }
    public Block getBlockPlaced() { return blockPlaced; }
    public Block getBlockAgainst() { return block; }
    public boolean isCancelled() { return false; }
    public void setCancelled(boolean b) { }
}
