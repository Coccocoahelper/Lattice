package net.h2020.api.core;

/** Legacy colour-code helpers for API text left in the 1.8 {@code &} style. */
public final class Colors {
    private Colors() {}

    public static String translate(String s) {
        if (s == null) return null;
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length - 1; i++) {
            if (c[i] == '&' && "0123456789AaBbCcDdEeFfKkLlMmNnOoRr".indexOf(c[i + 1]) >= 0) {
                c[i] = '\u00a7';
                c[i + 1] = Character.toLowerCase(c[i + 1]);
            }
        }
        return new String(c);
    }

    public static String strip(String s) {
        if (s == null) return "";
        return s.replaceAll("\u00a7[0-9A-FK-ORa-fk-or]", "");
    }
}
