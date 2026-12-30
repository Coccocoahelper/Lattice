package net.h2020.minestom;

import net.minestom.server.entity.Player;
import net.minestom.server.network.packet.server.play.PlayerInfoRemovePacket;
import net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket;
import net.minestom.server.network.player.GameProfile;

import java.util.EnumSet;
import java.util.List;

/**
 * A player-shaped entity with no client behind it. A client draws a player only when it already has the profile from
 * the tab list, and only players who really joined are announced there, so this one brings its profile along to every
 * viewer it is shown to and takes it back when it is hidden.
 */
public class NpcPlayer extends Player {

    private final boolean listed;

    /** {@code listed}: whether the tab list shows the name, or only the entity is drawn. */
    public NpcPlayer(GameProfile profile, boolean listed) {
        super(new FakeConnection(), profile);
        this.listed = listed;
        announceChanges(this);
    }

    /**
     * Minestom announces a player's crouching, invisibility, armour and held item only once the login sequence has run,
     * and nothing logs a server-side player in: without this, viewers keep what they saw when it came into view.
     */
    public static void announceChanges(Player player) {
        player.getPlayerMeta().setNotifyAboutChanges(true);
        player.getInventory().addViewer(player);
    }

    @Override public void updateNewViewer(Player viewer) {
        List<PlayerInfoUpdatePacket.Property> skin = getSkin() == null ? List.of()
                : List.of(new PlayerInfoUpdatePacket.Property("textures", getSkin().textures(), getSkin().signature()));
        viewer.sendPacket(new PlayerInfoUpdatePacket(
                EnumSet.of(PlayerInfoUpdatePacket.Action.ADD_PLAYER, PlayerInfoUpdatePacket.Action.UPDATE_LISTED),
                List.of(new PlayerInfoUpdatePacket.Entry(getUuid(), getUsername(), skin, listed, 0, getGameMode(),
                        null, null, 0, true))));
        super.updateNewViewer(viewer);
    }

    @Override public void updateOldViewer(Player viewer) {
        super.updateOldViewer(viewer);
        viewer.sendPacket(new PlayerInfoRemovePacket(List.of(getUuid())));
    }
}
