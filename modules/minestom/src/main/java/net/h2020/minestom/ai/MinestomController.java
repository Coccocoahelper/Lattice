package net.h2020.minestom.ai;

import net.h2020.minestom.Bot;
import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.api.bot.BotController;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.block.BlockFace;
import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.inventory.ItemStack;
import net.h2020.minestom.ai.compat.util.Vector;
import net.h2020.minestom.ai.inv.Items;
import net.h2020.minestom.ai.util.AIMath;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.instance.Instance;

/**
 * A Minestom implementation of the BotController surface: instead of sending 1.8 client packets, it moves/aims
 * the real Minestom player directly. Movement is a per-tick teleport step with basic ground/block checks; clicks
 * place blocks and hit entities; long-range item effects are approximated.
 */
public final class MinestomController implements BotController {

    private final Bot bot;
    private final net.minestom.server.entity.Player mp;

    private float forward, strafe;
    private boolean jumpHeld, sneak, sprint, leftHeld, rightHeld;
    private double cps = 8;
    private int leftCooldown;

    private int aimKind; // 0 none, 1 entity, 2 point, 3 rotation
    private net.minestom.server.entity.Entity aimEntity;
    private double aimX, aimY, aimZ;
    private float aimYaw, aimPitch;
    private AimIntent aimIntent = AimIntent.NAVIGATE;
    private double aimTolerance = 6.0;
    private double fracBias, leadScale = 1.0;

    private boolean onGround = true;
    private boolean collided;
    private double vy;
    private int swings;
    private boolean containerOpen;
    private Block containerBlock;
    private boolean tookKnockback;
    private Block targetedBlock;
    private BlockFace targetedFace;
    private Entity targetedEntity;

    public MinestomController(Bot bot) {
        this.bot = bot;
        this.mp = bot.entity();
    }

    public Bot bot() { return bot; }
    public void flagKnockback() { tookKnockback = true; }

    // ---- movement keys ----
    @Override public void setMovement(float forward, float strafe) { this.forward = forward; this.strafe = strafe; }
    @Override public void setJumping(boolean jump) { this.jumpHeld = jump; }
    @Override public void setSneaking(boolean sneak) {
        this.sneak = sneak;
        if (!mp.isRemoved()) mp.setSneaking(sneak);
    }
    @Override public void setSprinting(boolean sprint) { this.sprint = sprint; if (!mp.isRemoved()) mp.setSprinting(sprint); }

    // ---- mouse ----
    @Override public void aimAt(Location point, AimIntent intent) {
        if (point == null) return;
        aimKind = 2; aimX = point.getX(); aimY = point.getY(); aimZ = point.getZ();
        setIntent(intent);
    }

    @Override public void aimAt(Entity entity, AimIntent intent) {
        if (entity == null || entity.raw() == null) return;
        aimKind = 1; aimEntity = entity.raw();
        setIntent(intent);
    }

    @Override public void aimRotation(float yaw, float pitch, AimIntent intent) {
        aimKind = 3; aimYaw = yaw; aimPitch = pitch; setIntent(intent);
    }

    private void setIntent(AimIntent intent) {
        aimIntent = intent == null ? AimIntent.NAVIGATE : intent;
        switch (aimIntent) {
            case PRECISE: aimTolerance = 3.0; break;
            case COMBAT: aimTolerance = 2.5; break;
            case FLICK: aimTolerance = 2.0; break;
            case GLANCE: aimTolerance = 10.0; break;
            default: aimTolerance = 6.0;
        }
    }

    @Override public void clearAim() { aimKind = 0; aimEntity = null; }
    @Override public boolean aimSettled() {
        if (aimKind == 0) return true;
        float[] want = wantAngles();
        if (want == null) return true;
        Pos p = mp.getPosition();
        return Math.abs(AIMath.wrap(want[0] - p.yaw())) <= aimTolerance
                && Math.abs(want[1] - p.pitch()) <= aimTolerance;
    }

