package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.instance.InstanceContainer;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The hub's game NPCs, from the same {@code lobby-npcs.yml} the Bukkit server reads.
 *
 * <p>A top-level key with x/y/z (bedwars, skywars) is a game portal in the main lobby. They are spawned as
 * player-type NPCs (a Bot: a Player with a dead connection), the modern equivalent of the Bukkit packet NPCs,
 * so they look like players rather than villagers. A click opens the mode picker.
 */
public final class LobbyNpcs {

    private final Map<Entity, String> byEntity = new LinkedHashMap<Entity, String>();
    private final List<Entity> spawned = new ArrayList<Entity>();

    private LobbyNpcs() { }

    /** Spawn the hub NPCs from a lobby-npcs.yml; returns an empty set when the file is missing. */
    public static LobbyNpcs spawn(InstanceContainer lobby, Path file) {
        LobbyNpcs out = new LobbyNpcs();
        if (file == null || !Files.isRegularFile(file)) return out;
        try {
            Object rootObj = new Yaml().load(Files.newBufferedReader(file));
            if (!(rootObj instanceof Map)) return out;
            @SuppressWarnings("unchecked")
            Map<String, Object> root = (Map<String, Object>) rootObj;
            for (Map.Entry<String, Object> e : root.entrySet()) {
                // "spawn" is the hub's own spawn point and "extra" is a bundle of other placements - neither is a portal
                if (e.getKey().equals("spawn") || e.getKey().equals("extra")) continue;
                if (!(e.getValue() instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> pos = (Map<String, Object>) e.getValue();
                if (!(pos.get("x") instanceof Number) || !(pos.get("z") instanceof Number)) continue;
                double x = ((Number) pos.get("x")).doubleValue();
                double y = pos.get("y") instanceof Number n ? n.doubleValue() : 64;
                double z = ((Number) pos.get("z")).doubleValue();
                float yaw = pos.get("yaw") instanceof Number n ? n.floatValue() : 0f;

                // a player-type NPC: the display name (capitalised portal) is its username, so the name tag reads it
                String display = Character.toUpperCase(e.getKey().charAt(0))
                        + e.getKey().substring(1).toLowerCase(java.util.Locale.ROOT);
                Bot npc = new Bot(display);
                net.minestom.server.entity.PlayerSkin skin = NpcSkins.defaultSkin();
                if (skin != null) npc.player().setSkin(skin);
                npc.player().setCustomName(Component.text(
                        e.getKey().toUpperCase(java.util.Locale.ROOT), NamedTextColor.GREEN));
                npc.player().setCustomNameVisible(true);
                npc.spawn(lobby, new net.minestom.server.coordinate.Pos(x, y, z, yaw, 0f));
                out.spawned.add(npc.player());
                out.byEntity.put(npc.player(), e.getKey());
            }
        } catch (IOException ignored) { }
        return out;
    }

    /** The portal a clicked entity is, or null when it is not one of ours. */
    public String portalOf(Entity entity) { return byEntity.get(entity); }

    public List<Entity> all() { return spawned; }
    public int count() { return spawned.size(); }
}
