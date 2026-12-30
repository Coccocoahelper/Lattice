package net.h2020.minestom;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.event.player.PlayerUseItemOnBlockEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.tag.Tag;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Water and lava from a bucket flow with the 1.8 rules: down first, else up to seven blocks (lava three) towards the
 * nearest drop, two sources of water make a third, water turns lava to stone, and what has no source dries up. Only what
 * was poured in a game; the rivers of a map stay as they were built.
 */
public final class Liquids {

    private static final Tag<Liquids> OF = Tag.Transient("lattice:liquids");
    private static final Tag<Long> POURED = Tag.Long("lattice:poured").defaultValue(0L);
    private static final int WATER_TICKS = 5, LAVA_TICKS = 30, SETTLED = 4, MOST = 4000, FALLING = 8;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** One kind of liquid: its cells and their level, 0 for a source, 1 to 7 for how far it flowed, 8 for falling. */
    private static final class Kind {
        final Block block;
        final int step;
        Map<BlockVec, Integer> cells = new HashMap<>();
        int still;
        Kind(Block block, int step) { this.block = block; this.step = step; }
    }

    private final Instance world;
    private final Kind water = new Kind(Block.WATER, 1), lava = new Kind(Block.LAVA, 2);
    private boolean running;
    private long ticks;

    private Liquids(Instance world) { this.world = world; }

    static void install(EventNode<Event> events, Games games) {
        // a client aims an empty bucket at the liquid but names the block behind it, or none
        events.addListener(PlayerUseItemOnBlockEvent.class, event -> fill(games, event.getPlayer(), event.getItemStack()));
        events.addListener(PlayerUseItemEvent.class, event -> fill(games, event.getPlayer(), event.getItemStack()));
    }

    /** A bucket was emptied here. */
    static void pour(Player by, Instance world, BlockVec at, boolean lava) {
        by.setTag(POURED, world.getWorldAge());
        Liquids l = world.getTag(OF);
        if (l == null) world.setTag(OF, l = new Liquids(world));
        l.source(at, lava);
    }

    /** Take one full bucket out of the hand and leave an empty one, or nothing where the game uses buckets up. */
    static void emptied(Player p, boolean keep) {
        if (p.getGameMode() == GameMode.CREATIVE) return;
        ItemStack left = p.getItemInMainHand().consume(1), bucket = ItemStack.of(Material.BUCKET);
        if (!keep || !left.isAir()) p.setItemInMainHand(left); else p.setItemInMainHand(bucket);
        if (keep && !left.isAir()) p.getInventory().addItemStack(bucket);
    }

    private static void fill(Games games, Player p, ItemStack used) {
        Instance world = p.getInstance();
        if (used.material() != Material.BUCKET || world == null || !(games.gameAt(world) instanceof LatticeGame game)
                || !game.keepsBuckets() || world.getWorldAge() - p.getTag(POURED) < 4) return; // the click that poured it
        Pos from = p.getPosition().add(0, p.getEyeHeight(), 0);
        Vec look = from.direction();
        BlockVec last = null;
        for (double d = 0; d <= 5; d += 0.05) {
            BlockVec at = new BlockVec((int) Math.floor(from.x() + look.x() * d), (int) Math.floor(from.y() + look.y() * d), (int) Math.floor(from.z() + look.z() * d));
            if (at.equals(last)) continue;
            last = at;
            if (!world.isChunkLoaded(at.blockX() >> 4, at.blockZ() >> 4)) return;
            Block b = world.getBlock(at);
            if (b.liquid() && "0".equals(b.getProperty("level"))) {
                if (game.placeDenial(p, at, Block.AIR) != null) return;
                p.setTag(POURED, world.getWorldAge());
                world.setBlock(at, Block.AIR);
                ItemStack full = ItemStack.of(b.compare(Block.LAVA) ? Material.LAVA_BUCKET : Material.WATER_BUCKET);
                if (p.getGameMode() == GameMode.CREATIVE) return;
                ItemStack rest = p.getItemInMainHand().consume(1);
                if (rest.isAir()) p.setItemInMainHand(full);
                else { p.setItemInMainHand(rest); if (!p.getInventory().addItemStack(full)) p.dropItem(full); }
                return;
            }
            if (b.solid()) return;
        }
    }

    private synchronized void source(BlockVec at, boolean hot) {
        Kind k = hot ? lava : water;
        k.cells.put(at, 0);
        k.still = 0;
        if (running) return;
        running = true;
        world.scheduler().submitTask(() -> tick() ? TaskSchedule.tick(1) : TaskSchedule.stop());
    }

    private synchronized boolean tick() {
        ticks++;
        tick(water, WATER_TICKS);
        tick(lava, LAVA_TICKS);
        return running = !water.cells.isEmpty() || !lava.cells.isEmpty();
    }

    private void tick(Kind k, int every) {
        // once it lies still it only has to notice what is built or broken around it
        if (k.cells.isEmpty() || ticks % (k.still > SETTLED ? every * 3L : every) != 0) return;
        k.still = step(k) ? 0 : k.still + 1;
    }

