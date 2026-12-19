package net.h2020.minestom;

import net.minestom.server.item.Material;

/** Team name -> wool colour, the modern equivalent of the Bukkit {@code TeamColor.woolData()} mapping. */
public final class TeamColors {

    private TeamColors() { }

    /** The wool a team builds with; white when the team is null or unknown. */
    public static Material wool(String team) {
        if (team == null) return Material.WHITE_WOOL;
        switch (team.toUpperCase(java.util.Locale.ROOT)) {
            case "RED": return Material.RED_WOOL;
            case "BLUE": return Material.BLUE_WOOL;
            case "GREEN": return Material.LIME_WOOL;
            case "YELLOW": return Material.YELLOW_WOOL;
            case "AQUA": return Material.LIGHT_BLUE_WOOL;
            case "WHITE": return Material.WHITE_WOOL;
            case "PINK": return Material.PINK_WOOL;
            case "GRAY": return Material.GRAY_WOOL;
            default: return Material.WHITE_WOOL;
        }
    }
}
