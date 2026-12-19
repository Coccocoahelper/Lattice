package net.h2020.minestom.ai.api.core;

import net.h2020.minestom.ai.compat.ChatColor;
import net.h2020.minestom.ai.compat.command.CommandSender;
import net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loaded messages lookup: falls back to key-bracketed text when no file was installed. */
public final class Messages {
    private static YamlConfiguration file;
    private Messages() {}
    public static void load(Object plugin) { }
    public static boolean has(String key) { return file != null && file.contains(key); }
    public static String get(String key, Object... placeholders) {
        String raw = file != null && file.contains(key) ? file.getString(key) : null;
        if (raw == null) return ChatColor.RED + "<missing: " + key + ">";
        if (placeholders != null) for (int i = 0; i + 1 < placeholders.length; i += 2) {
            if (placeholders[i] != null) raw = raw.replace("{" + placeholders[i] + "}", String.valueOf(placeholders[i + 1]));
        }
        return ChatColor.translateAlternateColorCodes('&', raw);
    }
    public static String get(String key) { return get(key, new Object[0]); }
    public static void send(CommandSender to, String key, Object... placeholders) {
        if (to != null) to.sendMessage(get(key, placeholders));
    }
    public static Map<String, String> defaults() { return new LinkedHashMap<>(); }
    public static List<String> lines(String key, Object... placeholders) {
        List<String> out = new ArrayList<>(); out.add(get(key, placeholders)); return out;
    }
    public static String path() { return "messages.yml"; }
}
