package net.h2020.minestom.via;

import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/** Component helpers: protocol 1.8 carries JSON chat; legacy section codes inside {"text":...} are the safest form. */
final class LegacyComponents {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private LegacyComponents() { }

    static String json(Component component) {
        if (component == null) return "{\"text\":\"\"}";
        String legacy = LEGACY.serialize(component);
        JsonObject obj = new JsonObject();
        obj.addProperty("text", legacy);
        return obj.toString();
    }

    /** As old clients read it: sixteen colours and the old names of click and hover. */
    private static final GsonComponentSerializer CLICKABLE = GsonComponentSerializer.builder()
            .options(net.kyori.adventure.text.serializer.json.JSONOptions.byDataVersion().at(0)).build();

    static String chat(Component component) {
        if (component == null || !clickable(component)) return json(component);
        return CLICKABLE.serialize(component);
    }

    private static boolean clickable(Component c) {
        if (c.clickEvent() != null || c.hoverEvent() != null || c.insertion() != null) return true;
        for (Component child : c.children()) if (clickable(child)) return true;
        return false;
    }

    static String legacy(Component component) {
        return component == null ? "" : LEGACY.serialize(component);
    }

    /** Cut to what a 1.8 string field holds; a longer one makes the client drop the connection. */
    static String legacy(Component component, int max) {
        String s = legacy(component);
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** The first {@code max} characters, but never half a colour code. */
    static String start(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, s.charAt(max - 1) == '\u00a7' ? max - 1 : max);
    }

    /** The colour and style a text ends in. */
    static String format(String s) {
        String out = "";
        for (int i = 0; i + 1 < s.length(); i++) {
            if (s.charAt(i) != '\u00a7') continue;
            char c = s.charAt(++i);
            if (c == 'r') out = "";
            else out = "klmno".indexOf(c) >= 0 ? out + '\u00a7' + c : "\u00a7" + c;
        }
        return out;
    }

    static Component fromJson(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            // Many menus store JSON components in NBT; parse through Adventure when possible.
            if (json.startsWith("{") || json.startsWith("[") || json.startsWith("\"")) {
                return GsonComponentSerializer.gson().deserialize(json);
            }
        } catch (Throwable ignored) {
        }
        return LEGACY.deserialize(json);
    }
}