    @Override public float yaw() { return mp.getPosition().yaw(); }
    @Override public float pitch() { return mp.getPosition().pitch(); }
    @Override public void setAimPolicy(double fracBias, double leadScale) { this.fracBias = fracBias; this.leadScale = leadScale; }
    @Override public int swings() { return swings; }
    @Override public Entity targetedEntity() { return targetedEntity; }
    @Override public Block targetedBlock() { return targetedBlock; }
    @Override public BlockFace targetedFace() { return targetedFace; }

    // ---- clicks ----
    @Override public void leftClick() {
        swings++;
        Entity t = targetedEntity();
        if (t != null && t.raw() instanceof net.minestom.server.entity.LivingEntity
                && !(t.raw() instanceof net.minestom.server.entity.Player && ((net.minestom.server.entity.Player) t.raw()).isDead())) {
            net.minestom.server.entity.LivingEntity victim = (net.minestom.server.entity.LivingEntity) t.raw();
            if (!victim.isDead() && victim.getHealth() > 0) {
                ItemStack hand = bot.player().getItemInHand();
                double dmg = hand == null ? 1 : Math.min(8, Math.max(1, Items.meleeValue(hand)));
                double after = victim.getHealth() - dmg;
                if (after <= 0) {
                    victim.setHealth(0);
                    victim.kill();
                } else {
                    victim.setHealth((float) after);
                }
                // vanilla-ish knockback away from attacker
                Location me = position(), them = t.getLocation();
                double dx = them.getX() - me.getX(), dz = them.getZ() - me.getZ();
                double len = Math.sqrt(dx * dx + dz * dz);
                if (len > 1e-4) victim.setVelocity(new Vec(dx / len * 0.4, 0.36, dz / len * 0.4));
            }
        }
    }

    @Override public void setLeftHeld(boolean held, double cps) { this.leftHeld = held; this.cps = Math.max(1, cps); }
    @Override public void rightClick() {
        Block tb = targetedBlock();
        BlockFace tf = targetedFace();
        if (tb == null || tf == null) return;
        int x = tb.getX() + tf.getModX(), y = tb.getY() + tf.getModY(), z = tb.getZ() + tf.getModZ();
        Instance inst = mp.getInstance();
        if (inst == null) return;
        ItemStack hand = bot.player().getItemInHand();
        if (hand == null || !Items.isBuildBlock(hand)) return;
        net.minestom.server.instance.block.Block cur = inst.getBlock(x, y, z);
        if (cur != null && !cur.air()) return;
        net.minestom.server.instance.block.Block b = net.minestom.server.instance.block.Block.fromKey(hand.getType().blockKey());
        if (b != null) {
            inst.setBlock(x, y, z, b);
            if (hand.getAmount() > 1) {
                ItemStack left = hand.clone(); left.setAmount(hand.getAmount() - 1);
                bot.player().getInventory().setItemInHand(left);
            } else {
                bot.player().getInventory().setItemInHand(null);
            }
        }
    }

    @Override public void swing() { swings++; }
    @Override public void setRightHeld(boolean held) { this.rightHeld = held; }
    @Override public void selectHotbar(int slot) {
        if (slot >= 0 && slot < 9 && !mp.isRemoved()) mp.setHeldItemSlot((byte) slot);
    }
    @Override public int heldSlot() { return mp.getHeldSlot() & 0xFF; }

    // ---- inventory GUI ----
    @Override public void openContainer(Block block) { containerOpen = true; containerBlock = block; }
    @Override public boolean containerOpen() { return containerOpen; }
    @Override public void clickWindow(int rawSlot, int button, int mode) {
        // Containers are not simulated yet: purchases/withdrawals wait for the chest adapter.
    }
    @Override public void closeWindow() { containerOpen = false; containerBlock = null; }
    @Override public void dropHeld(boolean wholeStack) {
        ItemStack hand = bot.player().getItemInHand();
        if (hand == null) return;
        if (wholeStack || hand.getAmount() <= 1) bot.player().getInventory().setItemInHand(null);
        else { ItemStack left = hand.clone(); left.setAmount(hand.getAmount() - 1); bot.player().getInventory().setItemInHand(left); }
    }

