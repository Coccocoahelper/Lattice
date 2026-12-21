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

    static String legacy(Component component) {
        return component == null ? "" : LEGACY.serialize(component);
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
