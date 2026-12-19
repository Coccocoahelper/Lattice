package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.time.Duration;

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

    public void setTier(int t) {
        tier = Math.max(1, Math.min(3, t));
        int interval = kind.intervals[tier - 1];
        if (secondsLeft > interval) secondsLeft = interval;
    }

    /** Called once per playing second: count down, drop when it hits zero. */
    public void second(Instance instance) {
        secondsLeft--;
        if (secondsLeft <= 0) {
            spawn(instance);
            secondsLeft = kind.intervals[tier - 1];
        }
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
