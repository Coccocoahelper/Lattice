package net.h2020.minestom;

/** Hypixel 2020 ranks and their legacy colour prefixes, matching the Bukkit {@code api.core.Rank}. */
public enum Rank {
    NONE("\u00a77", ""),
    VIP("\u00a7a", "[VIP]"),
    VIP_PLUS("\u00a7a", "[VIP+]"),
    MVP("\u00a7b", "[MVP]"),
    MVP_PLUS("\u00a7b", "[MVP+]"),
    MVP_PLUS_PLUS("\u00a76", "[MVP++]"),
    YOUTUBE("\u00a7c", "[YOUTUBE]"),
    ADMIN("\u00a7c", "[ADMIN]");

    public final String color;
    public final String tag;

    Rank(String color, String tag) { this.color = color; this.tag = tag; }

    /** Legacy chat prefix, e.g. §b[MVP§c+§b] . */
    public String prefix(String plusColorName) {
        return prefix(this, plusColorName);
    }

    public static String prefix(Rank rank, String plusColorName) {
        if (rank == null) rank = NONE;
        String plus = colorCode(plusColorName);
        switch (rank) {
            case VIP: return "\u00a7a[VIP] ";
            case VIP_PLUS: return "\u00a7a[VIP\u00a76+\u00a7a] ";
            case MVP: return "\u00a7b[MVP] ";
            case MVP_PLUS: return "\u00a7b[MVP" + plus + "+\u00a7b] ";
            case MVP_PLUS_PLUS: return "\u00a76[MVP" + plus + "++\u00a76] ";
            case YOUTUBE: return "\u00a7c[\u00a7fYOUTUBE\u00a7c] ";
            case ADMIN: return "\u00a7c[ADMIN] ";
            default: return "";
        }
    }

    /** Display name for the profile menu and sidebar, e.g. MVP§c+ or Default. */
    public static String display(Rank rank, String plusColorName) {
        if (rank == null) rank = NONE;
        String plus = colorCode(plusColorName);
        switch (rank) {
            case NONE: return "\u00a77Default";
            case VIP: return "\u00a7aVIP";
            case VIP_PLUS: return "\u00a7aVIP\u00a76+";
            case MVP: return "\u00a7bMVP";
            case MVP_PLUS: return "\u00a7bMVP" + plus + "+";
            case MVP_PLUS_PLUS: return "\u00a76MVP" + plus + "++";
            case YOUTUBE: return "\u00a7cYOUTUBE";
            default: return "\u00a7cADMIN";
        }
    }

    /** Accepts enum names and the common plus forms: VIP+, MVP+, MVP++, youtube, none/default. */
    public static Rank parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toUpperCase(java.util.Locale.ROOT).replace("-", "_");
        switch (s) {
            case "VIP+": s = "VIP_PLUS"; break;
            case "MVP+": s = "MVP_PLUS"; break;
            case "MVP++": s = "MVP_PLUS_PLUS"; break;
            case "DEFAULT": s = "NONE"; break;
            default: break;
        }
        try { return Rank.valueOf(s); }
        catch (IllegalArgumentException e) { return null; }
    }

    /** ChatColor name or §-code to its legacy code; unknown falls back to red as main does for plus colours. */
    public static String colorCode(String name) {
        if (name == null || name.isEmpty()) return "\u00a7c";
        if (name.length() == 2 && name.charAt(0) == '\u00a7') return name;
        switch (name.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "BLACK": return "\u00a70";
            case "DARK_BLUE": return "\u00a71";
            case "DARK_GREEN": return "\u00a72";
            case "DARK_AQUA": return "\u00a73";
            case "DARK_RED": return "\u00a74";
            case "DARK_PURPLE": return "\u00a75";
            case "GOLD": return "\u00a76";
            case "GRAY": case "GREY": return "\u00a77";
            case "DARK_GRAY": case "DARK_GREY": return "\u00a78";
            case "BLUE": return "\u00a79";
            case "GREEN": return "\u00a7a";
            case "AQUA": return "\u00a7b";
            case "RED": return "\u00a7c";
            case "LIGHT_PURPLE": return "\u00a7d";
            case "YELLOW": return "\u00a7e";
            case "WHITE": return "\u00a7f";
            default: return "\u00a7c";
        }
    }

    /** Canonical ChatColor name for storage, or RED when the input is not a colour name. */
    public static String colorName(String raw) {
        if (raw == null) return "RED";
        String s = raw.trim().toUpperCase(java.util.Locale.ROOT).replace(" ", "_");
        if (s.length() == 2 && s.charAt(0) == '§') s = legacyToName(s.charAt(1));
        switch (s) {
            case "BLACK": case "DARK_BLUE": case "DARK_GREEN": case "DARK_AQUA": case "DARK_RED":
            case "DARK_PURPLE": case "GOLD": case "GRAY": case "DARK_GRAY": case "BLUE": case "GREEN":
            case "AQUA": case "RED": case "LIGHT_PURPLE": case "YELLOW": case "WHITE":
                return s;
            default:
                return "RED";
        }
    }

    private static String legacyToName(char c) {
        switch (c) {
            case '0': return "BLACK";
            case '1': return "DARK_BLUE";
            case '2': return "DARK_GREEN";
            case '3': return "DARK_AQUA";
            case '4': return "DARK_RED";
            case '5': return "DARK_PURPLE";
            case '6': return "GOLD";
            case '7': return "GRAY";
            case '8': return "DARK_GRAY";
            case '9': return "BLUE";
            case 'a': return "GREEN";
            case 'b': return "AQUA";
            case 'c': return "RED";
            case 'd': return "LIGHT_PURPLE";
            case 'e': return "YELLOW";
            case 'f': return "WHITE";
            default: return "RED";
        }
    }
}
