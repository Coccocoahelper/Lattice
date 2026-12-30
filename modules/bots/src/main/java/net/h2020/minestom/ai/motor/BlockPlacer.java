package net.h2020.minestom.ai.motor;

import net.h2020.minestom.ai.api.stats.CombatStats;
import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.BotContext;
import net.h2020.minestom.ai.inv.Inv;
import net.h2020.minestom.ai.util.AIMath;
import net.h2020.minestom.ai.world.Shape;
import net.h2020.minestom.ai.world.WorldView;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.block.BlockFace;
import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.LivingEntity;

/**
 * Places one block into a target cell like a player: pick a visible support face in reach, hold a block, move the
 * crosshair onto that face (PRECISE), right-click only when the client's ray actually hits that face, verify.
 */
public final class BlockPlacer {
    public enum Result { RUNNING, DONE, FAILED }

    private static final BlockFace[] FACES = {BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST, BlockFace.UP};

    private final BotContext ctx;
    private int tx, ty, tz;
    private Inv.Pred blockPred = Inv.BLOCK;
    private int ticks, clicks, aimWait;
    /** Shift was requested on an earlier tick, so the click can go out with it held. */
    private boolean sneakHeld;
    /** Per bot: tick of its last placed block, so the cadence metric is that bot's own gap, not the server's. */
    private static final java.util.Map<java.util.UUID, Long> LAST_PLACE =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, Long>();
    /** Cells to place straight after this one, in order: one decision, many blocks. */
    private final java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<int[]>();
    /** Tick at which the last click's cell is checked: a click is not a placement until the block is there. */
    private long verifyAt = -1;
    /** The cell whose click is being verified; the placer may already be working on the next one when that happens. */
    private int verifyX, verifyY, verifyZ;
    private double lastX, lastZ;
    private static final java.util.concurrent.atomic.AtomicInteger PLACE_LOG = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile long lastLogMs;
    private Block support;
    private BlockFace face;
    /** The current support is interactive (bed/chest): the click has to be made while sneaking. */
    private boolean sneakFor;
    /** Ladders and other non-solid items may go in a cell our own body covers; a block may not. */
    private boolean ignoreEntities;
    private Location aimPoint;
    private boolean active;
    private boolean needSight;
    /** Refuse beds and chests as support: place through a solid neighbour instead of clicking the interactive block. */
    private boolean avoidInteractive;
    /** Why the last placement gave up, for a brain that has to explain itself in the log. */
    private String lastFailure = "?";
    /**
     * What the client's crosshair was on when the click went out. A refused click is otherwise indistinguishable from
     * a click on the right face that the server ignored, and the two need completely different fixes.
     */
    private String lastHit = "-";

    public String lastFailure() { return lastFailure; }
    private int hiddenTicks;
    /** Aim profile for the placement: PRECISE for measured building, FLICK for the placements made inside a fight. */
    private boolean fast;

    public BlockPlacer(BotContext ctx) { this.ctx = ctx; }

    private int supportTries;
    private final java.util.Set<Long> triedFaces = new java.util.HashSet<Long>();

    public void start(int x, int y, int z, Inv.Pred blocks) {
        blockPred = blocks == null ? Inv.BLOCK : blocks;
        queue.clear();
        beginCell(x, y, z);
    }

    /** Put a cell behind the current one: it is placed the moment this one lands, without a tick in between. */
    public void queue(int x, int y, int z) { queue.add(new int[]{x, y, z}); }

    public int queued() { return queue.size(); }

    /** Start one cell of a build: everything a placement needs reset, but not the queue behind it. */
    private void beginCell(int x, int y, int z) {
        tx = x; ty = y; tz = z;
        ticks = 0; clicks = 0; support = null; face = null; aimPoint = null; active = true; sneakHeld = false;
        aimWait = 0; hiddenTicks = 0;
        // These belong to one cell, not to the placer: a face blacklisted while filling one block, and the three
        // face retries it took, were following every later cell around. After the third cell the placer would fail
        // a cell instead of trying another face, and a face that was hidden once was hidden for the rest of the
        // run - which is how the roof cells went from placeable to nosupport half a minute in.
        triedFaces.clear();
        supportTries = 0;
    }

