package net.h2020.minestom;

import java.text.DecimalFormat;

/**
 * Bed Wars star, experience and prestige formatting, ported from HypixelRecreation's {@code BedwarsLevelUtil}
 * plus the prestige colour bands. Levels run 0..99 in each prestige; the per-level XP cost is 500, 1000, 2000,
 * 3500 then 5000.
 */
public final class BedwarsLevels {

    private static final DecimalFormat FORMAT = new DecimalFormat("#,###.#");
    private static final char STAR = '\u2735';

    private BedwarsLevels() { }

    /** XP needed to go from {@code level} to {@code level + 1}. */
    public static int expForLevel(int level) {
        int multiplier = level % 100;
        if (multiplier > 5) multiplier = 5;
        return switch (multiplier) {
            case 0 -> 500;
            case 1 -> 1000;
            case 2 -> 2000;
            case 3 -> 3500;
            default -> 5000;
        };
    }

    /** Total XP needed to reach {@code level}. */
    public static long totalExpForLevel(int level) {
        long total = 0;
        for (int i = 0; i < level; i++) total += expForLevel(i);
        return total;
    }

    public static int levelForExp(long experience) {
        int level = 0;
        long total = 0;
        long left = Math.max(0, experience);
        while (left >= expForLevel(level)) {
            left -= expForLevel(level);
            total += expForLevel(level);
            level++;
        }
        return level;
    }

    public static int progressIntoLevel(long experience) {
        int level = levelForExp(experience);
        return (int) Math.max(0, experience - totalExpForLevel(level));
    }

    public static int expForExperience(long experience) {
        return expForLevel(levelForExp(experience));
    }

    /** HR's BedwarsLevelUtil.suffix: 999.5, 1.2k. */
    public static String suffix(double value) {
        if (value < 1000) return FORMAT.format(value);
        return FORMAT.format(value / 1000) + "k";
    }

    /** Prestige colour code (section sign + hex letter) for a star level. */
    public static String prestigeColor(int star) {
        int prestige = Math.max(0, star) / 100;
        return switch (prestige % 10) {
            case 0 -> "\u00a77";   // stone
            case 1 -> "\u00a7f";   // iron
            case 2 -> "\u00a76";   // gold
            case 3 -> "\u00a7b";   // diamond
            case 4 -> "\u00a72";   // emerald
            case 5 -> "\u00a73";   // aqua
            case 6 -> "\u00a75";   // dark purple
            case 7 -> "\u00a7d";   // pink
            case 8 -> "\u00a79";   // blue
            default -> "\u00a7c";  // red
        };
    }

    public static String star(int level) {
        return prestigeColor(level) + level + STAR;
    }

    /** The lobby / in-game chat prefix: §7[§b12✫§7]. */
    public static String prefix(int level) {
        return "\u00a77[" + star(level) + "\u00a77] ";
    }

    /** "§b12✫ §7(450/2000)" */
    public static String progress(int level, int exp) {
        return star(level) + " \u00a77(" + exp + "/" + expForLevel(level) + ")";
    }
}
