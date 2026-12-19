package net.h2020.minestom;

import java.util.Locale;

/**
 * The Bed Wars generator speed categories and their forge timing.
 *
 * <p>Ported from the Bukkit module unchanged in behaviour: a map is authored Fast, Medium or Slow Iron and that
 * decides how much iron a team forge hands over. Fast is three ingots a drop, Medium two, Slow one, at 20 / 30 / 40
 * ticks per drop in Solo and Doubles (16 / 24 / 32 in 3s and 4s).
 *
 * <p>This is the first piece of game logic the Minestom build owns, and it was chosen because it is pure: no
 * Bukkit types, no world, just the numbers. It is also the shape every later ported rule takes - the values move
 * into the Minestom module, and the Bukkit module keeps its copy until it is cut over.
 */
public enum GeneratorSpeed {

    FAST(20, 16, 3),
    MEDIUM(30, 24, 2),
    SLOW(40, 32, 1);

    /** Ticks between iron drops at forge level 0, Solo and Doubles. */
    public final int ironTicksSmall;
    /** Ticks between iron drops at forge level 0, 3s and 4s. */
    public final int ironTicksBig;
    /** Ingots handed over per drop. */
    public final int ironPerDrop;

    GeneratorSpeed(int small, int big, int perDrop) {
        this.ironTicksSmall = small;
        this.ironTicksBig = big;
        this.ironPerDrop = perDrop;
    }

    /** Ticks per iron drop for this game's team count. */
    public int ironTicks(boolean bigMode) { return bigMode ? ironTicksBig : ironTicksSmall; }

    /** Parse a map.yml / wiki value; null when unreadable so a guess is never silently called fast. */
    public static GeneratorSpeed parse(String raw) {
        if (raw == null) return null;
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) return null;
        v = v.replace(" iron", "").replace("_", " ").trim();
        if (v.startsWith("fast")) return FAST;
        if (v.startsWith("medium") || v.startsWith("normal")) return MEDIUM;
        if (v.startsWith("slow")) return SLOW;
        return null;
    }

    /** The value written in map.yml, matching the wiki's wording. */
    public String label() {
        return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT) + " Iron";
    }

    /** Iron ingots a team gathers per minute at forge level 0, for a plan or a diagnostic. */
    public double ironPerMinute(boolean bigMode) {
        return 60.0 * 20 / ironTicks(bigMode) * ironPerDrop;
    }
}