    public boolean active() { return active; }

    /** Only use support faces the eye can see, and give a hidden cell up fast instead of staring at it. */
    public void setNeedSight(boolean v) { needSight = v; }

    /**
     * Do not place against a bed or a chest. A cell whose only neighbour is a bed is then placed through a solid block
     * put there first - which is how a player builds a roof over a bed without opening it.
     */
    public void setAvoidInteractive(boolean v) { avoidInteractive = v; }

    boolean avoidInteractive() { return avoidInteractive; }

    /**
     * In a fight a placement has about a third of a second to land, so the crosshair goes there in one movement
     * (FLICK) and the click does not wait for the aim to settle: the client's own ray on the face is the gate, and it
     * is the same check that would have been made after the wait anyway.
     */
    public void setFast(boolean v) { fast = v; }

    /**
     * How long one block may take. With an enemy in front the default three seconds of holding the crosshair on a spot
     * are a free kill: a placement that does not land at once is dropped there, and so is one into a cell somebody
     * stands in.
     */
    public void setPatience(int ticks) { patience = ticks; }

    private int patience = 60;

    public void setIgnoreEntities(boolean v) { ignoreEntities = v; }

    public static boolean interactable(Material m) {
        switch (m) {
            case BED_BLOCK: case CHEST: case TRAPPED_CHEST: case ENDER_CHEST: case WORKBENCH: case FURNACE:
            case BURNING_FURNACE: case ENCHANTMENT_TABLE: case ANVIL: case BREWING_STAND: case WOODEN_DOOR:
            case TRAP_DOOR: case FENCE_GATE: case LEVER: case STONE_BUTTON: case WOOD_BUTTON: case BEACON:
            case HOPPER: case DISPENSER: case DROPPER: case NOTE_BLOCK: case JUKEBOX: case CAKE_BLOCK:
            case DIODE_BLOCK_OFF: case DIODE_BLOCK_ON: case IRON_TRAPDOOR: case TNT: case COMMAND:
                return true;
            default:
                return false;
        }
    }

    /** Best support block + face for placing into (x,y,z) from the eye, or null. Result[0]=Block, [1]=BlockFace. */
    public static Object[] findSupport(WorldView wv, int x, int y, int z, Location eye, double reach) {
        return findSupport(wv, x, y, z, eye, reach, false);
    }

    /**
     * As above; with {@code needSight} only faces the eye can actually see count (blocks placed a moment ago hide
     * the floor behind them), and Result[2] is a visible point on that face to aim at.
     */
    public static Object[] findSupport(WorldView wv, int x, int y, int z, Location eye, double reach, boolean needSight) {
        return findSupport(wv, x, y, z, eye, reach, needSight, null);
    }

    /**
     * @param avoid packed (block, face) pairs already tried for this cell: a face that failed once (occluded, out of
     *              the aim model's reach) will fail again, and re-picking it is why a placement could burn its whole
     *              timeout choosing the same corner
     */
    public static Object[] findSupport(WorldView wv, int x, int y, int z, Location eye, double reach, boolean needSight,
                                       java.util.Set<Long> avoid) {
        return findSupport(wv, x, y, z, eye, reach, needSight, avoid, false);
    }

