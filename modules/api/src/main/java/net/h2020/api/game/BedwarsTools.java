package net.h2020.api.game;

import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Bed Wars-specific admin work that core must be able to trigger without depending on the Bed Wars jar. Implemented by
 * the bedwars plugin and looked up as a service; if that plugin is not installed the commands simply report it.
 */
public interface BedwarsTools {
    void teamChest(CommandSender sender, Player asPlayerOrNull);
    void placeCheck(CommandSender sender, Block block);
    void testDeposit(CommandSender sender, Player player, boolean enderChest);
    void generators(CommandSender sender, Player asPlayerOrNull);
    /** Build a pop-up tower at a location (debug). */
    void tower(CommandSender sender, org.bukkit.Location at);
    /** Re-read the Bed Wars shop catalogue after a config edit. */
    void reload();
    /** Runtime-switchable training profile: short countdowns, fast respawns and a compressed event timeline. */
    void applySprint(boolean on);

    /**
     * A player's Quick Buy layout as shop item names, in slot order, with nulls for empty slots.
     *
     * <p>Core's /settings menu can offer "import a layout" without depending on the Bed Wars jar, so
     * the layout crosses the module boundary as plain strings rather than BedwarsShopItem values.
     */
    default java.util.List<String> quickBuyLayout(Player p) { return java.util.Collections.emptyList(); }

    /**
     * Replace a player's Quick Buy layout from a list of item names.
     *
     * <p>All-or-nothing: an unknown or null name anywhere leaves the existing layout untouched and
     * reports failure, because a half-applied import is worse than a refused one.
     *
     * @return null on success, or a message naming what could not be applied
     */
    default String setQuickBuyLayout(Player p, java.util.List<String> items) { return "quick buy is not available"; }

    /** The server's default layout, used when an import names no source. */
    default java.util.List<String> defaultQuickBuyLayout() { return java.util.Collections.emptyList(); }

    /**
     * A named layout (for example "default", or a preset shipped in config), or null.
     *
     * <p>This is what makes the import usable without a Hypixel API key: a name resolves to a layout
     * Hypixel actually publishes, instead of silently doing nothing.
     */
    default java.util.List<String> namedQuickBuyLayout(String name) { return null; }
}