    // ---- misc ----
    @Override public void chat(String message) { bot.player().chat(message); }
    @Override public void command(String commandLine) {
        String cmd = commandLine == null ? "" : commandLine.trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        try { MinecraftServer.getCommandManager().execute(mp, cmd); } catch (Throwable ignored) { }
    }

    // ---- client-side state ----
    @Override public boolean onGround() { return onGround; }
    @Override public boolean collidedHorizontally() { return collided; }
    @Override public Vector velocity() {
        Vec v = mp.getVelocity();
        return new Vector(v.x(), v.y(), v.z());
    }
    @Override public Location position() { return bot.player().getLocation(); }
    @Override public boolean tookKnockback() { boolean b = tookKnockback; tookKnockback = false; return b; }

    // ---------------------------------------------------------------------------------------------- tick body

    /** Apply this tick's inputs to the Minestom player: aim, walk, fall, use held keys. */
    public void tickBody() {
        if (mp.isRemoved() || mp.getInstance() == null) return;
        collided = false;
        Pos pos = mp.getPosition();
        float yaw = pos.yaw(), pitch = pos.pitch();

        if (aimKind != 0) {
            float[] want = wantAngles();
            if (want != null) {
                double maxTurn = aimIntent == AimIntent.FLICK ? 45.0 : aimIntent == AimIntent.COMBAT ? 25.0
                        : aimIntent == AimIntent.PRECISE ? 14.0 : aimIntent == AimIntent.GLANCE ? 18.0 : 15.0;
                yaw = (float) (yaw + AIMath.clamp(AIMath.wrap(want[0] - yaw), -maxTurn, maxTurn));
                pitch = (float) AIMath.clamp(pitch + AIMath.clamp(want[1] - pitch, -maxTurn * 0.7, maxTurn * 0.7), -89, 89);
            }
        }

        double x = pos.x(), y = pos.y(), z = pos.z();
        double yawRad = Math.toRadians(yaw);
        double fwdX = -Math.sin(yawRad), fwdZ = Math.cos(yawRad);
        double leftX = Math.cos(yawRad), leftZ = Math.sin(yawRad);
        double mx = forward * fwdX + strafe * leftX;
        double mz = forward * fwdZ + strafe * leftZ;
        double len = Math.sqrt(mx * mx + mz * mz);
        if (len > 1e-4) {
            mx /= len; mz /= len;
            double speed = sneak ? 0.13 : (sprint ? 0.28 : 0.215);
            double nx = x + mx * speed, nz = z + mz * speed;
            if (!solid(nx, y, nz) && !solid(nx, y + 1, nz)) {
                x = nx; z = nz;
            } else if (!solid(nx, y + 1, nz) && !solid(nx, y + 2, nz) && onGround) {
                x = nx; z = nz; y += 1.0; collided = true;
            } else {
                collided = true;
            }
        }

        if (jumpHeld && onGround) { vy = 0.42; onGround = false; }
        if (onGround) {
            if (!solidBelow(x, y, z)) onGround = false;
        }
        if (!onGround) {
            vy -= 0.08;
            y += vy;
            int by = (int) Math.floor(y);
            if (vy <= 0 && solid(x, by, z)) {
                y = by + 1; vy = 0; onGround = true;
            } else if (vy <= 0 && solid(x, by - 1, z) && y - by <= 0.02) {
                y = by; vy = 0; onGround = true;
            }
        }

        mp.teleport(new Pos(x, y, z, yaw, pitch));

        if (leftHeld) {
            if (--leftCooldown <= 0) {
                leftClick();
                leftCooldown = Math.max(1, (int) Math.round(20.0 / cps));
            }
        }
        if (rightHeld && mp.getPosition().x() == x) rightClick();
        targetedEntity = findTargetEntity(x, y, z, yaw, pitch);
        findTargetBlock(x, y, z, yaw, pitch);
    }

