package net.h2020.minestom;

import java.util.ArrayList;
import java.util.List;

/**
 * The queue modes, ported from the Bukkit {@code GameType} enum.
 *
 * <p>Same ids (they match Hypixel's {@code /play} ids), display names, team sizes and team counts. The only Bukkit
 * part of the original was the menu icon, which is presentation and is not carried across.
 *
 * <p>Duels modes are a builder-driven set on the Bukkit side and are not here yet.
 */
public final class GameModes {

    public record Mode(String family, String id, String displayName, int teamSize, int teams) {
        public int maxPlayers() { return teamSize * teams; }
    }

    private static final List<Mode> MODES = List.of(
            new Mode("BEDWARS", "bedwars_duel", "Duel (1v1)", 1, 8),
            new Mode("BEDWARS", "bedwars_eight_one", "Solo", 1, 8),
            new Mode("BEDWARS", "bedwars_eight_two", "Doubles", 2, 8),
            new Mode("BEDWARS", "bedwars_four_three", "3v3v3v3", 3, 4),
            new Mode("BEDWARS", "bedwars_four_four", "4v4v4v4", 4, 4),
            new Mode("SKYWARS", "solo_normal", "Solo Normal", 1, 12),
            new Mode("SKYWARS", "solo_insane", "Solo Insane", 1, 12),
            new Mode("SKYWARS", "teams_normal", "Teams Normal", 2, 8),
            new Mode("SKYWARS", "teams_insane", "Teams Insane", 2, 8)
    );

    private GameModes() { }

    public static List<Mode> all() { return MODES; }

    public static List<Mode> of(String family) {
        List<Mode> out = new ArrayList<Mode>();
        for (Mode m : MODES) if (m.family().equalsIgnoreCase(family)) out.add(m);
        return out;
    }

    public static Mode byId(String id) {
        for (Mode m : MODES) if (m.id().equalsIgnoreCase(id)) return m;
        return null;
    }
}
