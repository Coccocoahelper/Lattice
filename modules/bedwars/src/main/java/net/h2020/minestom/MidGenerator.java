package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * A mid-map diamond or emerald generator, ported from the Bukkit {@code world.Generator}.
 *
 * <p>Same 2020 schedule: Diamond Tier I/II/III every 30/23/12 s, Emerald every 65/50/30 s, caps 4/8 and 2/5
 * items lying on the pad (solo/doubles vs 3s/4s). Drops real Minestom {@link ItemEntity}s with the forge's
 * pickup delay.
 */
public final class MidGenerator {

    public enum Kind {
        DIAMOND(Material.DIAMOND, new int[]{30, 23, 12}, 4, 8, "Diamond"),
        EMERALD(Material.EMERALD, new int[]{65, 50, 30}, 2, 5, "Emerald");

        public final Material drop;
        public final int[] intervals;
        public final int cap, bigCap;
        public final String label;

        Kind(Material drop, int[] intervals, int cap, int bigCap, String label) {
            this.drop = drop;
            this.intervals = intervals;
            this.cap = cap;
            this.bigCap = bigCap;
            this.label = label;
        }
    }

    private final Kind kind;
    private final Pos at;
    private final int cap;
    private int tier = 1;
    private int secondsLeft;
    /** The three floating lines over the pad: "Tier II", "Diamond", "Spawns in 12 seconds!" (Bukkit Generator). */
    private net.h2020.api.npc.Hologram holo;
    private final List<String> holoLines = new ArrayList<String>();
    /** The spinning, bobbing block over the pad (Bukkit Generator armor-stand display). */
    private Entity display;
    private double angle;
    private final double phase = Math.random() * Math.PI * 2;

    public MidGenerator(Kind kind, Pos at, boolean bigMode) {
        this.kind = kind;
        this.at = at;
        this.cap = bigMode ? kind.bigCap : kind.cap;
        this.secondsLeft = kind.intervals[0];
    }

    public Kind kind() { return kind; }
    public Pos position() { return at; }
    public int tier() { return tier; }
    public int secondsLeft() { return secondsLeft; }
    public int cap() { return cap; }

    /** Put the 2020 display up over the generator pad (three hologram lines, top line first). */
    public void attach(Instance instance) {
        if (holo != null || instance == null) return;
        holoLines.clear();
        holoLines.add(tierText());
        holoLines.add(kind == Kind.DIAMOND ? "\u00a7b\u00a7lDiamond" : "\u00a72\u00a7lEmerald");
        holoLines.add(timerText());
        holo = new net.h2020.api.npc.Hologram(instance, at.add(0, 3.45, 0), holoLines);
        for (Player p : instance.getPlayers()) holo.show(p);
        try {
            Entity d = new Entity(net.minestom.server.entity.EntityType.BLOCK_DISPLAY);
            d.editEntityMeta(net.minestom.server.entity.metadata.display.BlockDisplayMeta.class, m -> {
                m.setBlockState(kind == Kind.DIAMOND
                        ? net.minestom.server.instance.block.Block.DIAMOND_BLOCK
                        : net.minestom.server.instance.block.Block.EMERALD_BLOCK);
                m.setScale(new net.minestom.server.coordinate.Vec(SIZE, SIZE, SIZE));
                turn(m, 0);
            });
            d.setNoGravity(true);
            d.setHasPhysics(false);
            d.setInstance(instance, at.add(0, 0.9, 0));
            display = d;
        } catch (Throwable ignored) { }
    }

    private static final double SIZE = 0.6;

    /** A block display hangs from its corner, so a turn also has to move it to keep the middle over the pad. */
    private static void turn(net.minestom.server.entity.metadata.display.BlockDisplayMeta m, double angle) {
        m.setLeftRotation(new float[]{0f, (float) Math.sin(angle / 2.0), 0f, (float) Math.cos(angle / 2.0)});
        double h = SIZE / 2, sin = Math.sin(angle), cos = Math.cos(angle);
        m.setTranslation(new net.minestom.server.coordinate.Vec(-(h * cos + h * sin), 0, -(h * cos - h * sin)));
    }

    /** Spin/bob the block over the pad, once per playing tick (Bukkit Generator.animate). */
    public void animate(long tick) {
        if (display == null || display.isRemoved()) return;
        angle += 0.06 + 0.05 * Math.sin(tick / 30.0 + phase);
        double bob = Math.sin(tick / 18.0 + phase) * 0.18;
        try {
            display.editEntityMeta(net.minestom.server.entity.metadata.display.BlockDisplayMeta.class,
                    m -> turn(m, angle));
            display.teleport(at.add(0, 0.9 + bob, 0));
        } catch (Throwable ignored) { }
    }

    /** Show this generator's floating text to a player who just joined the game. */
    public void show(Player p) {
        if (holo != null && p != null) holo.show(p);
    }

    public List<String> holoLines() { return new ArrayList<String>(holoLines); }
    public net.h2020.api.npc.Hologram hologram() { return holo; }

    public void removeHologram() {
        if (holo != null) { holo.remove(); holo = null; }
        if (display != null) { if (!display.isRemoved()) display.remove(); display = null; }
    }

    private String tierText() {
        return "\u00a7eTier \u00a7c" + (tier == 1 ? "I" : tier == 2 ? "II" : "III");
    }

    private String timerText() {
        return "\u00a7eSpawns in \u00a7c" + secondsLeft + "\u00a7e"
                + (secondsLeft == 1 ? " second!" : " seconds!");
    }

    private void updateHolo(int line, String text) {
        if (line >= holoLines.size()) return;
        if (text.equals(holoLines.get(line))) return;
        holoLines.set(line, text);
        if (holo != null) holo.setLine(line, text, java.util.Collections.<Player>emptyList());
    }

    public void setTier(int t) {
        tier = Math.max(1, Math.min(3, t));
        int interval = kind.intervals[tier - 1];
        if (secondsLeft > interval) secondsLeft = interval;
        updateHolo(0, tierText());
        updateHolo(2, timerText());
    }

    /** Called once per playing second: count down, drop when it hits zero. */
    public void second(Instance instance) {
        secondsLeft--;
        if (secondsLeft <= 0) {
            spawn(instance);
            secondsLeft = kind.intervals[tier - 1];
        }
        updateHolo(2, timerText());
    }

    /** How many of this generator's items are already lying on the pad. */
    public int present(Instance instance) {
        int present = 0;
        for (Entity e : instance.getNearbyEntities(at, 2.0)) {
            if (!(e instanceof ItemEntity item)) continue;
            ItemStack s = item.getItemStack();
            if (s.material() == kind.drop) present += s.amount();
        }
        return present;
    }

    private void spawn(Instance instance) {
        int present = present(instance);
        if (present >= cap) return;
        int give = Math.min(1, cap - present);
        ItemEntity item = new ItemEntity(ItemStack.of(kind.drop, give));
        item.setPickupDelay(Duration.ofMillis(500));
        item.setInstance(instance, at.add(0, 0.25, 0));
    }
}