    private boolean solid(double x, double y, double z) {
        Instance inst = mp.getInstance();
        if (inst == null) return false;
        net.minestom.server.instance.block.Block b = inst.getBlock((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (b == null || b.air() || b.liquid()) return false;
        Material m = Material.fromBlockKey(b.key().value());
        return m.isSolid();
    }

    private boolean solidBelow(double x, double y, double z) {
        int by = (int) Math.floor(y);
        if (solid(x, by - 1, z)) return y - by <= 0.05;
        return false;
    }

    private float[] wantAngles() {
        Location eye = bot.player().getEyeLocation();
        if (eye == null) return null;
        double tx, ty, tz;
        if (aimKind == 1) {
            if (aimEntity == null || aimEntity.isRemoved()) return null;
            Pos p = aimEntity.getPosition();
            double h = Math.max(0.2, aimEntity.getBoundingBox().height());
            tx = p.x() + aimEntity.getVelocity().x() * 2.0 * leadScale;
            ty = p.y() + h * (0.6 + fracBias * 0.5) + aimEntity.getVelocity().y() * 2.0 * leadScale;
            tz = p.z() + aimEntity.getVelocity().z() * 2.0 * leadScale;
        } else if (aimKind == 2) {
            tx = aimX; ty = aimY; tz = aimZ;
        } else {
            return new float[]{aimYaw, aimPitch};
        }
        float yaw = AIMath.yawTo(eye.getX(), eye.getZ(), tx, tz);
        float pitch = AIMath.pitchTo(eye.getX(), eye.getY(), eye.getZ(), tx, ty, tz);
        return new float[]{yaw, pitch};
    }

    private Entity findTargetEntity(double x, double y, double z, float yaw, float pitch) {
        Instance inst = mp.getInstance();
        if (inst == null) return null;
        Location eye = bot.player().getEyeLocation();
        Vector look = AIMath.lookVector(yaw, pitch);
        double best = Double.MAX_VALUE;
        net.minestom.server.entity.Entity bestE = null;
        for (net.minestom.server.entity.Entity e : inst.getNearbyEntities(new Pos(x, y, z), 4.0)) {
            if (e == mp || e.isRemoved()) continue;
            if (e instanceof net.minestom.server.entity.Player && ((net.minestom.server.entity.Player) e).isDead()) continue;
            Pos ep = e.getPosition();
            double dy = Math.max(0, Math.min(e.getBoundingBox().height(), 1.0));
            double vx = ep.x() - eye.getX(), vy2 = ep.y() + 0.9 + dy * 0 - eye.getY(), vz = ep.z() - eye.getZ();
            double dist = Math.sqrt(vx * vx + vy2 * vy2 + vz * vz);
            if (dist > 3.3 || dist < 1e-4) continue;
            double dot = (vx * look.getX() + vy2 * look.getY() + vz * look.getZ()) / dist;
            if (dot < 0.86) continue;
            if (dist < best) { best = dist; bestE = e; }
        }
        return bestE == null ? null : Entity.of(bestE);
    }

    private void findTargetBlock(double x, double y, double z, float yaw, float pitch) {
        targetedBlock = null; targetedFace = null;
        Location eye = bot.player().getEyeLocation();
        Vector look = AIMath.lookVector(yaw, pitch);
        Instance inst = mp.getInstance();
        if (inst == null) return;
        double px = eye.getX(), py = eye.getY(), pz = eye.getZ();
        for (int i = 1; i <= 23; i++) {
            double d = i * 0.2;
            double cx = px + look.getX() * d, cy = py + look.getY() * d, cz = pz + look.getZ() * d;
            int bx = (int) Math.floor(cx), by = (int) Math.floor(cy), bz = (int) Math.floor(cz);
            net.minestom.server.instance.block.Block b = inst.getBlock(bx, by, bz);
            if (b != null && !b.air() && !b.liquid() && Material.fromBlockKey(b.key().value()).isSolid()) {
                targetedBlock = new Block(bot.player().getWorld(), bx, by, bz);
                double fx = cx - bx, fy = cy - by, fz = cz - bz;
                if (fx < 0.05) targetedFace = BlockFace.WEST;
                else if (fx > 0.95) targetedFace = BlockFace.EAST;
                else if (fz < 0.05) targetedFace = BlockFace.NORTH;
                else if (fz > 0.95) targetedFace = BlockFace.SOUTH;
                else if (fy < 0.05) targetedFace = BlockFace.DOWN;
                else targetedFace = BlockFace.UP;
                return;
            }
        }
    }
}
