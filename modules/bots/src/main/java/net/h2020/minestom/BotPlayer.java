package net.h2020.minestom;

import net.minestom.server.entity.Player;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;

/**
 * A bot player whose server-side motion is owned by MinestomController.
 *
 * <p>Minestom's Entity.movementTick still runs for a Player with hasPhysics(false): it passes the entity through
 * PhysicsUtils.simulateMovement, which applies horizontal air drag (0.91/tick) to the velocity field every server
 * tick even though the position is not moved. The controller is the bot's client and already applies drag when it
 * integrates the velocity; letting Minestom drag it again between controller ticks halves every knockback arc.
 */
final class BotPlayer extends Player {

    BotPlayer(PlayerConnection connection, GameProfile profile) {
        super(connection, profile);
        NpcPlayer.announceChanges(this);
    }

    @Override
    protected void movementTick() {
        // The fake client (MinestomController.tickBody) integrates position, collision and drag itself.
    }

    /** Mirror the controller's ground state into the entity so Polyp's motion tracker sees the same flag. */
    void setGroundFlag(boolean ground) {
        this.onGround = ground;
    }
}
