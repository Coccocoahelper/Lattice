package net.h2020.api.game;

import net.minestom.server.command.CommandSender;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;

import java.util.Collections;
import java.util.List;

/** Bed Wars-specific admin work other modules can trigger without depending on the Bed Wars module. */
public interface BedwarsTools {
    void teamChest(CommandSender sender, Player asPlayerOrNull);
    void placeCheck(CommandSender sender, Block block);
    /** Same check with the block position, so the Bed Wars region rules can be tested from /h2020 placecheck. */
    default void placeCheck(CommandSender sender, Block block, net.minestom.server.coordinate.BlockVec pos) {
        placeCheck(sender, block);
    }
    void testDeposit(CommandSender sender, Player player, boolean enderChest);
    void generators(CommandSender sender, Player asPlayerOrNull);
    void tower(CommandSender sender, Pos at);
    void reload();
    void applySprint(boolean on);

    default List<String> quickBuyLayout(Player p) { return Collections.emptyList(); }
    default String setQuickBuyLayout(Player p, List<String> items) { return "quick buy is not available"; }
    default List<String> defaultQuickBuyLayout() { return Collections.emptyList(); }
    default List<String> namedQuickBuyLayout(String name) { return null; }
}
