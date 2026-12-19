package net.h2020.api.game;

/** Bedwars team order as on Hypixel 8-team maps (first `teams` entries are used). */
public enum TeamColor {
    RED("Red", "\u00a7c", 0xB02E26, (byte) 14),
    BLUE("Blue", "\u00a79", 0x3C44AA, (byte) 11),
    GREEN("Green", "\u00a7a", 0x80C71F, (byte) 5),
    YELLOW("Yellow", "\u00a7e", 0xFED83D, (byte) 4),
    AQUA("Aqua", "\u00a7b", 0x3AB3DA, (byte) 3),
    WHITE("White", "\u00a7f", 0xF9FFFE, (byte) 0),
    PINK("Pink", "\u00a7d", 0xF38BAA, (byte) 6),
    GRAY("Gray", "\u00a78", 0x474F52, (byte) 7);

    public final String displayName;
    public final String chat;
    public final int armorRgb;
    private final byte woolData;

    TeamColor(String displayName, String chat, int armorRgb, byte woolData) {
        this.displayName = displayName; this.chat = chat; this.armorRgb = armorRgb; this.woolData = woolData;
    }

    public String letter() { return displayName.substring(0, 1); }
    public byte woolData() { return woolData; }
}
