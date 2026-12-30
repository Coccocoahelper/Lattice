package net.h2020.minestom.ai;

import net.h2020.minestom.Bot;
import net.h2020.minestom.BedwarsGame;
import net.h2020.minestom.ContainerLookup;
import net.h2020.minestom.Games;
import net.h2020.minestom.LatticeGame;
import net.h2020.minestom.ShopMenu;
import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.api.bot.BotController;
import net.h2020.minestom.ai.api.gui.Menu;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.block.BlockFace;
import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.inventory.InventoryType;
import net.h2020.minestom.ai.compat.inventory.InventoryView;
import net.h2020.minestom.ai.compat.inventory.ItemStack;
import net.h2020.minestom.ai.compat.util.Vector;
import net.h2020.minestom.ai.inv.Items;
import net.h2020.minestom.ai.util.AIMath;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EquipmentSlot;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.instance.Instance;
import net.minestom.server.inventory.AbstractInventory;

import java.util.ArrayList;
import java.util.List;

/**
 * A Minestom implementation of the BotController surface: instead of sending 1.8 client packets, it moves/aims
 * the real Minestom player directly. Movement is a per-tick teleport step with basic ground/block checks; clicks
 * place blocks and hit entities; long-range item effects are approximated.
 */
public final class MinestomController implements BotController {

    private final Bot bot;
    private final net.minestom.server.entity.Player mp;

    private float forward, strafe;
    private boolean jumpHeld, sneak, sprint, leftHeld, rightHeld, rightUseFired;
    private double cps = 8;
    private int leftCooldown;

    private int aimKind; // 0 none, 1 entity, 2 point, 3 rotation
    private net.minestom.server.entity.Entity aimEntity;
    private double aimX, aimY, aimZ;
    private float aimYaw, aimPitch;
    private AimIntent aimIntent = AimIntent.NAVIGATE;
    private double aimTolerance = 6.0;
    private double fracBias, leadScale = 1.0;

    private static final double HALF_WIDTH = 0.3;
    private static final double STAND_HEIGHT = 1.8;
    private static final double SNEAK_HEIGHT = 1.5;
    private static final double STEP_HEIGHT = 0.6;
    private static final double COLLISION_EPS = 1e-6;

    private boolean onGround = true;
    private boolean collided;
    private double vx, vy, vz;
    /** Client motion seen by the AI (post-drag b/t, like ClientPhysics.motionX/Y/Z): input walking included. */
    private double repX, repY, repZ;
    /** Per-tick horizontal motion produced by walking input (pre-drag b/t), accelerated and dragged like 1.8. */
    private double moveVx, moveVz;
    /** Last entity velocity we wrote back (blocks/second), so an external Polyp/explosion write is detectable. */
    private Vec lastWrittenVelocity = Vec.ZERO;
    /** Ticks after an external knockback impulse during which input is acceleration-only, not a direct displacement. */
    private int knockbackTicks;
    private int swings;
    private boolean containerOpen;
    private Block containerBlock;
    private AbstractInventory openInv;
    private ShopMenu.Page shopPage;
    private net.minestom.server.item.ItemStack cursor = net.minestom.server.item.ItemStack.AIR;
    private final InventoryView ownView = new InventoryView(InventoryType.CRAFTING);
    private InventoryView view = ownView;
    private boolean tookKnockback;
    private Block targetedBlock;
    private BlockFace targetedFace;
    private double targetHitX, targetHitY, targetHitZ;
    private Entity targetedEntity;
    private double targetBlockDist = Double.MAX_VALUE;
    private int breakX = Integer.MIN_VALUE, breakY, breakZ;
    private int breakProgress, breakNeed;
    /** The hotbar slot whose item is in use (eating, drinking, drawing, blocking), or -1. */
    private int eating = -1;

    public MinestomController(Bot bot) {
        this.bot = bot;
        this.mp = bot.entity();
        bot.player().setOpenInventoryView(ownView);
    }

    public Bot bot() { return bot; }
    public void flagKnockback() { tookKnockback = true; knockbackTicks = 30; }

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
    @Override public float nextYaw() {
        float[] want = aimKind == 0 ? null : wantAngles();
        return want == null ? yaw() : turnYaw(yaw(), want[0]);
    }

    private double maxTurn() {
        return aimIntent == AimIntent.FLICK ? 45.0 : aimIntent == AimIntent.COMBAT ? 25.0
                : aimIntent == AimIntent.PRECISE ? 14.0 : aimIntent == AimIntent.GLANCE ? 18.0 : 15.0;
    }

    private float turnYaw(float yaw, float want) {
        return (float) (yaw + AIMath.clamp(AIMath.wrap(want - yaw), -maxTurn(), maxTurn()));
    }

    @Override public float pitch() { return mp.getPosition().pitch(); }
    @Override public void setAimPolicy(double fracBias, double leadScale) { this.fracBias = fracBias; this.leadScale = leadScale; }
    @Override public int swings() { return swings; }
    @Override public Entity targetedEntity() { return targetedEntity; }
    @Override public Block targetedBlock() { return targetedBlock; }
    @Override public BlockFace targetedFace() { return targetedFace; }

