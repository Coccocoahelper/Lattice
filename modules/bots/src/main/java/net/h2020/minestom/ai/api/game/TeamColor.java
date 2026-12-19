package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.ChatColor;
import net.h2020.minestom.ai.compat.Material;

public enum TeamColor {
    RED("Red", ChatColor.RED, Material.WOOL, (byte) 14),
    BLUE("Blue", ChatColor.BLUE, Material.WOOL, (byte) 11),
    GREEN("Green", ChatColor.GREEN, Material.WOOL, (byte) 5),
    YELLOW("Yellow", ChatColor.YELLOW, Material.WOOL, (byte) 4),
    AQUA("Aqua", ChatColor.AQUA, Material.WOOL, (byte) 3),
    WHITE("White", ChatColor.WHITE, Material.WOOL, (byte) 0),
    PINK("Pink", ChatColor.LIGHT_PURPLE, Material.WOOL, (byte) 6),
    GRAY("Gray", ChatColor.DARK_GRAY, Material.WOOL, (byte) 7);

    public final String displayName;
    public final ChatColor chat;
    public final Material armor;
    private final byte woolData;

    TeamColor(String displayName, ChatColor chat, Material armor, byte woolData) {
        this.displayName = displayName; this.chat = chat; this.armor = armor; this.woolData = woolData;
    }
    public String letter() { return displayName.substring(0, 1); }
    public byte woolData() { return woolData; }
}
