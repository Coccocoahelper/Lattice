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
    public static LobbyNpcs spawn(InstanceContainer lobby, Path file) { return spawn(lobby, file, null); }

    /** The same, with per-family skin usernames from the config's npc-skins section. */
    public static LobbyNpcs spawn(InstanceContainer lobby, Path file, java.util.Map<String, String> skinNames) {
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
                java.util.UUID npcId = java.util.UUID.nameUUIDFromBytes(
                        ("lattice-npc:" + display).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                net.minestom.server.entity.Player npc = new net.minestom.server.entity.Player(
                        new FakeConnection(), new net.minestom.server.network.player.GameProfile(npcId, display));
                String skinUser = skinNames == null ? null : skinNames.get(e.getKey().toLowerCase(java.util.Locale.ROOT));
                net.minestom.server.entity.PlayerSkin skin = NpcSkins.skinFor(skinUser);
                if (skin != null) npc.setSkin(skin);
                npc.setCustomName(Component.text(
                        e.getKey().toUpperCase(java.util.Locale.ROOT), NamedTextColor.GREEN));
                npc.setCustomNameVisible(true);
                npc.setInstance(lobby, new net.minestom.server.coordinate.Pos(x, y, z, yaw, 0f)).join();
                out.spawned.add(npc);
                out.byEntity.put(npc, e.getKey());
            }
        } catch (IOException ignored) { }
        return out;
    }

    /** The portal a clicked entity is, or null when it is not one of ours. */
    public String portalOf(Entity entity) { return byEntity.get(entity); }

    public List<Entity> all() { return spawned; }
    public int count() { return spawned.size(); }

    /** Read the config's npc-skins section (family -> username) from config.yml; empty when missing. */
    public static java.util.Map<String, String> readSkinNames(Path configFile) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<String, String>();
        if (configFile == null || !Files.isRegularFile(configFile)) return out;
        try {
            Object rootObj = new Yaml().load(Files.newBufferedReader(configFile));
            if (!(rootObj instanceof Map)) return out;
            @SuppressWarnings("unchecked")
            Map<String, Object> root = (Map<String, Object>) rootObj;
            Object skins = root.get("npc-skins");
            if (skins == null && root.get("core") instanceof Map<?, ?> coreMap) skins = coreMap.get("npc-skins");
            if (skins instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) skins;
                for (Map.Entry<String, Object> e : m.entrySet())
                    if (e.getValue() != null) out.put(e.getKey().toLowerCase(java.util.Locale.ROOT), String.valueOf(e.getValue()));
            }
        } catch (IOException ignored) { }
        return out;
    }
}