    private boolean step(Kind k) {
        boolean changed = k.cells.keySet().removeIf(p -> !world.getBlock(p).compare(k.block));
        Map<BlockVec, Integer> next = new HashMap<>(k.cells);
        for (Map.Entry<BlockVec, Integer> e : k.cells.entrySet()) {
            int is = e.getValue(), be = is == 0 ? 0 : level(k, e.getKey());
            if (be == is) continue;
            changed = true;
            if (be < 0) { next.remove(e.getKey()); world.setBlock(e.getKey(), Block.AIR); }
            else set(k, next, e.getKey(), be);
        }
        for (Map.Entry<BlockVec, Integer> e : new ArrayList<>(next.entrySet())) {
            if (next.size() >= MOST) break;
            BlockVec p = e.getKey(), under = p.add(0, -1, 0);
            int level = e.getValue();
            if (open(under)) { set(k, next, under, FALLING); changed = true; continue; }
            if (level != 0 && !world.getBlock(under).solid()) continue; // runs on into the liquid below
            int out = level >= FALLING ? 1 : level + k.step;
            if (out >= FALLING) continue;
            for (BlockVec q : ways(p)) { set(k, next, q, out); changed = true; }
        }
        k.cells = next;
        return harden() || changed;
    }

    /** What a cell that is no source should be, -1 for dry. */
    private int level(Kind k, BlockVec p) {
        if (k.cells.containsKey(p.add(0, 1, 0))) return FALLING;
        int best = 99, sources = 0;
        for (int[] s : SIDES) {
            Integer of = k.cells.get(p.add(s[0], 0, s[1]));
            if (of == null) continue;
            if (of == 0) sources++;
            best = Math.min(best, (of >= FALLING ? 0 : of) + k.step);
        }
        if (k == water && sources >= 2) {
            BlockVec under = p.add(0, -1, 0);
            if (world.getBlock(under).solid() || k.cells.getOrDefault(under, 1) == 0) return 0;
        }
        return best < FALLING ? best : -1;
    }

    private void set(Kind k, Map<BlockVec, Integer> cells, BlockVec p, int level) {
        cells.put(p, level);
        world.setBlock(p, k.block.withProperty("level", Integer.toString(level)));
    }

    /** The open sides that lead to the nearest drop within four blocks, all open sides when there is none. */
    private List<BlockVec> ways(BlockVec p) {
        List<BlockVec> out = new ArrayList<>(4);
        for (int[] s : SIDES) if (open(p.add(s[0], 0, s[1]))) out.add(p.add(s[0], 0, s[1]));
        if (out.isEmpty()) return out;
        int[] far = new int[4];
        int least = 1000;
        for (int i = 0; i < 4; i++) least = Math.min(least, far[i] = drop(p.add(SIDES[i][0], 0, SIDES[i][1]), i ^ 1, 0));
        out.clear();
        for (int i = 0; i < 4; i++) {
            BlockVec q = p.add(SIDES[i][0], 0, SIDES[i][1]);
            if (far[i] == least && open(q)) out.add(q);
        }
        return out;
    }

    private int drop(BlockVec p, int back, int gone) {
        if (!passes(p)) return 1000;
        if (passes(p.add(0, -1, 0))) return gone;
        if (gone >= 3) return 999;
        int best = 999;
        for (int i = 0; i < 4; i++) if (i != back) best = Math.min(best, drop(p.add(SIDES[i][0], 0, SIDES[i][1]), i ^ 1, gone + 1));
        return best >= 999 ? 999 : best;
    }

    private boolean passes(BlockVec p) {
        if (!inside(p)) return false;
        Block b = world.getBlock(p);
        return b.liquid() || washes(b);
    }

    /** A place it can run into: air, or what a stream washes away. */
    private boolean open(BlockVec p) { return inside(p) && washes(world.getBlock(p)); }

    private static boolean washes(Block b) { return !b.liquid() && (b.air() || b.replaceable() && !b.solid()); }

    private boolean inside(BlockVec p) {
        return p.blockY() >= world.getCachedDimensionType().minY() && world.isChunkLoaded(p.blockX() >> 4, p.blockZ() >> 4);
    }

    /** Lava beside or under water: a source to obsidian, near ones to cobblestone, water under lava to stone. */
    private boolean harden() {
        boolean any = false;
        for (BlockVec p : List.copyOf(water.cells.keySet())) {
            for (int[] s : SIDES) any |= cool(p.add(s[0], 0, s[1]));
            any |= cool(p.add(0, -1, 0));
        }
        for (BlockVec p : List.copyOf(lava.cells.keySet())) {
            boolean wet = wet(p.add(0, 1, 0));
            for (int[] s : SIDES) wet |= wet(p.add(s[0], 0, s[1]));
            if (wet && cool(p)) { any = true; continue; }
            BlockVec under = p.add(0, -1, 0);
            if (wet(under)) { solid(under, Block.STONE); any = true; }
        }
        return any;
    }

    private boolean wet(BlockVec p) { return inside(p) && world.getBlock(p).compare(Block.WATER); }

    private boolean cool(BlockVec p) {
        if (!inside(p)) return false;
        Block b = world.getBlock(p);
        if (!b.compare(Block.LAVA)) return false;
        int level = Integer.parseInt(b.getProperty("level"));
        if (level > 4) return false;
        solid(p, level == 0 ? Block.OBSIDIAN : Block.COBBLESTONE);
        return true;
    }

    private void solid(BlockVec p, Block to) {
        water.cells.remove(p);
        lava.cells.remove(p);
        water.still = lava.still = 0;
        world.setBlock(p, to);
        world.playSound(Sound.sound(Key.key("block.lava.extinguish"), Sound.Source.BLOCK, 0.5f, 2.6f), p.x() + 0.5, p.y() + 0.5, p.z() + 0.5);
    }
}
