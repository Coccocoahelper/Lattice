package net.h2020.bedwars.world;

/**
 * Hypixel's generator speed categories, and the forge timing each one means.
 *
 * <p>Every Bed Wars map is authored as Fast, Medium or Slow Iron. It is a property of the MAP, not
 * of the arena's size: Orbit and Amazon are both long maps and one is fast while the other is slow,
 * which is why the category has to come from data rather than be inferred from geometry.
 *
 * <p>The timings are "one iron ingot per N game ticks" at forge level 0. Base values are the
 * documented Hypixel figures: slow iron is one ingot per 2s in Solo/Doubles and per 1.6s in
 * 3s/4s (40 and 32 ticks), and fast iron roughly halves that. Medium sits between, and exists
 * because the wiki uses it as its own value rather than a synonym for slow.
 *
 * <p>Gold and emerald cadences scale with the same factor, so a fast map does not give faster iron
 * while keeping slow gold - that is not what Hypixel does.
 */
public enum GeneratorSpeed {

    /**
     * Fastest: an iron drop every 20 ticks in Solo/Doubles, 16 in 3s/4s, three ingots at a time.
     */
    FAST(20, 16, 3),
    /** Between the two: the value the wiki uses for maps that are neither, two ingots at a time. */
    MEDIUM(30, 24, 2),
    /** Slowest: an iron drop every 40 ticks in Solo/Doubles, 32 in 3s/4s, one ingot at a time. */
    SLOW(40, 32, 1);

    /** Ticks between iron drops at forge level 0, Solo/Doubles. */
    public final int ironTicksSmall;
    /** Ticks between iron drops at forge level 0, 3s/3s/3s/3s and 4s. */
    public final int ironTicksBig;
    /**
     * Ingots per drop.
     *
     * <p>The batch, not the cadence, is what separates one category from the next: a fast map hands over three at a
     * time and a medium map two, so the iron a team can gather in a minute is proportional to the category rather
     * than to a per-drop roll. Slow stays at one, which is the plain Hypixel forge.
     */
    public final int ironPerDrop;

    GeneratorSpeed(int small, int big, int perDrop) {
        this.ironTicksSmall = small;
        this.ironTicksBig = big;
        this.ironPerDrop = perDrop;
    }

    /** Ingots handed over per drop for this category. */
    public int ironPerDrop() { return ironPerDrop; }

    /** Ticks per iron ingot for this game's team count. */
    public int ironTicks(boolean bigMode) {
        return bigMode ? ironTicksBig : ironTicksSmall;
    }

    /**
     * Parse a map.yml / wiki value.
     *
     * <p>Accepts the wiki's own spelling ("Fast Iron", "Slow Iron", "Medium Iron") in any case, and
     * the bare name, so a hand-written field and a scraped one both work. Anything unrecognised
     * returns null rather than defaulting: a map whose speed nobody can read should fall back to the
     * configured default and be visible as unset, not be silently called fast.
     */
    public static GeneratorSpeed parse(String raw) {
        if (raw == null) return null;
        String v = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (v.isEmpty()) return null;
        v = v.replace(" iron", "").replace("_", " ").trim();
        if (v.startsWith("fast")) return FAST;
        if (v.startsWith("medium") || v.startsWith("normal")) return MEDIUM;
        if (v.startsWith("slow")) return SLOW;
        return null;
    }

    /** The value written into map.yml, matching the wiki's wording. */
    public String label() {
        return name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT) + " Iron";
    }
}
