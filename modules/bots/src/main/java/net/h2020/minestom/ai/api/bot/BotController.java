package net.h2020.minestom.ai.api.bot;

import net.h2020.minestom.Bot;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.block.BlockFace;
import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.util.Vector;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.inventory.ItemStack;

/** The bot's keyboard and mouse, implemented over a real Minestom Player by MinestomController. */
public interface BotController {
    void setMovement(float forward, float strafe);
    void setJumping(boolean jump);
    default void setTickPurpose(boolean purpose) { }
    void setSneaking(boolean sneak);
    void setSprinting(boolean sprint);
    void aimAt(Location point, AimIntent intent);
    void aimAt(Entity entity, AimIntent intent);
    void aimRotation(float yaw, float pitch, AimIntent intent);
    void clearAim();
    boolean aimSettled();
    float yaw();
    /** Yaw the next movement tick uses: the hand turns before the feet move. */
    default float nextYaw() { return yaw(); }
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
    Vector velocity();
    Location position();
    boolean tookKnockback();
}
