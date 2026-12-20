package net.h2020.minestom;

import net.minestom.server.item.Material;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Weekly Dream mode rotation, ported from HypixelRecreation's BedWarsDreamRotation (Mondays, seeded shuffle). */
public final class BedwarsDreamRotation {

    public record DreamMode(String displayName, String modeId, int teamSize, int teams, String description,
                            Material icon) { }

    public record RotationEntry(DreamMode mode, LocalDate startsAt, LocalDate endsAt, int weekOffset) {
        public boolean current() { return weekOffset == 0; }
    }

    private static final LocalDate EPOCH_WEEK = LocalDate.of(2026, 1, 1)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

    private static final List<DreamMode> MODES = List.of(
            new DreamMode("One Block", "bedwars_dream_one_block", 1, 8,
                    "Every few seconds brings a new surprise! Fight for 5 minutes on random loot.", Material.STONE),
            new DreamMode("Rush V2", "bedwars_dream_rush", 1, 8,
                    "Everything is upgraded at the start! Fight to the death right away!", Material.ENDER_EYE),
            new DreamMode("Swappage", "bedwars_dream_swappage", 1, 8,
                    "Every few minutes two teams swap sides and inventories!", Material.ENDER_PEARL),
            new DreamMode("Voidless", "bedwars_dream_voidless", 1, 8,
                    "No longer can you be a victim of the Void!", Material.BEDROCK),
            new DreamMode("Lucky V2", "bedwars_dream_lucky", 1, 8,
                    "Find Lucky Blocks to earn a variety of events and effects, leading to total mayhem!",
                    Material.GOLD_BLOCK));

    private BedwarsDreamRotation() { }

    public static RotationEntry current(LocalDate date) { return entryFor(date, 0); }

    public static RotationEntry entryFor(LocalDate date, int weekOffset) {
        LocalDate weekStart = weekStart(date).plusWeeks(weekOffset);
        DreamMode mode = modeForWeek(weekStart);
        return new RotationEntry(mode, weekStart, weekStart.plusDays(7), weekOffset);
    }

    public static List<RotationEntry> upcoming(LocalDate date, int count) {
        List<RotationEntry> out = new ArrayList<RotationEntry>();
        for (int i = 0; i < count; i++) out.add(entryFor(date, i));
        return out;
    }

    public static List<DreamMode> modes() { return MODES; }

    private static LocalDate weekStart(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static DreamMode modeForWeek(LocalDate weekStart) {
        long week = ChronoUnit.WEEKS.between(EPOCH_WEEK, weekStart);
        List<DreamMode> shuffled = new ArrayList<DreamMode>(MODES);
        long seed = 0x6A09E667F3BCC909L ^ (week / MODES.size()) * 0x9E3779B97F4A7C15L;
        Collections.shuffle(shuffled, new Random(seed));
        return shuffled.get(Math.floorMod((int) week, shuffled.size()));
    }
}
