package net.h2020.minestom.ai.compat;

public enum ChatColor {
    BLACK('0'), DARK_BLUE('1'), DARK_GREEN('2'), DARK_AQUA('3'), DARK_RED('4'), DARK_PURPLE('5'),
    GOLD('6'), GRAY('7'), DARK_GRAY('8'), BLUE('9'), GREEN('a'), AQUA('b'), RED('c'),
    LIGHT_PURPLE('d'), YELLOW('e'), WHITE('f'), BOLD('l'), STRIKETHROUGH('m'), UNDERLINE('n'),
    ITALIC('o'), RESET('r');

    public final char code;
    ChatColor(char c) { this.code = c; }
    public char getChar() { return code; }
    public String toString() { return "\u00a7" + code; }
    public static String translateAlternateColorCodes(char alt, String s) {
        if (s == null) return null;
        char[] b = s.toCharArray();
        for (int i = 0; i < b.length - 1; i++) if (b[i] == alt && "0123456789AaBbCcDdEeFfKkLlMmNnOoRr".indexOf(b[i + 1]) > -1) {
            b[i] = '\u00a7'; b[i + 1] = Character.toLowerCase(b[i + 1]);
        }
        return new String(b);
    }
    public static String stripColor(String s) { return s == null ? null : s.replaceAll("\u00a7[0-9A-Fa-fK-Ok-orR]", ""); }
}
