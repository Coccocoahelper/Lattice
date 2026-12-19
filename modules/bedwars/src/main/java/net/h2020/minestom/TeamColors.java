package net.h2020.minestom;

import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.item.Material;

/** Team name -> wool/clay/glass colour and armour dye, the modern equivalent of the Bukkit {@code TeamColor}. */
public final class TeamColors {

    private TeamColors() { }

    /** The wool a team builds with; white when the team is null or unknown. */
    public static Material wool(String team) {
        return switch (key(team)) {
            case "RED" -> Material.RED_WOOL;
            case "BLUE" -> Material.BLUE_WOOL;
            case "GREEN" -> Material.LIME_WOOL;
            case "YELLOW" -> Material.YELLOW_WOOL;
            case "AQUA" -> Material.LIGHT_BLUE_WOOL;
            case "WHITE" -> Material.WHITE_WOOL;
            case "PINK" -> Material.PINK_WOOL;
            case "GRAY" -> Material.GRAY_WOOL;
            default -> Material.WHITE_WOOL;
        };
    }

    /** Hardened clay in the team's colour. */
    public static Material terracotta(String team) {
        return switch (key(team)) {
            case "RED" -> Material.RED_TERRACOTTA;
            case "BLUE" -> Material.BLUE_TERRACOTTA;
            case "GREEN" -> Material.LIME_TERRACOTTA;
            case "YELLOW" -> Material.YELLOW_TERRACOTTA;
            case "AQUA" -> Material.LIGHT_BLUE_TERRACOTTA;
            case "WHITE" -> Material.WHITE_TERRACOTTA;
            case "PINK" -> Material.PINK_TERRACOTTA;
            case "GRAY" -> Material.GRAY_TERRACOTTA;
            default -> Material.WHITE_TERRACOTTA;
        };
    }

    /** Stained glass in the team's colour. */
    public static Material glass(String team) {
        return switch (key(team)) {
            case "RED" -> Material.RED_STAINED_GLASS;
            case "BLUE" -> Material.BLUE_STAINED_GLASS;
            case "GREEN" -> Material.LIME_STAINED_GLASS;
            case "YELLOW" -> Material.YELLOW_STAINED_GLASS;
            case "AQUA" -> Material.LIGHT_BLUE_STAINED_GLASS;
            case "WHITE" -> Material.WHITE_STAINED_GLASS;
            case "PINK" -> Material.PINK_STAINED_GLASS;
            case "GRAY" -> Material.GRAY_STAINED_GLASS;
            default -> Material.WHITE_STAINED_GLASS;
        };
    }

    /** Leather armour dye for a team (Bukkit {@code TeamColor.armor}). */
    public static TextColor armor(String team) {
        return switch (key(team)) {
            case "RED" -> TextColor.color(0xB02E26);
            case "BLUE" -> TextColor.color(0x3C44AA);
            case "GREEN" -> TextColor.color(0x80C71F);
            case "YELLOW" -> TextColor.color(0xFED83D);
            case "AQUA" -> TextColor.color(0x3AB3DA);
            case "WHITE" -> TextColor.color(0xF9FFFE);
            case "PINK" -> TextColor.color(0xF38BAA);
            case "GRAY" -> TextColor.color(0x474F52);
            default -> TextColor.color(0xF9FFFE);
        };
    }

    /** Legacy chat colour for a team name ("red" -> "§c"). */
    public static String chat(String team) {
        return switch (key(team)) {
            case "RED" -> "\u00a7c";
            case "BLUE" -> "\u00a79";
            case "GREEN" -> "\u00a7a";
            case "YELLOW" -> "\u00a7e";
            case "AQUA" -> "\u00a7b";
            case "WHITE" -> "\u00a7f";
            case "PINK" -> "\u00a7d";
            case "GRAY" -> "\u00a77";
            default -> "\u00a7f";
        };
    }

    /** Team display name ("red" -> "Red"). */
    public static String displayName(String team) {
        if (team == null || team.isEmpty()) return "";
        return Character.toUpperCase(team.charAt(0)) + team.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** "§cRed" (Bukkit BwTeam.coloredName). */
    public static String coloredName(String team) {
        return chat(team) + displayName(team);
    }

    /** The team letter tag used on the scoreboard and above names ("§cR"). */
    public static String letterTag(String team) {
        return chat(team) + (team == null || team.isEmpty() ? "?"
                : team.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
    }

    private static String key(String team) {
        return team == null ? "" : team.toUpperCase(java.util.Locale.ROOT);
    }
}
