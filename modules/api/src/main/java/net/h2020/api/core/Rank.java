package net.h2020.api.core;

/** Hypixel 2020 ranks, with legacy colour codes. */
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

    public String prefix(String plusColor) {
        String plus = plusColor == null ? "\u00a7c" : plusColor;
        switch (this) {
            case NONE: return color;
            case VIP_PLUS: return "\u00a7a[VIP\u00a76+\u00a7a] ";
            case MVP_PLUS: return "\u00a7b[MVP" + plus + "+\u00a7b] ";
            case MVP_PLUS_PLUS: return "\u00a76[MVP" + plus + "++\u00a76] ";
            case YOUTUBE: return "\u00a7c[\u00a7fYOUTUBE\u00a7c] ";
            default: return color + tag + " ";
        }
    }
}