    public static Object[] findSupport(WorldView wv, int x, int y, int z, Location eye, double reach, boolean needSight,
                                       java.util.Set<Long> avoid, boolean avoidInteractive) {
        Object[] best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockFace f : FACES) {
            // support is the neighbour opposite to f: clicking support's face f places into (x,y,z)
            int sx = x - f.getModX(), sy = y - f.getModY(), sz = z - f.getModZ();
            byte s = wv.shape(sx, sy, sz);
            if (s != Shape.FULL && s != Shape.HIGH && s != Shape.LOW) continue;
            Material m = wv.type(sx, sy, sz);
            // an interactive support (a bed, a chest) is placeable while sneaking - right-clicking it without shift
            // opens it instead, which is why the blocks on top of the bed were never going down
            boolean sneakFor = interactable(m);
            if (sneakFor && avoidInteractive) continue;      // the caller wants a solid face, not the bed's
            double hx = sx + 0.5 + f.getModX() * 0.5, hy = sy + 0.5 + f.getModY() * 0.5, hz = sz + 0.5 + f.getModZ() * 0.5;
            if (s == Shape.LOW && f == BlockFace.UP) hy = sy + wv.height(sx, sy, sz);
            // must face the eye
            double ex = eye.getX() - hx, ey = eye.getY() - hy, ez = eye.getZ() - hz;
            double dot = ex * f.getModX() + ey * f.getModY() + ez * f.getModZ();
            if (dot <= 0.05) continue;
            double d = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (d > reach) continue;
            long key = packFace(sx, sy, sz, f);
            if (avoid != null && avoid.contains(key)) continue;
            // how far the hand has to travel: a face behind the head costs a full turn, and the turn is what the
            // aim model cannot finish inside the placement's patience
            double yawRad = Math.toRadians(eye.getYaw()), pitchRad = Math.toRadians(eye.getPitch());
            double lx = -Math.sin(yawRad) * Math.cos(pitchRad), ly = -Math.sin(pitchRad), lz = Math.cos(yawRad) * Math.cos(pitchRad);
            double align = lx * f.getModX() + ly * f.getModY() + lz * f.getModZ();      // 1 = dead ahead, -1 = behind
            double turnCost = (1.0 - align) * 1.6;                                      // up to 3.2 blocks of "cost"
            double score = d + turnCost - dot * 0.3 + (f == BlockFace.DOWN ? 1.5 : 0);
            if (score < bestScore) {
                Location seen = null;
                if (needSight) {
                    seen = visiblePoint(wv, eye, sx, sy, sz, f, hy - (sy + 0.5 + f.getModY() * 0.5));
                    if (seen == null) continue;
                }
                bestScore = score;
                best = new Object[]{eye.getWorld().getBlockAt(sx, sy, sz), f, seen, sneakFor};
            }
        }
        return best;
    }

    /** Pack a block coordinate and face index into one long, for the avoid set. */
    private static long packFace(int x, int y, int z, BlockFace f) {
        int fi = f.ordinal() & 7;
        long h = ((long) (x & 0x3FFFFFF) << 38) ^ ((long) (y & 0xFFF) << 26) ^ ((long) (z & 0x3FFFFFF) << 1);
        return h | fi;
    }

    private static final double[][] FACE_SAMPLES = {{0, 0}, {0.3, 0.3}, {-0.3, 0.3}, {0.3, -0.3}, {-0.3, -0.3}};

    /** A point on face f of block (sx,sy,sz) with a clear line from the eye, or null when the face is hidden. */
    private static Location visiblePoint(WorldView wv, Location eye, int sx, int sy, int sz, BlockFace f, double yAdj) {
        for (double[] o : FACE_SAMPLES) {
            double px = sx + 0.5 + f.getModX() * 0.5, py = sy + 0.5 + f.getModY() * 0.5 + yAdj, pz = sz + 0.5 + f.getModZ() * 0.5;
            if (f.getModX() != 0) { py += o[0]; pz += o[1]; }
            else if (f.getModY() != 0) { px += o[0]; pz += o[1]; }
            else { px += o[0]; py += o[1]; }
            // end a hair outside the face so the trace stops in the (empty) target cell, not in the support itself
            double ex = px + f.getModX() * 0.02, ey = py + f.getModY() * 0.02, ez = pz + f.getModZ() * 0.02;
            if (clearLine(wv, eye.getX(), eye.getY(), eye.getZ(), ex, ey, ez)) {
                return new Location(eye.getWorld(), px, py, pz);
            }
        }
        return null;
    }

    /**
     * The crosshair's view: any collidable cell on the way (beds, slabs, ladders, not just full cubes) catches the
     * ray, so partial blocks count as blocking. The start (eye) and end cells are not checked.
     */
    private static boolean clearLine(WorldView wv, double x0, double y0, double z0, double x1, double y1, double z1) {
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-6) return true;
        dx /= len; dy /= len; dz /= len;
        int x = (int) Math.floor(x0), y = (int) Math.floor(y0), z = (int) Math.floor(z0);
        int ex = (int) Math.floor(x1), ey = (int) Math.floor(y1), ez = (int) Math.floor(z1);
        int stx = dx > 0 ? 1 : -1, sty = dy > 0 ? 1 : -1, stz = dz > 0 ? 1 : -1;
        double tdx = dx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
        double tdy = dy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
        double tdz = dz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
        double tmx = dx == 0 ? Double.MAX_VALUE : ((stx > 0 ? (x + 1 - x0) : (x0 - x)) * tdx);
        double tmy = dy == 0 ? Double.MAX_VALUE : ((sty > 0 ? (y + 1 - y0) : (y0 - y)) * tdy);
        double tmz = dz == 0 ? Double.MAX_VALUE : ((stz > 0 ? (z + 1 - z0) : (z0 - z)) * tdz);
        for (int steps = 0; steps < 32; steps++) {
            if (x == ex && y == ey && z == ez) return true;
            if (tmx < tmy && tmx < tmz) { if (tmx > len) return true; x += stx; tmx += tdx; }
            else if (tmy < tmz) { if (tmy > len) return true; y += sty; tmy += tdy; }
            else { if (tmz > len) return true; z += stz; tmz += tdz; }
            if (x == ex && y == ey && z == ez) return true;
            byte sh = wv.shape(x, y, z);
            if (sh != Shape.OPEN && sh != Shape.WATER) return false;
        }
        return true;
    }

    /** Cell is free of entity bounding boxes (players would block the placement). */
    public static boolean cellFree(Location cellCorner) { return cellFree(cellCorner, null); }

    /**
     * Would our own body be inside this cell?
     *
     * <p>A 0.6-wide, 1.8-tall box against the cell's cube. The wider overlap test was tried and measured worse
     * (verified 29% against 40%), so the strict form stays: a placement that grazes the body is refused by the server
     * anyway, and accepting it only wastes the click.
     */
    private boolean bodyCovers(int x, int y, int z) {
        Location p = ctx.pos();
        double minX = p.getX() - 0.3, maxX = p.getX() + 0.3;
        double minY = p.getY(), maxY = p.getY() + 1.8;
        double minZ = p.getZ() - 0.3, maxZ = p.getZ() + 0.3;
        return maxX > x && minX < x + 1 && maxY > y && minY < y + 1 && maxZ > z && minZ < z + 1;
    }

    /** Ladders, torches and the like may share a cell with a body; solid blocks may not. */
    private boolean isNonSolidHeld() {
        net.h2020.minestom.ai.compat.inventory.ItemStack held = ctx.player == null ? null : ctx.player.getItemInHand();
        return held != null && !held.getType().isSolid();
    }

    /**
     * @param self the placer's own body: standing beside the cell you are filling is normal, and counting yourself as
     *             an obstruction is what made a wall placement wait out its whole timeout
     */
    public static boolean cellFree(Location cellCorner, Entity self) {
        for (Entity e : cellCorner.getWorld().getNearbyEntities(cellCorner.clone().add(0.5, 0.5, 0.5), 1.4, 1.6, 1.4)) {
            if (!(e instanceof LivingEntity)) continue;
            if (self != null && e.getUniqueId().equals(self.getUniqueId())) continue;
            Location l = e.getLocation();
            double minX = l.getX() - 0.3, maxX = l.getX() + 0.3, minY = l.getY(), maxY = l.getY() + 1.8;
            double minZ = l.getZ() - 0.3, maxZ = l.getZ() + 0.3;
            if (maxX > cellCorner.getX() && minX < cellCorner.getX() + 1 && maxY > cellCorner.getY() && minY < cellCorner.getY() + 1
                    && maxZ > cellCorner.getZ() && minZ < cellCorner.getZ() + 1) return false;
        }
        return true;
    }

    public Result tick() {

        // A click that the server refused still looks like success from here, so every click is checked three ticks
        // later. This is also the diagnostic for blocks landing in the wrong cell: it prints what was asked for and
        // whether it arrived.
        if (verifyAt > 0 && ctx.tick >= verifyAt) {
            verifyAt = -1;
            boolean there = !net.h2020.minestom.ai.world.Shape.passable(ctx.world().shape(verifyX, verifyY, verifyZ));
            net.h2020.minestom.ai.api.stats.CombatStats.inc(there ? "place.verified" : "place.miss");
            int nth = PLACE_LOG.incrementAndGet();
            long nowMs = System.currentTimeMillis();
            if (!there || nth <= 40 || nowMs - lastLogMs > 2000) {
                lastLogMs = nowMs;
                net.h2020.minestom.ai.compat.Bukkit.getLogger().info("[place] want " + verifyX + "," + verifyY + "," + verifyZ
                        + (there ? "  ok" : "  MISS  body " + (int) Math.floor(ctx.pos().getX()) + ","
                        + (int) Math.floor(ctx.pos().getY()) + "," + (int) Math.floor(ctx.pos().getZ()))
                        + "  hit " + lastHit);
            }
        }
        if (!active) return Result.FAILED;
        ticks++;
        WorldView wv = ctx.world();
        if (!Shape.passable(wv.shape(tx, ty, tz))) {
            if (queue.isEmpty()) {
                active = false;
                return Result.DONE;
            }
            // the next block of the same build: no task decision, no gap. This is the difference between a defence
            // that goes up as a wall and one that goes up a block per decision.
            int[] next = queue.poll();
            net.h2020.minestom.ai.api.stats.CombatStats.inc("place.batch");
            beginCell(next[0], next[1], next[2]);
        }
        if (ticks > patience) {
            active = false;
            // Say what the placer was aiming at and what the crosshair was on. A bare "timeout" cannot tell an
            // occluded support from a click the server ignored, and late in a long run those are the only failures.
            lastFailure = "timeout sup=" + (support == null ? "-" : support.getType() + "@" + support.getX() + ","
                    + support.getY() + "," + support.getZ() + ":" + face)
                    + " aim=" + (aimPoint == null ? "-" : String.format("%.2f,%.2f,%.2f",
                            aimPoint.getX(), aimPoint.getY(), aimPoint.getZ()))
                    + " hit=" + lastHit;
            net.h2020.minestom.ai.api.stats.CombatStats.inc("place.fail.timeout");
            return Result.FAILED;
        }
        if (!Inv.equip(ctx.player, ctx.c, blockPred, 1)) {
            if (!Inv.has(ctx.player, blockPred)) { active = false; net.h2020.minestom.ai.api.stats.CombatStats.inc("place.fail.material"); return Result.FAILED; }
            return Result.RUNNING;
        }
        // Never click with the wrong block in hand: a placement is the item in hand, and a queued cell inherits the
        // batch's block, so one bad equip fills a cell with a material the drill will not accept - and a wrong block
        // in a target cell is never taken out again.
        if (!Inv.holding(ctx.player, blockPred)) return Result.RUNNING;
        // refuse to click into our own body: the server will not place it, and the refusal is indistinguishable from
        // a reach problem three ticks later. A ladder may go in a cell we occupy; a block may not.
        if (!ignoreEntities && !isNonSolidHeld() && bodyCovers(tx, ty, tz)) {
            net.h2020.minestom.ai.api.stats.CombatStats.inc("place.skip.ownbody");
            active = false;
            lastFailure = "ownbody";
            return Result.FAILED;
        }
        Location eye = ctx.eye();
        if (support == null || ticks % (fast ? 3 : 4) == 0) {
            Object[] s = findSupport(wv, tx, ty, tz, eye, 4.4, needSight, triedFaces, avoidInteractive);
            if (s == null) { active = false; lastFailure = "nosupport"; net.h2020.minestom.ai.api.stats.CombatStats.inc("place.fail.nosupport"); return Result.FAILED; }
            Block nb = (Block) s[0];
            BlockFace nf = (BlockFace) s[1];
            sneakFor = s.length > 3 && Boolean.TRUE.equals(s[3]);
            if (support == null || !nb.equals(support) || nf != face) {
                support = nb; face = nf;
                double jx = (ctx.rng.nextDouble() - 0.5) * 0.5, jy = (ctx.rng.nextDouble() - 0.5) * 0.5, jz = (ctx.rng.nextDouble() - 0.5) * 0.5;
                if (face.getModX() != 0) jx = 0;
                if (face.getModY() != 0) jy = 0;
                if (face.getModZ() != 0) jz = 0;
                aimPoint = s[2] != null ? (Location) s[2] : new Location(eye.getWorld(), support.getX() + 0.5 + face.getModX() * 0.5 + jx,
                        support.getY() + 0.5 + face.getModY() * 0.5 + jy, support.getZ() + 0.5 + face.getModZ() * 0.5 + jz);
                aimWait = 0;
            }
        }
        ctx.motor.aimPoint(Motor.P_TASK, aimPoint, fast ? AimIntent.FLICK : AimIntent.PRECISE,
                fast ? 0.55 : 0.26);
        aimWait++;
        if (!ignoreEntities && !cellFree(new Location(eye.getWorld(), tx, ty, tz), ctx.player)) {
            if (patience >= 60 || ticks <= 4) return Result.RUNNING;
            active = false;
            lastFailure = "occupied";
            net.h2020.minestom.ai.api.stats.CombatStats.inc("place.fail.occupied");
            return Result.FAILED;
        }
        Block tb = ctx.c.targetedBlock();
        BlockFace tf = ctx.c.targetedFace();
        // What matters is only that the click fills the cell we want. Demanding the client's ray land on the exact
        // support and face this side picked made a pocket impossible: a cell at your own feet has one floodlit
        // support (the floor's top face) and the ray came back on a different-but-equivalent face every tick, so the
        // placer waited out sixty ticks and gave up. Accept any face whose neighbour is the target.
        boolean fillsTarget = tb != null && tf != null
                && tb.getX() + tf.getModX() == tx && tb.getY() + tf.getModY() == ty && tb.getZ() + tf.getModZ() == tz;
        if (fillsTarget) {
            // the block actually under the crosshair decides whether shift is needed, not the one we hoped for
            sneakFor = interactable(tb.getType());
            // Placing against a bed or a chest only works while crouched: without shift the client would open it.
            // The sneak flag is cleared at the start of every tick, so "still sneaking?" can never be true on the
            // next tick - the placer asked for shift, was told no, and asked again for ever. Measured: every cell
            // whose only support was the bed stayed empty (0,66,0 and 1,66,0 in the drill). Hold it for one tick,
            // then click with it held.
            // Sneak and click in the SAME tick. Waiting a tick was the bug, not the fix: the motor clears its sneak
            // flag at the start of every tick, so the click that followed went out with shift released - right-click
            // on a bed, which opens it. Measured: the two roof cells over the bed were the only two never placed.
            if (sneakFor) ctx.motor.sneak(true);
            else sneakHeld = false;
            lastHit = tb.getX() + "," + tb.getY() + "," + tb.getZ() + " " + tf + (sneakFor ? " sneak" : "");
            ctx.c.rightClick();
            verifyAt = ctx.tick + 3L; verifyX = tx; verifyY = ty; verifyZ = tz;
            net.h2020.minestom.ai.api.stats.CombatStats.inc("place.ok");
            // how long this block waited behind the last one: the number "fewer ticks between placements" means
            java.util.UUID who = ctx.player.getUniqueId();
            Long prev = LAST_PLACE.put(who, ctx.tick);
            if (prev != null && ctx.tick > prev) {
                long gap = ctx.tick - prev;
                net.h2020.minestom.ai.api.stats.CombatStats.add("place.gap.sum", gap);
                net.h2020.minestom.ai.api.stats.CombatStats.inc("place.gap.n");
                if (gap <= 3) net.h2020.minestom.ai.api.stats.CombatStats.inc("place.gap.chain");
                else net.h2020.minestom.ai.api.stats.CombatStats.inc("place.gap.wait");
            }
            // remember the cell: if it is taken down within three seconds the placement was a miss, not a win
            net.h2020.minestom.ai.ml.PlacementPolicy.notePlaced(
                    ctx.player == null ? null : ctx.player.getUniqueId(),
                    tx, ty, tz, System.currentTimeMillis());
            if (sneakFor) { ctx.motor.sneak(false); net.h2020.minestom.ai.api.stats.CombatStats.inc("place.oninteractive"); }
            clicks++;
            if (clicks > 4) { active = false; net.h2020.minestom.ai.api.stats.CombatStats.inc("place.fail.clicks"); return Result.FAILED; }
        } else if (needSight && aimWait > 3 && ctx.c.aimSettled() && ++hiddenTicks > 14) {
            // A body that keeps walking loses sight of its own build for a moment - the wall it is placing passes a
            // corner, or the shoulder crosses the ray. Eight ticks gave up on that; fourteen rides it out, which is
            // what makes moving and placing compatible instead of a choice between them.
            // the crosshair arrived at the aim point but the client says it is on something else: the face is
            // occluded (usually by the block we just put down). Try another face before calling the cell impossible.
            if (++supportTries < 3) {
                triedFaces.add(packFace(support.getX(), support.getY(), support.getZ(), face));
                support = null;
                aimWait = 0;
                hiddenTicks = 0;
                net.h2020.minestom.ai.api.stats.CombatStats.inc("place.retry.face");
                return Result.RUNNING;
            }
            // The body is moving, so the cell we started on may be behind a shoulder now while another one of the
            // same build is square in the crosshair. Take that one instead of failing the whole build: a player
            // walking a wall places whichever block they are looking at, not the one they planned first.
            int[] swap = pickReachable();
            if (swap != null) {
                net.h2020.minestom.ai.api.stats.CombatStats.inc("place.swap");
                beginCell(swap[0], swap[1], swap[2]);
                return Result.RUNNING;
            }
            active = false;
            net.h2020.minestom.ai.api.stats.CombatStats.inc("place.fail.hidden");
            return Result.FAILED;
        } else if (aimWait > 20) {
            // crosshair never landed (blocked view): try another support next tick
            support = null;
            aimWait = 0;
        }
        return Result.RUNNING;
    }

    public void cancel() { active = false; }

    /** Has the click for this target already gone out? The defence uses it to start the next cell without waiting. */
    public boolean clickedThisTarget() { return clicks > 0; }

    public int targetX() { return tx; }
    public int targetY() { return ty; }
    public int targetZ() { return tz; }

    static double dist(Location a, double x, double y, double z) {
        return Math.sqrt(AIMath.hDistSq(a.getX(), a.getZ(), x, z) + (a.getY() - y) * (a.getY() - y));
    }
    /** A queued cell of this build that can be placed from where the body is now, or null. */
    private int[] pickReachable() {
        if (queue.isEmpty()) return null;
        Block tb = ctx.c.targetedBlock();
        BlockFace tf = ctx.c.targetedFace();
        int[] fallback = null;
        for (int[] c : queue) {
            if (!Shape.passable(ctx.world().shape(c[0], c[1], c[2]))) continue;      // somebody else filled it
            Object[] s = findSupport(ctx.world(), c[0], c[1], c[2], ctx.eye(), 4.4, needSight);
            if (s == null) continue;
            if (fallback == null) fallback = c;
            if (tb != null && tb.equals((Block) s[0]) && tf == (BlockFace) s[1]) return c;  // in the crosshair now
        }
        return fallback;
    }

}