    /** Send the arm swing animation to the bot's viewers, like a real client's swing packet. */
    private void broadcastSwing(PlayerHand hand) {
        if (mp.isRemoved()) return;
        net.minestom.server.event.EventDispatcher.call(
                new net.minestom.server.event.player.PlayerHandAnimationEvent(mp, hand));
        // Build the animation packet directly and send it to every player in the instance: the bots move on
        // refreshPosition (no teleport packets), and raw/fake viewers in the selftest are not always in the
        // entity tracker's viewer bit set, so Viewable.sendPacketToViewers can silently reach nobody.
        try {
            net.minestom.server.item.component.SwingAnimation anim = mp.getItemInHand(hand)
                    .get(net.minestom.server.component.DataComponents.ATTACK_ANIMATION,
                            net.minestom.server.item.component.SwingAnimation.DEFAULT);
            net.minestom.server.network.packet.server.play.SwingAnimationPacket pkt =
                    new net.minestom.server.network.packet.server.play.SwingAnimationPacket(
                            mp.getEntityId(), hand, anim);
            Instance inst = mp.getInstance();
            if (inst == null) return;
            for (net.minestom.server.entity.Player viewer : inst.getPlayers()) {
                if (viewer == mp) continue;
                try { viewer.sendPacket(pkt); } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
    }

    // ---- clicks ----
    @Override public void leftClick() {
        swings++;
        broadcastSwing(PlayerHand.MAIN);
        Entity t = targetedEntity();
        if (t == null || t.raw() == null) return;
        if (!(t.raw() instanceof net.minestom.server.entity.LivingEntity victim)) return;
        if (victim.isDead() || victim.getHealth() <= 0) return;
        if (victim instanceof net.minestom.server.entity.Player vp && vp.isDead()) return;
        // Route through the server's attack event so Polyp owns melee damage/knockback and the game modules see it.
        try { MinecraftServer.getGlobalEventHandler().call(
                new net.minestom.server.event.entity.EntityAttackEvent(mp, victim)); } catch (Throwable ignored) { }
    }

    @Override public void setLeftHeld(boolean held, double cps) { this.leftHeld = held; this.cps = Math.max(1, cps); }
    @Override public void rightClick() {
        if (tryUseOnBlockTargeted()) return;
        if (tryPlaceTargeted()) return;
        useHeldItem();
    }

    /** Buckets and flint: dispatch the use-on-block event for the targeted block face (core owns the effect). */
    private boolean tryUseOnBlockTargeted() {
        Block tb = targetedBlock();
        BlockFace tf = targetedFace();
        if (tb == null || tf == null || mp.getInstance() == null) return false;
        int held = mp.getHeldSlot() & 0xFF;
        net.minestom.server.item.ItemStack raw = mp.getInventory().getItemStack(held);
        if (raw == null || raw.isAir()) return false;
        net.minestom.server.item.Material mat = raw.material();
        if (mat != net.minestom.server.item.Material.BUCKET
                && mat != net.minestom.server.item.Material.WATER_BUCKET
                && mat != net.minestom.server.item.Material.LAVA_BUCKET
                && mat != net.minestom.server.item.Material.FLINT_AND_STEEL) return false;
        net.minestom.server.instance.block.BlockFace mf;
        switch (tf) {
            case UP: mf = net.minestom.server.instance.block.BlockFace.TOP; break;
            case DOWN: mf = net.minestom.server.instance.block.BlockFace.BOTTOM; break;
            case EAST: mf = net.minestom.server.instance.block.BlockFace.EAST; break;
            case WEST: mf = net.minestom.server.instance.block.BlockFace.WEST; break;
            case SOUTH: mf = net.minestom.server.instance.block.BlockFace.SOUTH; break;
            default: mf = net.minestom.server.instance.block.BlockFace.NORTH; break;
        }
        net.minestom.server.coordinate.Point blockPos =
                new net.minestom.server.coordinate.BlockVec(tb.getX(), tb.getY(), tb.getZ());
        net.minestom.server.coordinate.Point cursor =
                new net.minestom.server.coordinate.Vec(targetHitX, targetHitY, targetHitZ);
        net.minestom.server.event.player.PlayerUseItemOnBlockEvent ev =
                new net.minestom.server.event.player.PlayerUseItemOnBlockEvent(mp, PlayerHand.MAIN, raw,
                        blockPos, cursor, mf);
        try { MinecraftServer.getGlobalEventHandler().call(ev); } catch (Throwable ignored) { return false; }
        broadcastSwing(PlayerHand.MAIN);
        return true;
    }

    /** Place the held block against the targeted block face, like the client's use-on-block. */
    private boolean tryPlaceTargeted() {
        Block tb = targetedBlock();
        BlockFace tf = targetedFace();
        if (tb == null || tf == null) return false;
        Instance inst = mp.getInstance();
        if (inst == null) return false;
        int held = mp.getHeldSlot() & 0xFF;
        net.minestom.server.item.ItemStack raw = mp.getInventory().getItemStack(held);
        if (raw == null || raw.isAir()) return false;
        net.minestom.server.item.Material mat = raw.material();
        net.minestom.server.instance.block.Block itemBlock = mat.block();
        if (itemBlock == null || itemBlock.air()) return false;   // not a block item: right-click uses it instead
        int x = tb.getX() + tf.getModX(), y = tb.getY() + tf.getModY(), z = tb.getZ() + tf.getModZ();
        net.minestom.server.instance.block.Block cur = inst.getBlock(x, y, z);
        if (cur != null && !cur.air() && !(cur.replaceable() && !cur.solid())) return false;
        // place what is actually held (team-coloured wool, bought clay/end stone, TNT, ladders), not a colourless key
        net.minestom.server.instance.block.Block b = itemBlock;
        if (b == null || b.air()) return false;
        net.minestom.server.instance.block.BlockFace mf;
        switch (tf) {
            case UP: mf = net.minestom.server.instance.block.BlockFace.TOP; break;
            case DOWN: mf = net.minestom.server.instance.block.BlockFace.BOTTOM; break;
            case EAST: mf = net.minestom.server.instance.block.BlockFace.EAST; break;
            case WEST: mf = net.minestom.server.instance.block.BlockFace.WEST; break;
            case SOUTH: mf = net.minestom.server.instance.block.BlockFace.SOUTH; break;
            default: mf = net.minestom.server.instance.block.BlockFace.NORTH; break;
        }
        net.minestom.server.coordinate.BlockVec bp = new net.minestom.server.coordinate.BlockVec(x, y, z);
        double cx = targetHitX - x, cy = targetHitY - y, cz = targetHitZ - z;
        if (cx == 0 && cy == 0 && cz == 0) { cx = 0.5; cy = 0.5; cz = 0.5; }
        net.minestom.server.event.player.PlayerBlockPlaceEvent ev =
                new net.minestom.server.event.player.PlayerBlockPlaceEvent(mp, inst, b, mf, bp,
                        new Pos(clamp01(cx), clamp01(cy), clamp01(cz)), PlayerHand.MAIN);
        MinecraftServer.getGlobalEventHandler().call(ev);
        if (ev.isCancelled()) return false;
        if (inst.getBlock(x, y, z).air()) {
            // fallback for instances without the core placement listener: place and record it ourselves
            net.minestom.server.instance.block.Block placed =
                    net.h2020.minestom.BlockPlacement.place(inst, b, bp, mf, clamp01(cy), mp.getPosition());
            inst.setBlock(x, y, z, placed);
            Object game = Games.gameAtInstance(inst);
            if (game instanceof LatticeGame rule) rule.onBlockPlaced(mp, bp, placed);
        }
        if (raw.amount() > 1) mp.getInventory().setItemStack(held, raw.withAmount(raw.amount() - 1));
        else mp.getInventory().setItemStack(held, net.minestom.server.item.ItemStack.AIR);
        broadcastSwing(PlayerHand.MAIN);
        return true;
    }

    /** Right-click with a non-block item: dispatch the server's use-item event (potions, gapple, eggs, gadgets). */
    private void useHeldItem() {
        int held = mp.getHeldSlot() & 0xFF;
        net.minestom.server.item.ItemStack raw = mp.getInventory().getItemStack(held);
        if (raw == null || raw.isAir()) return;
        net.minestom.server.item.Material mat = raw.material();
        net.minestom.server.instance.block.Block itemBlock = mat.block();
        if (itemBlock != null && !itemBlock.air()) return;        // a block that could not be placed: nothing to use
        // food, drinks, bows and blocking last as long as the button stays down, like for a client
        boolean bow = mat == net.minestom.server.item.Material.BOW, sword = mat.key().value().endsWith("_sword");
        net.minestom.server.item.component.Consumable eaten = raw.get(net.minestom.server.component.DataComponents.CONSUMABLE);
        if (eaten != null && eaten.animation() != net.minestom.server.item.ItemAnimation.EAT
                && eaten.animation() != net.minestom.server.item.ItemAnimation.DRINK) eaten = null;
        net.minestom.server.event.player.PlayerUseItemEvent ev =
                new net.minestom.server.event.player.PlayerUseItemEvent(mp, PlayerHand.MAIN, raw, bow ? 72000L : sword ? 0L : eaten == null ? 32L : eaten.consumeTicks());
        MinecraftServer.getGlobalEventHandler().call(ev);
        if (ev.isCancelled()) return;
        if (eaten != null || bow || sword) {
            if (ev.getItemUseTime() <= 0) return;
            mp.refreshItemUse(PlayerHand.MAIN, ev.getItemUseTime());
            mp.refreshActiveHand(true, false, false);
            eating = held;
            return;
        }
        broadcastSwing(PlayerHand.MAIN);
    }

    @Override public void swing() {
        swings++;
        broadcastSwing(PlayerHand.MAIN);
    }
    @Override public void setRightHeld(boolean held) {
        if (held && !this.rightHeld) rightUseFired = false;
        this.rightHeld = held;
    }
    @Override public void selectHotbar(int slot) {
        if (slot >= 0 && slot < 9 && !mp.isRemoved()) mp.setHeldItemSlot((byte) slot);
    }
    @Override public int heldSlot() { return mp.getHeldSlot() & 0xFF; }

    // ---- inventory GUI ----
    @Override public void openContainer(Block block) {
        if (block == null || mp.getInstance() == null) return;
        Instance inst = mp.getInstance();
        Object game = Games.gameAtInstance(inst);
        String team = game instanceof BedwarsGame bw ? bw.teamOf(mp.getUuid()) : null;
        Material mt = block.getType();
        boolean chest = mt == Material.CHEST || mt == Material.TRAPPED_CHEST || mt == Material.ENDER_CHEST;
        if (chest) {
            AbstractInventory real = ContainerLookup.containerAt(inst, block.getX(), block.getY(), block.getZ(), team,
                    mp.getUuid());
            if (real != null) openReal(real, block);
            return;
        }
        if (game instanceof BedwarsGame bw && shopNear(bw, block, team)) openShopMenu();
    }

    private boolean shopNear(BedwarsGame bw, Block block, String team) {
        if (team == null) return false;
        double[] p = bw.arena().map().point("team." + team + ".shop");
        if (p == null) return false;
        double dx = block.getX() + 0.5 - p[0], dy = block.getY() + 0.5 - p[1], dz = block.getZ() + 0.5 - p[2];
        return dx * dx + dy * dy + dz * dz <= 16.0;
    }

    private void openReal(AbstractInventory inv, Block block) {
        if (containerOpen && openInv == inv) { refreshTop(); return; }
        returnCursor();
        containerOpen = true; containerBlock = block; openInv = inv; shopPage = null;
        if (Games.gameAtInstance(mp.getInstance()) instanceof net.h2020.minestom.SkywarsGame sw) sw.chestOpened(inv);
        InventoryType type = block != null && block.getType() == Material.ENDER_CHEST
                ? InventoryType.ENDER_CHEST : InventoryType.CHEST;
        view = new InventoryView(type, makeTop(inv.getSize(), false));
        refreshTop();
        bot.player().setOpenInventoryView(view);
    }

    /** Open a real Minestom inventory as this bot's container window (used by the shop menu and tests). */
    public void openInventory(net.minestom.server.inventory.Inventory inv) {
        if (inv == null) return;
        if (containerOpen && openInv == inv) { refreshTop(); return; }
        returnCursor();
        containerOpen = true; containerBlock = null; openInv = inv;
        shopPage = ShopMenu.pageOf(inv);
        view = new InventoryView(InventoryType.CHEST, makeTop(inv.getSize(), shopPage != null));
        refreshTop();
        bot.player().setOpenInventoryView(view);
    }

    public void openShopMenu() { openInventory(ShopMenu.home()); }

    private static net.h2020.minestom.ai.compat.inventory.Inventory makeTop(int size, boolean menu) {
        net.h2020.minestom.ai.compat.inventory.Inventory top =
                new net.h2020.minestom.ai.compat.inventory.Inventory(size);
        if (menu) top.setHolder(new Menu());
        return top;
    }

    private void refreshTop() {
        if (view == null || openInv == null) return;
        net.h2020.minestom.ai.compat.inventory.Inventory top = view.getTopInventory();
        int n = Math.min(top.getSize(), openInv.getSize());
        for (int i = 0; i < top.getSize(); i++)
            top.setItem(i, i < n ? ItemStack.fromMinestom(openInv.getItemStack(i)) : null);
    }

    @Override public boolean containerOpen() { return containerOpen; }

    @Override public void clickWindow(int rawSlot, int button, int mode) {
        if (!containerOpen) {
            containerOpen = true; containerBlock = null; openInv = null; shopPage = null;
            view = ownView;
            bot.player().setOpenInventoryView(ownView);
        }
        if (shopPage != null) {
            if (rawSlot < 0 || rawSlot >= openInv.getSize()) return;
            net.minestom.server.inventory.Inventory next = ShopMenu.click(mp.getInstance(), mp.getUuid(),
                    mp.getInventory(), shopPage, rawSlot,
                    msg -> mp.sendMessage(net.kyori.adventure.text.Component.text(msg)));
            if (next != null) openInventory(next);
            else refreshTop();
            return;
        }
        SlotRef target = resolveSlot(rawSlot);
        if (target == null) return;
        if (mode == 2) {
            if (button >= 0 && button < 9) swapSlots(target, new SlotRef(Kind.INV, button));
        } else if (mode == 1) {
            shiftClick(target);
        } else if (mode == 0) {
            if (button == 0) leftClickSlot(target);
            else if (button == 1) rightClickSlot(target);
        }
        if (openInv != null) refreshTop();
    }

    @Override public void closeWindow() {
        if (!containerOpen) return;
        returnCursor();
        containerOpen = false; containerBlock = null; openInv = null; shopPage = null;
        view = ownView;
        bot.player().setOpenInventoryView(ownView);
    }

    private void returnCursor() {
        net.minestom.server.item.ItemStack c = norm(cursor);
        cursor = net.minestom.server.item.ItemStack.AIR;
        if (!c.isAir()) mp.getInventory().addItemStack(c);
    }

    private enum Kind { TOP, INV, ARMOR }

    private static final class SlotRef {
        final Kind kind;
        final int index;
        SlotRef(Kind kind, int index) { this.kind = kind; this.index = index; }
        @Override public boolean equals(Object o) {
            return o instanceof SlotRef && ((SlotRef) o).kind == kind && ((SlotRef) o).index == index;
        }
        @Override public int hashCode() { return kind.ordinal() * 64 + index; }
    }

    private SlotRef resolveSlot(int raw) {
        if (raw < 0) return null;
        if (openInv != null) {
            int topSize = openInv.getSize();
            if (raw < topSize) return new SlotRef(Kind.TOP, raw);
            int rel = raw - topSize;
            if (rel < 0 || rel >= 36) return null;
            int invIndex = rel < 27 ? 9 + rel : rel - 27;
            return new SlotRef(Kind.INV, invIndex);
        }
        if (raw >= 5 && raw <= 8) return new SlotRef(Kind.ARMOR, raw - 5);
        if (raw >= 9 && raw <= 35) return new SlotRef(Kind.INV, raw);
        if (raw >= 36 && raw <= 44) return new SlotRef(Kind.INV, raw - 36);
        return null;
    }

    private static net.minestom.server.item.ItemStack norm(net.minestom.server.item.ItemStack s) {
        return s == null || s.isAir() || s.amount() <= 0
                ? net.minestom.server.item.ItemStack.AIR : s;
    }

    private net.minestom.server.item.ItemStack slotGet(SlotRef s) {
        net.minestom.server.item.ItemStack it;
        if (s.kind == Kind.TOP) it = openInv.getItemStack(s.index);
        else if (s.kind == Kind.INV) it = mp.getInventory().getItemStack(s.index);
        else it = mp.getEquipment(armorEquip(s.index));
        return norm(it);
    }

    private void slotSet(SlotRef s, net.minestom.server.item.ItemStack it) {
        it = norm(it);
        if (s.kind == Kind.TOP) openInv.setItemStack(s.index, it);
        else if (s.kind == Kind.INV) mp.getInventory().setItemStack(s.index, it);
        else mp.setEquipment(armorEquip(s.index), it);
    }

    private static EquipmentSlot armorEquip(int index) {
        switch (index) {
            case 0: return EquipmentSlot.HELMET;
            case 1: return EquipmentSlot.CHESTPLATE;
            case 2: return EquipmentSlot.LEGGINGS;
            default: return EquipmentSlot.BOOTS;
        }
    }

    private static SlotRef armorSlotFor(net.minestom.server.item.ItemStack it) {
        if (it == null || it.isAir()) return null;
        String key = it.material().key().value();
        if (key.endsWith("_helmet")) return new SlotRef(Kind.ARMOR, 0);
        if (key.endsWith("_chestplate")) return new SlotRef(Kind.ARMOR, 1);
        if (key.endsWith("_leggings")) return new SlotRef(Kind.ARMOR, 2);
        if (key.endsWith("_boots")) return new SlotRef(Kind.ARMOR, 3);
        return null;
    }

    private List<SlotRef> topSlots() {
        List<SlotRef> out = new ArrayList<SlotRef>();
        int n = openInv == null ? 0 : openInv.getSize();
        for (int i = 0; i < n; i++) out.add(new SlotRef(Kind.TOP, i));
        return out;
    }

    private static List<SlotRef> invRange(int from, int to) {
        List<SlotRef> out = new ArrayList<SlotRef>();
        for (int i = from; i < to; i++) out.add(new SlotRef(Kind.INV, i));
        return out;
    }

    private static List<SlotRef> playerOrder() {
        List<SlotRef> out = invRange(9, 36);
        out.addAll(invRange(0, 9));
        return out;
    }

    private void shiftClick(SlotRef target) {
        net.minestom.server.item.ItemStack item = slotGet(target);
        if (item.isAir()) return;
        if (openInv == null) {
            if (target.kind == Kind.ARMOR) { moveStack(target, playerOrder()); return; }
            SlotRef armor = armorSlotFor(item);
            if (armor != null) {
                net.minestom.server.item.ItemStack worn = slotGet(armor);
                slotSet(armor, item);
                slotSet(target, worn);
                return;
            }
            if (target.index < 9) moveStack(target, invRange(9, 36));
            else moveStack(target, invRange(0, 9));
            return;
        }
        if (target.kind == Kind.TOP) moveStack(target, playerOrder());
        else if (target.kind == Kind.INV) moveStack(target, topSlots());
    }

    private void moveStack(SlotRef from, List<SlotRef> dest) {
        net.minestom.server.item.ItemStack left = slotGet(from);
        if (left.isAir()) return;
        slotSet(from, net.minestom.server.item.ItemStack.AIR);
        for (SlotRef d : dest) {
            if (left.isAir()) break;
            if (d.equals(from)) continue;
            net.minestom.server.item.ItemStack cur = slotGet(d);
            if (!cur.isAir() && cur.isSimilar(left)) {
                int max = Math.max(1, cur.maxStackSize());
                int room = max - cur.amount();
                if (room > 0) {
                    int take = Math.min(room, left.amount());
                    slotSet(d, cur.withAmount(cur.amount() + take));
                    left = left.amount() > take ? left.withAmount(left.amount() - take)
                            : net.minestom.server.item.ItemStack.AIR;
                }
            }
        }
        for (SlotRef d : dest) {
            if (left.isAir()) break;
            if (d.equals(from)) continue;
            if (slotGet(d).isAir()) {
                int max = Math.max(1, left.maxStackSize());
                if (left.amount() <= max) {
                    slotSet(d, left);
                    left = net.minestom.server.item.ItemStack.AIR;
                } else {
                    slotSet(d, left.withAmount(max));
                    left = left.withAmount(left.amount() - max);
                }
            }
        }
        slotSet(from, left);
    }

    private void swapSlots(SlotRef a, SlotRef b) {
        if (a.equals(b)) return;
        net.minestom.server.item.ItemStack x = slotGet(a), y = slotGet(b);
        slotSet(a, y);
        slotSet(b, x);
    }

    private void leftClickSlot(SlotRef target) {
        net.minestom.server.item.ItemStack slot = slotGet(target);
        net.minestom.server.item.ItemStack cur = norm(cursor);
        if (cur.isAir()) {
            if (!slot.isAir()) { cursor = slot; slotSet(target, net.minestom.server.item.ItemStack.AIR); }
            return;
        }
        if (slot.isAir()) { slotSet(target, cur); cursor = net.minestom.server.item.ItemStack.AIR; return; }
        if (cur.isSimilar(slot)) {
            int max = Math.max(1, slot.maxStackSize());
            int room = max - slot.amount();
            if (room > 0) {
                int move = Math.min(room, cur.amount());
                slotSet(target, slot.withAmount(slot.amount() + move));
                cursor = cur.amount() > move ? cur.withAmount(cur.amount() - move)
                        : net.minestom.server.item.ItemStack.AIR;
                return;
            }
        }
        slotSet(target, cur);
        cursor = slot;
    }

    private void rightClickSlot(SlotRef target) {
        net.minestom.server.item.ItemStack slot = slotGet(target);
        net.minestom.server.item.ItemStack cur = norm(cursor);
        if (cur.isAir()) {
            if (!slot.isAir()) {
                int take = (slot.amount() + 1) / 2;
                cursor = slot.withAmount(take);
                slotSet(target, slot.amount() > take ? slot.withAmount(slot.amount() - take)
                        : net.minestom.server.item.ItemStack.AIR);
            }
            return;
        }
        if (slot.isAir()) {
            slotSet(target, cur.withAmount(1));
            cursor = cur.amount() > 1 ? cur.withAmount(cur.amount() - 1)
                    : net.minestom.server.item.ItemStack.AIR;
            return;
        }
        if (cur.isSimilar(slot)) {
            int max = Math.max(1, slot.maxStackSize());
            if (slot.amount() < max) {
                slotSet(target, slot.withAmount(slot.amount() + 1));
                cursor = cur.amount() > 1 ? cur.withAmount(cur.amount() - 1)
                        : net.minestom.server.item.ItemStack.AIR;
            }
        }
    }
    @Override public void dropHeld(boolean wholeStack) {
        int held = mp.getHeldSlot() & 0xFF;
        net.minestom.server.item.ItemStack raw = mp.getInventory().getItemStack(held);
        if (raw == null || raw.isAir()) return;
        int dropAmount = wholeStack ? raw.amount() : 1;
        net.minestom.server.item.ItemStack dropped = raw.withAmount(dropAmount);
        // same path as a client Q key: ItemDropEvent listener spawns the DroppedItemEntity; a cancelled event
        // (Bed Wars tools/spectators) leaves the held stack untouched
        if (!mp.dropItem(dropped)) return;
        if (raw.amount() <= dropAmount) mp.getInventory().setItemStack(held, net.minestom.server.item.ItemStack.AIR);
        else mp.getInventory().setItemStack(held, raw.withAmount(raw.amount() - dropAmount));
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
    @Override public Vector velocity() { return new Vector(repX, repY, repZ); }
    @Override public Location position() { return bot.player().getLocation(); }
    @Override public boolean tookKnockback() { boolean b = tookKnockback; tookKnockback = false; return b; }

    /** Velocity comparison tolerant of the b/s round-trip rounding (Vec.samePoint is exact and false every tick). */
    private static boolean sameVelocity(Vec a, Vec b) {
        return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z()) < 1e-9;
    }

    // ---------------------------------------------------------------------------------------------- tick body

    /** Apply this tick's inputs to the Minestom player: aim, walk, fall, use held keys. */
    public void tickBody() {
        if (mp.isRemoved() || mp.getInstance() == null) return;
        collided = false;
        if (mp.isFlying()) {           // a ghost waiting to respawn or a spectator hovers, it does not fall
            vx = vy = vz = moveVx = moveVz = repX = repY = repZ = 0;
            onGround = false;
            return;
        }
        Pos pos = mp.getPosition();
        float yaw = pos.yaw(), pitch = pos.pitch();

        if (aimKind != 0) {
            float[] want = wantAngles();
            if (want != null) {
                double maxTurn = maxTurn();
                yaw = turnYaw(yaw, want[0]);
                pitch = (float) AIMath.clamp(pitch + AIMath.clamp(want[1] - pitch, -maxTurn * 0.7, maxTurn * 0.7), -89, 89);
            }
        }

        double x = pos.x(), y = pos.y(), z = pos.z();
        final double motionFromX = x, motionFromZ = z;
        double yawRad = Math.toRadians(yaw);
        double fwdX = -Math.sin(yawRad), fwdZ = Math.cos(yawRad);
        double leftX = Math.cos(yawRad), leftZ = Math.sin(yawRad);
        double mx = forward * fwdX + strafe * leftX;
        double mz = forward * fwdZ + strafe * leftZ;
        double len = Math.sqrt(mx * mx + mz * mz);
        double moveSpeed = 0;
        if (len > 1e-4) {
            mx /= len; mz /= len;
            // 1.8 sneak scales movement input by 0.3: the walking attribute (0.1) with ground friction
            // settles at ~0.065 b/t, not the 0.13 of later versions.
            moveSpeed = sneak ? 0.065 : (sprint ? 0.28 : 0.215);
            // eating, drawing a bow and blocking slow a player down to a fifth, and nobody sprints meanwhile
            if (eating >= 0) moveSpeed = sneak ? 0.013 : 0.043;
            moveSpeed *= Math.max(0, 1 + 0.2 * (mp.getEffectLevel(net.minestom.server.potion.PotionEffect.SPEED) + 1)
                    - 0.15 * (mp.getEffectLevel(net.minestom.server.potion.PotionEffect.SLOWNESS) + 1));
        } else {
            mx = 0; mz = 0;
        }

        // The bot is a real Minestom Player, so Polyp writes its normal player velocity (blocks/second) into
        // the entity; the fake client here consumes it as per-tick motion exactly like a 1.8 client does.
        boolean wasOnGround = onGround;
        double entityTps = net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get();
        Vec entityVelocity = mp.getVelocity();
        boolean externalVelocity = !sameVelocity(entityVelocity, lastWrittenVelocity);
        vx = entityVelocity.x() / entityTps;
        vy = entityVelocity.y() / entityTps;
        vz = entityVelocity.z() / entityTps;
        if (externalVelocity) {
            // Someone else (Polyp's KnockbackSystem, an explosion, a respawn reset) wrote the entity velocity.
            if (Math.abs(vx) + Math.abs(vy) + Math.abs(vz) > 0.02) knockbackTicks = 30;
            else if (Math.abs(vx) + Math.abs(vy) + Math.abs(vz) < 1e-6) knockbackTicks = 0;
        } else if (knockbackTicks > 0) {
            knockbackTicks--;
        }
        if (Math.abs(vy) > 0.001) onGround = false;

        double height = sneak ? SNEAK_HEIGHT : STAND_HEIGHT;

        // Jump: vanilla 0.42 b/t, gravity applied after the move (0.42 / 0.75 / 1.0013 rise over three ticks).
        boolean jumpedThisTick = false;
        if (jumpHeld && onGround) {
            vy = 0.42;
            onGround = false;
            jumpedThisTick = true;
        }

        boolean leftGroundThisTick = false;
        if (onGround) {
            // Stay on the floor only while a collision shape is actually under the body; walking off an edge
            // starts the fall on the next tick instead of floating on the old centre-point ground flag.
            double probe = sweep(x, y, z, -0.05, 1, height);
            if (Math.abs(probe + 0.05) > 1e-7) {
                y += probe;
                vy = 0;
            } else {
                onGround = false;
                leftGroundThisTick = true;
            }
        }
        if (!onGround) {
            double appliedY = sweep(x, y, z, vy, 1, height);
            boolean hitY = Math.abs(appliedY - vy) > 1e-7;
            y += appliedY;
            if (hitY) {
                if (vy < 0) onGround = true;
                vy = 0;
            }
        }

        // Horizontal input. Vanilla carries motion: walking input adds acceleration every tick and the body keeps
        // its momentum through ground/air drag (terminal 0.215 walk / 0.28 sprint / 0.065 sneak), so it ramps up
        // instead of snapping to full speed; the timing of a lip crouch and a breezily step depends on that.
        // While airborne after a knockback impulse it is applied only as vanilla air acceleration: adding full
        // walk speed in the air lets the bot's own strafing cancel the knockback and drop out of the sky.
        double inputDx = 0, inputDz = 0;
        boolean knockAir = knockbackTicks > 0 && !onGround;
        if (knockAir) {
            moveVx = 0; moveVz = 0;
            if (moveSpeed > 0) {
                if (jumpedThisTick || leftGroundThisTick) {
                    vx += mx * moveSpeed;
                    vz += mz * moveSpeed;
                } else {
                    vx += mx * 0.02;
                    vz += mz * 0.02;
                }
            }
        } else {
            double dragInput = 0.91;
            if (wasOnGround) {
                Instance dragInst = mp.getInstance();
                double slip = 0.6;
                if (dragInst != null) {
                    net.minestom.server.instance.block.Block below =
                            dragInst.getBlock((int) Math.floor(pos.x()), (int) Math.floor(pos.y() - 0.001),
                                    (int) Math.floor(pos.z()));
                    if (below != null) {
                        float f = below.friction();
                        if (f > 0f) slip = f;
                    }
                }
                dragInput = slip * 0.91;
            }
            if (onGround || wasOnGround) {
                double accel = moveSpeed * (1.0 - dragInput);
                moveVx = moveVx * dragInput + mx * accel;
                moveVz = moveVz * dragInput + mz * accel;
            } else {
                double airAccel = (eating >= 0 ? 0.004 : sprint ? 0.026 : 0.02) * 0.98;
                moveVx = moveVx * 0.91 + mx * airAccel;
                moveVz = moveVz * 0.91 + mz * airAccel;
            }
            if (Math.abs(moveVx) < 0.005) moveVx = 0;
            if (Math.abs(moveVz) < 0.005) moveVz = 0;
            inputDx = moveVx;
            inputDz = moveVz;
        }

        // Horizontal move: sweep X then Z against the real block collision boxes (width 0.6, no tunnelling).
        // A blocked step tries the vanilla 0.6 step-up; a full block needs an actual jump.
        double dx = inputDx + vx, dz = inputDz + vz;
        // Entity.moveEntity's sneak clamp: a crouching player cannot walk off an edge. Shrink the horizontal
        // motion in 0.05 steps until some block still sits under the 0.6-wide footprint, like the vanilla loops.
        boolean sneakClamped = false;
        if (onGround && sneak && (dx != 0 || dz != 0)) {
            double fullX = dx, fullZ = dz;
            if (dx != 0 && !supportedAt(x + dx, y, z, height)) {
                dx = clampSneak(dx, x, y, z, height, 0);
                sneakClamped = true;
            }
            if (dz != 0 && !supportedAt(x, y, z + dz, height)) {
                dz = clampSneak(dz, x, y, z, height, 2);
                sneakClamped = true;
            }
            if (dx != 0 && dz != 0 && !supportedAt(x + dx, y, z + dz, height)) {
                double ax = dx, az = dz;
                while ((ax != 0 || az != 0) && !supportedAt(x + ax, y, z + az, height)) {
                    if (ax != 0) ax = Math.abs(ax) < 0.05 ? 0 : ax - Math.signum(ax) * 0.05;
                    if (az != 0) az = Math.abs(az) < 0.05 ? 0 : az - Math.signum(az) * 0.05;
                }
                dx = ax; dz = az;
                sneakClamped = true;
            }
            if (sneakClamped) {
                if (dx != fullX) { vx = 0; moveVx = 0; }
                if (dz != fullZ) { vz = 0; moveVz = 0; }
            }
        }
        double sx = x, sy = y, sz = z;
        double appliedX = sweep(x, y, z, dx, 0, height);
        x += appliedX;
        double appliedZ = sweep(x, y, z, dz, 2, height);
        z += appliedZ;
        boolean hitX = Math.abs(appliedX - dx) > 1e-7;
        boolean hitZ = Math.abs(appliedZ - dz) > 1e-7;
        if ((hitX || hitZ) && onGround) {
            double up = sweep(sx, sy, sz, STEP_HEIGHT, 1, height);
            if (up > 0.01) {
                double uy = sy + up;
                double cx = sweep(sx, uy, sz, dx, 0, height);
                double ux = sx + cx;
                double cz = sweep(ux, uy, sz, dz, 2, height);
                double uz = sz + cz;
                double down = sweep(ux, uy, uz, -up, 1, height);
                uy += down;
                double progress = Math.abs(ux - sx) + Math.abs(uz - sz);
                double before = Math.abs(x - sx) + Math.abs(z - sz);
                if (progress > before + 1e-4 && uy >= sy - 1e-4) {
                    x = ux; y = uy; z = uz;
                    hitX = Math.abs(cx - dx) > 1e-7;
                    hitZ = Math.abs(cz - dz) > 1e-7;
                    onGround = true;
                }
            }
        }
        if (hitX) { vx = 0; moveVx = 0; }
        if (hitZ) { vz = 0; moveVz = 0; }
        collided = hitX || hitZ || sneakClamped;

        // Vanilla drag and gravity: 0.91 horizontal in air, slipperiness*0.91 on ground, (vy - 0.08)*0.98 vertical.
        // A 1.8 client picks horizontal friction from the onGround flag it enters the tick with: a grounded
        // victim's first tick after a knockback packet still uses ground friction (0.6*0.91) while the upward
        // motion leaves the floor, and only later ticks use air drag. Using air drag on that hit tick makes bots
        // slide far beyond real 1.8 knockback (2.714 vs 1.788 blocks over the first 10 ticks for base 0.4 b/t).
        boolean groundFriction = onGround || (wasOnGround && externalVelocity && !jumpedThisTick);
        double horizontalDrag = 0.91;
        if (groundFriction) {
            Instance dragInst = mp.getInstance();
            double slip = 0.6;
            if (dragInst != null) {
                net.minestom.server.instance.block.Block below =
                        dragInst.getBlock((int) Math.floor(pos.x()), (int) Math.floor(pos.y() - 0.001),
                                (int) Math.floor(pos.z()));
                if (below != null) {
                    float f = below.friction();
                    if (f > 0f) slip = f;
                }
            }
            horizontalDrag = slip * 0.91;
        }
        vx *= horizontalDrag;
        vz *= horizontalDrag;
        // What a 1.8 client reports as its motion: the displacement just applied times the drag it then suffers
        // (walking 0.215 b/t reports ~0.118, sneaking ~0.065 -> ~0.035, sprint ~0.281 -> ~0.153). Bridging and
        // clutches read this to time a lip crouch and to see a fall, so input movement has to be in it too.
        repX = (x - motionFromX) * horizontalDrag;
        repZ = (z - motionFromZ) * horizontalDrag;
        if (onGround) {
            vy = 0;
        } else {
            vy = (vy - 0.08) * 0.98;
            onGround = false;
        }
        // 1.8 momentum threshold: after drag/gravity, any axis under 0.005 b/t is zeroed (1.9+ lowered it to
        // 0.003, which is why 1.8 jumps peak at 1.2492 instead of 1.2522). Applies to Y in the air too.
        if (Math.abs(vx) < 0.005) vx = 0;
        if (Math.abs(vz) < 0.005) vz = 0;
        if (Math.abs(vy) < 0.005) vy = 0;
        repY = vy;

        Vec integrated = new Vec(vx, vy, vz);
        Vec integratedPerSecond = integrated.mul(entityTps);
        if (!sameVelocity(integratedPerSecond, mp.getVelocity())) mp.setVelocity(integratedPerSecond);
        lastWrittenVelocity = integratedPerSecond;

        Pos after = new Pos(x, y, z, yaw, pitch);
        // Move like a client move packet rather than a teleport: Entity.teleport fires EntityTeleportEvent, which
        // makes Polyp's MotionTracker discard its previous move and vertical simulation every single tick, so
        // the server never learns a bot's pre-hit velocity (knockback vertical was 0.4 instead of 0.361).
        mp.refreshPosition(after, false);
        bot.mirrorGroundForTracker(onGround);
        try {
            net.minestom.server.event.player.PlayerMoveEvent moveEv =
                    new net.minestom.server.event.player.PlayerMoveEvent(mp, after, onGround);
            net.minestom.server.event.EventDispatcher.callCancellable(moveEv, () -> { });
        } catch (Throwable ignored) { }

        if (leftHeld) leftHeldTick();
        // let go or another slot in hand: the bite was for nothing; done and still held: the next one
        if (eating >= 0 && (!rightHeld || (mp.getHeldSlot() & 0xFF) != eating || !mp.isUsingItem())) {
            // a bow shoots and a block with the sword ends when the button comes up; changing slots does neither
            net.minestom.server.item.ItemStack used = mp.getItemInMainHand();
            if (mp.isUsingItem() && !rightHeld && (mp.getHeldSlot() & 0xFF) == eating && !used.isAir())
                MinecraftServer.getGlobalEventHandler().call(new net.minestom.server.event.item.PlayerCancelItemUseEvent(mp,
                        PlayerHand.MAIN, used, mp.getCurrentItemUseTime()));
            if (mp.isUsingItem()) mp.clearItemUse();
            mp.refreshActiveHand(false, false, false);
            eating = -1;
            rightUseFired = false;
        }
        if (rightHeld && !rightUseFired) { rightUseFired = true; rightClick(); }
        findTargetBlock(x, y, z, yaw, pitch);
        targetedEntity = findTargetEntity(x, y, z, yaw, pitch);
    }

    /** Left held: attack a targeted entity at the configured CPS, otherwise dig the targeted block. */
    private void leftHeldTick() {
        if (targetedEntity != null) {
            resetBreak();
            if (--leftCooldown <= 0) {
                leftClick();
                leftCooldown = Math.max(1, (int) Math.round(20.0 / Math.max(1.0, cps)));
            }
            return;
        }
        Block tb = targetedBlock;
        if (tb == null) { resetBreak(); return; }
        Instance inst = mp.getInstance();
        if (inst == null) return;
        net.minestom.server.instance.block.Block raw = inst.getBlock(tb.getX(), tb.getY(), tb.getZ());
        if (raw == null || raw.air() || raw.liquid()) { resetBreak(); return; }
        String key = raw.key().value();
        if (key.contains("bedrock") || key.contains("barrier") || key.contains("end_portal")) { resetBreak(); return; }
        if (tb.getX() != breakX || tb.getY() != breakY || tb.getZ() != breakZ) {
            breakX = tb.getX(); breakY = tb.getY(); breakZ = tb.getZ();
            breakProgress = 0;
            breakNeed = (int) Math.max(1, Math.ceil(raw.hardness() * 30.0 / breakSpeed(key)));
            broadcastSwing(PlayerHand.MAIN);
            // not for a chest: punching one puts the held item into it
            if (!key.contains("chest")) {
                net.minestom.server.event.EventDispatcher.call(new net.minestom.server.event.player.PlayerStartDiggingEvent(
                        mp, inst, raw, new net.minestom.server.coordinate.BlockVec(breakX, breakY, breakZ),
                        net.minestom.server.instance.block.BlockFace.TOP));
            }
        }
        if (++breakProgress < breakNeed) {
            if (breakProgress % 4 == 0) broadcastSwing(PlayerHand.MAIN);
            return;
        }
        resetBreak();
        net.minestom.server.coordinate.BlockVec bp =
                new net.minestom.server.coordinate.BlockVec(tb.getX(), tb.getY(), tb.getZ());
        net.minestom.server.event.player.PlayerBlockBreakEvent ev =
                new net.minestom.server.event.player.PlayerBlockBreakEvent(mp, inst, raw,
                        net.minestom.server.instance.block.Block.AIR, bp,
                        net.minestom.server.instance.block.BlockFace.TOP);
        MinecraftServer.getGlobalEventHandler().call(ev);
        if (!ev.isCancelled()) {
            inst.setBlock(bp, ev.getResultBlock());
            broadcastSwing(PlayerHand.MAIN);
        }
    }

    private void resetBreak() {
        breakX = Integer.MIN_VALUE;
        breakProgress = 0; breakNeed = 0;
    }

    /** Rough 1.8 dig speed: tool tier for the block family; hand speed 1. */
    private double breakSpeed(String blockKey) {
        ItemStack hand = bot.player().getItemInHand();
        String tool = hand == null || hand.getType() == Material.AIR ? "" : hand.getType().name();
        boolean pick = tool.endsWith("_PICKAXE");
        boolean axe = tool.endsWith("_AXE");
        boolean shears = tool.equals("SHEARS");
        double tier = 1;
        if (tool.startsWith("WOOD")) tier = 2;
        else if (tool.startsWith("STONE")) tier = 4;
        else if (tool.startsWith("IRON")) tier = 6;
        else if (tool.startsWith("DIAMOND")) tier = 8;
        else if (tool.startsWith("GOLD")) tier = 12;
        boolean stone = blockKey.contains("stone") || blockKey.contains("_ore") || blockKey.contains("terracotta")
                || blockKey.contains("obsidian") || blockKey.contains("brick") || blockKey.contains("concrete")
                || blockKey.contains("iron_block") || blockKey.contains("gold_block") || blockKey.contains("diamond_block");
        boolean wood = blockKey.contains("log") || blockKey.contains("plank") || blockKey.contains("wood")
                || blockKey.contains("fence") || blockKey.contains("chest") || blockKey.contains("bookshelf")
                || blockKey.contains("ladder");
        if (stone && pick) return tier;
        if (wood && axe) return tier;
        if (shears && (blockKey.contains("wool") || blockKey.contains("leaves")
                || blockKey.contains("carpet") || blockKey.contains("vine"))) return 5;
        if (blockKey.contains("wool")) return 1.5;
        return 1;
    }

    /**
     * Move one axis (0=x, 1=y, 2=z) by delta against the block collision shapes around the 0.6-wide body,
     * returning the distance actually travelled. Swept along the whole delta (not a point sample), so neither a
     * sprint step nor a large knockback/explosion impulse can tunnel through a wall, and the body resolves to the
     * exact face of the block it hits. ShapeImpl bounding boxes handle slabs, stairs, fences and panes rather
     * than treating every non-air material as a full cube.
     */
    private double sweep(double x, double y, double z, double delta, int axis, double height) {
        if (Math.abs(delta) < 1e-9) return 0;
        Instance inst = mp.getInstance();
        if (inst == null) return delta;
        double minX = x - HALF_WIDTH, maxX = x + HALF_WIDTH;
        double minY = y, maxY = y + height;
        double minZ = z - HALF_WIDTH, maxZ = z + HALF_WIDTH;
        if (axis == 0) {
            if (delta > 0) maxX += delta; else minX += delta;
        } else if (axis == 1) {
            if (delta > 0) maxY += delta; else minY += delta;
        } else {
            if (delta > 0) maxZ += delta; else minZ += delta;
        }
        int bx0 = (int) Math.floor(minX + COLLISION_EPS), bx1 = (int) Math.floor(maxX - COLLISION_EPS);
        int by0 = (int) Math.floor(minY + COLLISION_EPS), by1 = (int) Math.floor(maxY - COLLISION_EPS);
        int bz0 = (int) Math.floor(minZ + COLLISION_EPS), bz1 = (int) Math.floor(maxZ - COLLISION_EPS);
        double applied = delta;
        for (int bx = bx0; bx <= bx1; bx++)
            for (int by = by0; by <= by1; by++)
                for (int bz = bz0; bz <= bz1; bz++) {
                    net.minestom.server.instance.block.Block b = inst.getBlock(bx, by, bz);
                    if (b == null || b.air()) continue;
                    net.minestom.server.collision.Shape shape = b.collisionShape();
                    if (shape == null) continue;
                    if (shape instanceof net.minestom.server.collision.ShapeImpl impl) {
                        for (net.minestom.server.collision.BoundingBox box : impl.boundingBoxes()) {
                            net.minestom.server.coordinate.Vec s = box.relativeStart(), e = box.relativeEnd();
                            applied = sweepBox(bx, by, bz, s.x(), s.y(), s.z(), e.x(), e.y(), e.z(),
                                    x, y, z, height, delta, axis, applied);
                        }
                    } else {
                        net.minestom.server.coordinate.Point s = shape.relativeStart(), e = shape.relativeEnd();
                        applied = sweepBox(bx, by, bz, s.x(), s.y(), s.z(), e.x(), e.y(), e.z(),
                                x, y, z, height, delta, axis, applied);
                    }
                }
        return applied;
    }

    private static double sweepBox(int bx, int by, int bz,
                                   double rMinX, double rMinY, double rMinZ,
                                   double rMaxX, double rMaxY, double rMaxZ,
                                   double x, double y, double z, double height,
                                   double delta, int axis, double applied) {
        if (rMaxX - rMinX <= COLLISION_EPS || rMaxY - rMinY <= COLLISION_EPS || rMaxZ - rMinZ <= COLLISION_EPS)
            return applied;
        double wMinX = bx + rMinX, wMaxX = bx + rMaxX;
        double wMinY = by + rMinY, wMaxY = by + rMaxY;
        double wMinZ = bz + rMinZ, wMaxZ = bz + rMaxZ;
        double cMinX = x - HALF_WIDTH, cMaxX = x + HALF_WIDTH;
        double cMinY = y, cMaxY = y + height;
        double cMinZ = z - HALF_WIDTH, cMaxZ = z + HALF_WIDTH;
        if (axis == 0) {
            if (!(cMinY < wMaxY - COLLISION_EPS && cMaxY > wMinY + COLLISION_EPS
                    && cMinZ < wMaxZ - COLLISION_EPS && cMaxZ > wMinZ + COLLISION_EPS)) return applied;
            return clampAxis(delta, applied, wMinX, wMaxX, cMinX, cMaxX);
        } else if (axis == 1) {
            if (!(cMinX < wMaxX - COLLISION_EPS && cMaxX > wMinX + COLLISION_EPS
                    && cMinZ < wMaxZ - COLLISION_EPS && cMaxZ > wMinZ + COLLISION_EPS)) return applied;
            return clampAxis(delta, applied, wMinY, wMaxY, cMinY, cMaxY);
        } else {
            if (!(cMinX < wMaxX - COLLISION_EPS && cMaxX > wMinX + COLLISION_EPS
                    && cMinY < wMaxY - COLLISION_EPS && cMaxY > wMinY + COLLISION_EPS)) return applied;
            return clampAxis(delta, applied, wMinZ, wMaxZ, cMinZ, cMaxZ);
        }
    }

    private static double clamp01(double v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    /** One axis of the 1.8 sneak clamp: walk the proposed motion back in 0.05 steps until it is supported. */
    private double clampSneak(double delta, double x, double y, double z, double height, int axis) {
        double d = delta;
        while (d != 0 && !supportedAt(axis == 0 ? x + d : x, y, axis == 2 ? z + d : z, height))
            d = Math.abs(d) < 0.05 ? 0 : d - Math.signum(d) * 0.05;
        return d;
    }

    /** Does any collision box sit directly under the body footprint at this position? */
    private boolean supportedAt(double x, double y, double z, double height) {
        double probe = sweep(x, y, z, -0.05, 1, height);
        return Math.abs(probe + 0.05) > 1e-7;
    }

    private static double clampAxis(double delta, double applied, double boxMin, double boxMax,
                                    double bodyMin, double bodyMax) {
        if (delta > 0) {
            if (boxMax <= bodyMin + COLLISION_EPS) return applied;
            if (boxMin < bodyMax - COLLISION_EPS) {
                // The body is already overlapping this box on this axis (slightly embedded after a block lands
                // on it or a big impulse wedges it). Only refuse motion into the box; allow sliding back out
                // toward the face it is nearer to, instead of clamping both directions and freezing forever.
                return boxMax - bodyMin <= bodyMax - boxMin ? applied : Math.min(applied, 0);
            }
            double limit = boxMin - bodyMax;
            if (limit < applied) return Math.max(0, limit);
            return applied;
        } else {
            if (boxMin >= bodyMax - COLLISION_EPS) return applied;
            if (boxMax > bodyMin + COLLISION_EPS) {
                return bodyMax - boxMin <= boxMax - bodyMin ? applied : Math.max(applied, 0);
            }
            double limit = boxMax - bodyMin;
            if (limit > applied) return Math.min(0, limit);
            return applied;
        }
    }

    private boolean solid(double x, double y, double z) {
        Instance inst = mp.getInstance();
        if (inst == null) return false;
        net.minestom.server.instance.block.Block b = inst.getBlock((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (b == null || b.air() || b.liquid()) return false;
        Material m = Material.fromBlock(b);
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
            double tps = net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get();
            Vec ev = aimEntity.getVelocity();
            tx = p.x() + ev.x() / tps * 2.0 * leadScale;
            ty = p.y() + h * (0.6 + fracBias * 0.5) + ev.y() / tps * 2.0 * leadScale;
            tz = p.z() + ev.z() / tps * 2.0 * leadScale;
        } else if (aimKind == 2) {
            tx = aimX; ty = aimY; tz = aimZ;
        } else {
            return new float[]{aimYaw, aimPitch};
        }
        float yaw = AIMath.yawTo(eye.getX(), eye.getZ(), tx, tz);
        float pitch = AIMath.pitchTo(eye.getX(), eye.getY(), eye.getZ(), tx, ty, tz);
        return new float[]{yaw, pitch};
    }

    /**
     * The entity under the crosshair by the 1.8 client's rule: the look ray meets its hitbox (grown by 0.1) within
     * three blocks, with no block in front of it. Drops, holograms and ghosts have no hitbox to click.
     */
    private Entity findTargetEntity(double x, double y, double z, float yaw, float pitch) {
        Instance inst = mp.getInstance();
        if (inst == null) return null;
        Location eye = bot.player().getEyeLocation();
        Vector look = AIMath.lookVector(yaw, pitch);
        double best = Math.min(ENTITY_REACH, targetBlockDist);
        net.minestom.server.entity.Entity bestE = null;
        for (net.minestom.server.entity.Entity e : inst.getNearbyEntities(new Pos(x, y, z), 6.0)) {
            if (e == mp || e.isRemoved() || !(e instanceof net.minestom.server.entity.LivingEntity living)) continue;
            if (living.isDead() || living.getEntityType() == net.minestom.server.entity.EntityType.ARMOR_STAND) continue;
            if (e instanceof net.minestom.server.entity.Player p
                    && (p.isFlying() || p.getGameMode() == net.minestom.server.entity.GameMode.SPECTATOR)) continue;
            Pos ep = e.getPosition();
            double half = e.getBoundingBox().width() / 2 + 0.1;
            double t = rayBox(eye.getX() - ep.x(), eye.getY() - ep.y(), eye.getZ() - ep.z(), look,
                    half, e.getBoundingBox().height() + 0.1);
            if (t < best) { best = t; bestE = e; }
        }
        return bestE == null ? null : Entity.of(bestE);
    }

    private static final double ENTITY_REACH = 3.0;

    /** Distance along the ray to the box x,z in [-half, half], y in [-0.1, top]; 0 from inside, MAX_VALUE for a miss. */
    private static double rayBox(double ox, double oy, double oz, Vector look, double half, double top) {
        double[] o = {ox, oy, oz}, l = {look.getX(), look.getY(), look.getZ()};
        double[] lo = {-half, -0.1, -half}, hi = {half, top, half};
        double near = 0, far = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(l[i]) < 1e-9) {
                if (o[i] < lo[i] || o[i] > hi[i]) return Double.MAX_VALUE;
                continue;
            }
            double a = (lo[i] - o[i]) / l[i], b = (hi[i] - o[i]) / l[i];
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
        }
        return near <= far ? near : Double.MAX_VALUE;
    }

    private void findTargetBlock(double x, double y, double z, float yaw, float pitch) {
        targetedBlock = null; targetedFace = null;
        targetBlockDist = Double.MAX_VALUE;
        Location eye = bot.player().getEyeLocation();
        Vector look = AIMath.lookVector(yaw, pitch);
        Instance inst = mp.getInstance();
        if (inst == null) return;
        double ex = eye.getX(), ey = eye.getY(), ez = eye.getZ();
        double lx = look.getX(), ly = look.getY(), lz = look.getZ();
        // Exact voxel traversal (the client's objectMouseOver): step cell by cell to the first collidable block
        // and report the face the ray entered through, not whichever face the nearest sample point happened to be
        // beside. Bridging lives on this: a bridge click must land on the support's travel-side face, and the old
        // 0.2-step sample reported UP for a side hit most of the time, so no bridge block ever went down.
        final double reach = 4.5;
        int bx = (int) Math.floor(ex), by = (int) Math.floor(ey), bz = (int) Math.floor(ez);
        int stepX = lx > 0 ? 1 : (lx < 0 ? -1 : 0);
        int stepY = ly > 0 ? 1 : (ly < 0 ? -1 : 0);
        int stepZ = lz > 0 ? 1 : (lz < 0 ? -1 : 0);
        double tDeltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0 / lx);
        double tDeltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0 / ly);
        double tDeltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0 / lz);
        double tMaxX = stepX == 0 ? Double.MAX_VALUE : (stepX > 0 ? (bx + 1 - ex) : (ex - bx)) * tDeltaX;
        double tMaxY = stepY == 0 ? Double.MAX_VALUE : (stepY > 0 ? (by + 1 - ey) : (ey - by)) * tDeltaY;
        double tMaxZ = stepZ == 0 ? Double.MAX_VALUE : (stepZ > 0 ? (bz + 1 - ez) : (ez - bz)) * tDeltaZ;
        BlockFace face;
        double t;
        if (solidAt(inst, bx, by, bz)) {
            // eye inside a block: treat as the top face of that cell
            face = BlockFace.UP; t = 0;
        } else {
            face = null; t = 0;
            while (true) {
                if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                    t = tMaxX;
                    if (t > reach) return;
                    bx += stepX; tMaxX += tDeltaX;
                    face = stepX > 0 ? BlockFace.WEST : BlockFace.EAST;
                } else if (tMaxY <= tMaxZ) {
                    t = tMaxY;
                    if (t > reach) return;
                    by += stepY; tMaxY += tDeltaY;
                    face = stepY > 0 ? BlockFace.DOWN : BlockFace.UP;
                } else {
                    t = tMaxZ;
                    if (t > reach) return;
                    bz += stepZ; tMaxZ += tDeltaZ;
                    face = stepZ > 0 ? BlockFace.NORTH : BlockFace.SOUTH;
                }
                if (solidAt(inst, bx, by, bz)) break;
            }
        }
        targetedBlock = new Block(bot.player().getWorld(), bx, by, bz);
        targetedFace = face;
        targetBlockDist = t;
        targetHitX = ex + lx * t;
        targetHitY = ey + ly * t;
        targetHitZ = ez + lz * t;
    }

    private static boolean solidAt(Instance inst, int bx, int by, int bz) {
        net.minestom.server.instance.block.Block b = inst.getBlock(bx, by, bz);
        return b != null && !b.air() && !b.liquid() && Material.fromBlock(b).isSolid();
    }
}
