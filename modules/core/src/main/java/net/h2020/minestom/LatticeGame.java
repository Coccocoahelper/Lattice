package net.h2020.minestom;

import java.util.UUID;

/** The core's view of any running game: a status line and a way for a player to leave. */
public interface LatticeGame {

    /** One line describing the running game, for /lattice games. */
    String report();

    /** Family tag ("BEDWARS", "SKYWARS", ...), for listeners that only see a LatticeGame. */
    default String family() { return ""; }

    /** Short admin id for /h2020 games/create/start/end. */
    default String gameId() {
        return Integer.toString(System.identityHashCode(this) & 0xfffff, 36);
    }
    default String gameMap() { return ""; }
    default String gameModeId() { return ""; }
    default String gameState() { return ""; }
    default int gamePlayerCount() { return 0; }
    /** Maximum players this game accepts (0 when it has no queueing limit). */
    default int maxPlayers() { return 0; }
    /** Players this game needs before its countdown starts by itself. */
    default int minPlayers() { return maxPlayers(); }
    /** Ticks until the running countdown is over, or -1 when none runs. */
    default int startsIn() { return -1; }
    /** Private game invite code, or null for a public game. */
    default String privateCode() { return null; }
    /** Effective player cap after a private cap override (0 = none). */
    default int playerCap() { return maxPlayers(); }
    /** Make this game joinable only with a code, optionally capping its players. */
    default void makePrivate(String code, int maxPlayers) { }
    default net.minestom.server.instance.Instance instance() { return null; }
    default net.minestom.server.coordinate.Pos spectatorSpawn() { return null; }
    /** Add a player to a waiting/running game for admin commands. */
    default boolean addPlayer(net.minestom.server.entity.Player player) { return false; }
    /** Skip the countdown for admin start. */
    default void forceStart() { }
    /** End the game immediately and send its players to the lobby. */
    default void shutdown() { }
    /** Somebody lost the connection and may still come back to this game. */
    default boolean awaitsReturn() { return false; }

    /** Take a player out of the game. */
    void leave(UUID player);

    /** True for two different players of one team in this game. */
    default boolean sameTeam(net.minestom.server.entity.Player a, net.minestom.server.entity.Player b) { return false; }

    /** Null when a player may place this block in the game, else the denial line to show them. */
    default String placeDenial(net.minestom.server.entity.Player player,
                               net.minestom.server.coordinate.BlockVec pos,
                               net.minestom.server.instance.block.Block block) {
        return null;
    }

    /** An emptied bucket stays with the player and takes liquid up again, as everywhere but in Bed Wars. */
    default boolean keepsBuckets() { return true; }

    /** Called after a block was placed in this game, so the game can track player-placed blocks. */
    default void onBlockPlaced(net.minestom.server.entity.Player player,
                               net.minestom.server.coordinate.BlockVec pos,
                               net.minestom.server.instance.block.Block block) { }

    /** True when a player may break the block at this position (beds are handled by the game module). */
    default boolean canBreak(net.minestom.server.entity.Player player,
                             net.minestom.server.coordinate.BlockVec pos,
                             net.minestom.server.instance.block.Block block) {
        return true;
    }

    /** Called after a player broke a non-bed block this game allowed. */
    default void onBlockBroken(net.minestom.server.entity.Player player,
                               net.minestom.server.coordinate.BlockVec pos,
                               net.minestom.server.instance.block.Block block) { }

    /** Called when a player picks up an item that carries a game's forge team tag (iron splitting). */
    default void onForgeItemPicked(net.minestom.server.entity.Player picker,
                                   net.minestom.server.item.ItemStack stack, String team) { }

    /** True when a player in this game may pick up dropped items (spectators and waiting lobbies may not). */
    default boolean canPickupItem(net.minestom.server.entity.Player player) { return true; }

    /**
     * Null when the player may drop this stack in this game, else the denial line to show (empty = cancel silently).
     */
    default String itemDropDenial(net.minestom.server.entity.Player player,
                                  net.minestom.server.item.ItemStack stack) { return null; }

    /** True when the player is a ghost/spectator in this game (no damage, no fall tracking). */
    default boolean isGhost(net.minestom.server.entity.Player player) { return false; }

    /** True when an explosion may destroy the block at this position under the game's rules. */
    default boolean canExplosionBreak(net.minestom.server.coordinate.Point pos,
                                     net.minestom.server.instance.block.Block block) { return false; }

    /** Called with the blocks an explosion is about to destroy in this game's world (already filtered). */
    default void onExplosion(net.minestom.server.instance.Instance instance,
                             java.util.List<net.minestom.server.coordinate.Point> blocks) { }
}
