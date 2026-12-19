package net.h2020.api.bot;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;

/** The bot's keyboard and mouse, ported to Minestom positions/blocks/entities. */
public interface BotController {
    void setMovement(float forward, float strafe);
    void setJumping(boolean jump);
    default void setTickPurpose(boolean purpose) { }
    void setSneaking(boolean sneak);
    void setSprinting(boolean sprint);

    void aimAt(Pos point, AimIntent intent);
    void aimAt(Entity entity, AimIntent intent);
    void aimRotation(float yaw, float pitch, AimIntent intent);
    void clearAim();
    boolean aimSettled();
    float yaw();
    float pitch();
    void setAimPolicy(double fracBias, double leadScale);
    int swings();
    Entity targetedEntity();
    Block targetedBlock();
    BlockFace targetedFace();

    void leftClick();
    void setLeftHeld(boolean held, double cps);
    void rightClick();
    void swing();
    void setRightHeld(boolean held);
    void selectHotbar(int slot);
    int heldSlot();

    void openContainer(Block block);
    boolean containerOpen();
    void clickWindow(int rawSlot, int button, int mode);
    void closeWindow();
    void dropHeld(boolean wholeStack);

    void chat(String message);
    void command(String commandLine);

    boolean onGround();
    boolean collidedHorizontally();
    Vec velocity();
    Pos position();
    boolean tookKnockback();
}
