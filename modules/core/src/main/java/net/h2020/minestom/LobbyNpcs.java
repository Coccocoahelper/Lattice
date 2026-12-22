package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.entity.Entity;
import net.minestom.server.instance.InstanceContainer;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The game NPCs of every lobby, from the same {@code lobby-npcs.yml} the Bukkit server reads.
 *
 * <p>The main lobby has one portal per game family (Bed Wars, SkyWars, Duels); each family lobby has one NPC per
 * mode (Solo, Doubles, Classic, ...). Built-in defaults match the values the Bukkit server writes to
 * {@code lobby-npcs.yml}, so the hubs still have their NPCs when the runtime file is absent; entries in the file
 * override the defaults. A click on a main-lobby NPC teleports to that family's lobby; a click on a family-lobby
 * mode NPC launches that mode.
 */
public final class LobbyNpcs {

    /** One spawned NPC: which lobby it stands in, its portal/mode key, display label and position. */
    public record Spec(String family, String key, String label, net.minestom.server.coordinate.Pos pos) { }

    private static final Map<Entity, LobbyNpcs> OWNERS = new ConcurrentHashMap<Entity, LobbyNpcs>();

    private final String family;
    private final Map<Entity, Spec> byEntity = new LinkedHashMap<Entity, Spec>();
    private final Map<String, Entity> byKey = new LinkedHashMap<String, Entity>();
    private final List<Entity> spawned = new ArrayList<Entity>();
    private final Map<Entity, NpcHologram> holos = new LinkedHashMap<Entity, NpcHologram>();
    private final Map<Entity, java.util.Set<java.util.UUID>> viewers =
            new ConcurrentHashMap<Entity, java.util.Set<java.util.UUID>>();
    private static final Map<java.util.UUID, Long> LAST_CLICK = new ConcurrentHashMap<java.util.UUID, Long>();
    private static volatile boolean ticking;

    private LobbyNpcs(String family) { this.family = family; }

    /** The NPC owner for a clicked entity, across every lobby, or null. */
    public static LobbyNpcs forEntity(Entity entity) {
        return entity == null ? null : OWNERS.get(entity);
    }

    /** Spawn the main-lobby NPCs; kept for the existing callers. */
    public static LobbyNpcs spawn(InstanceContainer lobby, Path file) {
        return spawn(lobby, Lobby.MAIN, file, null);
    }

    /** The same, with per-family skin usernames from the config's npc-skins section. */
    public static LobbyNpcs spawn(InstanceContainer lobby, Path file, Map<String, String> skinNames) {
        return spawn(lobby, Lobby.MAIN, file, skinNames);
    }

    /** Spawn one lobby's NPCs: main-lobby family portals or a family lobby's mode NPCs. */
    public static LobbyNpcs spawn(InstanceContainer lobby, String family, Path file, Map<String, String> skinNames) {
        String fam = Lobby.familyKey(family);
        LobbyNpcs out = new LobbyNpcs(fam);
        if (lobby == null) return out;
        Map<String, Object> root = readYaml(file);
        Map<String, double[]> positions = new LinkedHashMap<String, double[]>();
        Map<String, String> labels = new LinkedHashMap<String, String>();
        addDefaults(fam, positions, labels);
        Map<String, Object> section = section(root, fam);
        if (section != null) {
            for (Map.Entry<String, Object> e : section.entrySet()) {
                String key = e.getKey();
                if (key == null || key.equals("world") || key.equals("spawn") || key.equals("extra")
                        || key.equals("version")) continue;
                if (!(e.getValue() instanceof Map<?, ?> pos)) continue;
                if (!(pos.get("x") instanceof Number) || !(pos.get("z") instanceof Number)) continue;
                double x = ((Number) pos.get("x")).doubleValue();
                double y = pos.get("y") instanceof Number n ? n.doubleValue() : 64;
                double z = ((Number) pos.get("z")).doubleValue();
                double yaw = pos.get("yaw") instanceof Number n ? n.doubleValue() : 0;
                positions.put(key, new double[]{x, y, z, yaw});
                labels.put(key, labelFor(key, fam));
            }
        }
        // core.npc-positions.<id>.worlds.<world> or core.npc-positions.<id>.{x,y,z,yaw} overrides the position
        String worldKey = Lobby.spawnKey(fam);
        for (String key : new ArrayList<String>(positions.keySet())) {
            double[] o = LatticeConfig.get().npcPosition(key, worldKey);
            if (o == null) o = LatticeConfig.get().npcPosition(key, null);
            if (o != null) positions.put(key, o);
        }
        for (Map.Entry<String, double[]> e : positions.entrySet()) {
            String key = e.getKey();
            double[] p = e.getValue();
            String label = labels.getOrDefault(key, labelFor(key, fam));
            String username = label.length() > 16 ? label.substring(0, 16) : label;
            java.util.UUID npcId = java.util.UUID.nameUUIDFromBytes(
                    ("lattice-npc:" + fam + ":" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            net.minestom.server.entity.Player npc = new net.minestom.server.entity.Player(
                    new FakeConnection(), new net.minestom.server.network.player.GameProfile(npcId, username));
            String skinUser = skinNames == null ? null
                    : skinNames.getOrDefault(key.toLowerCase(Locale.ROOT),
                            skinNames.get(fam.toLowerCase(Locale.ROOT)));
            net.minestom.server.entity.PlayerSkin skin = NpcSkins.skinFor(skinUser);
            if (skin != null) npc.setSkin(skin);
            npc.setAutoViewable(false);
            npc.setCustomName(Component.empty());
            npc.setCustomNameVisible(false);
            net.minestom.server.coordinate.Pos at = new net.minestom.server.coordinate.Pos(
                    p[0], p[1], p[2], (float) p[3], 0f);
            npc.setInstance(lobby, at).join();
            NpcHologram holo = new NpcHologram(lobby, at.add(0, 2.1, 0),
                    List.of("\u00a7b" + label, "\u00a7e\u00a7lCLICK TO PLAY", countLine(fam, key)));
            out.holos.put(npc, holo);
            out.viewers.put(npc, ConcurrentHashMap.newKeySet());
            out.spawned.add(npc);
            out.byEntity.put(npc, new Spec(fam, key, label, at));
            out.byKey.put(key, npc);
            OWNERS.put(npc, out);
        }
        if (!ticking) {
            ticking = true;
            net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(LobbyNpcs::tickAll)
                    .delay(net.minestom.server.timer.TaskSchedule.tick(20))
                    .repeat(net.minestom.server.timer.TaskSchedule.tick(10)).schedule();
        }
        return out;
    }

    private static void tickAll() {
        List<LobbyNpcs> all = new ArrayList<LobbyNpcs>();
        for (LobbyNpcs npcs : OWNERS.values()) if (!all.contains(npcs)) all.add(npcs);
        for (LobbyNpcs npcs : all) npcs.tick();
    }

    private static String countLine(String family, String key) {
        int n = PlayerCounts.forNpc(family, key);
        return "\u00a7e" + HypixelFormat.commas(n) + " Players";
    }

    /** Per-viewer 56-block range tracking plus count-line refresh. */
    public void tick() {
        boolean counts = System.currentTimeMillis() / 1000L % 2 == 0;
        for (Map.Entry<Entity, Spec> e : byEntity.entrySet()) {
            Entity npc = e.getKey();
            Spec spec = e.getValue();
            if (npc.getInstance() == null) continue;
            if (counts) {
                NpcHologram h = holos.get(npc);
                if (h != null) h.setLine(2, countLine(spec.family(), spec.key()));
            }
            java.util.Set<java.util.UUID> shown = viewers.get(npc);
            for (net.minestom.server.entity.Player p : new ArrayList<>(npc.getInstance().getPlayers())) {
                if (Lobby.isBot(p)) continue;
                boolean inRange;
                double max = 56.0 * 56.0;
                try { inRange = npc.getPosition().distanceSquared(p.getPosition()) < max; }
                catch (Throwable t) { inRange = false; }
                boolean isShown = shown.contains(p.getUuid());
                NpcHologram h = holos.get(npc);
                if (inRange && !isShown) {
                    npc.addViewer(p);
                    if (h != null) h.show(p);
                    shown.add(p.getUuid());
                } else if (!inRange && isShown) {
                    npc.removeViewer(p);
                    if (h != null) h.hide(p);
                    shown.remove(p.getUuid());
                }
            }
        }
    }

    /** Refresh count lines now (called by the selftest). */
    public void refreshCounts() {
        for (Map.Entry<Entity, Spec> e : byEntity.entrySet()) {
            NpcHologram h = holos.get(e.getKey());
            if (h == null) continue;
            Spec s = e.getValue();
            h.setLine(2, countLine(s.family(), s.key()));
        }
    }

    /** True when a player may click an NPC (600 ms cooldown, main's NpcManager). */
    public static boolean clickAllowed(net.minestom.server.entity.Player p) {
        if (p == null) return false;
        long now = System.currentTimeMillis();
        Long last = LAST_CLICK.get(p.getUuid());
        if (last != null && now - last < 600L) return false;
        LAST_CLICK.put(p.getUuid(), now);
        return true;
    }

    /** True when this viewer currently has the NPC (and hologram) shown. */
    public boolean isTracking(Entity entity, net.minestom.server.entity.Player p) {
        java.util.Set<java.util.UUID> set = viewers.get(entity);
        return set != null && p != null && set.contains(p.getUuid());
    }

    /** Hologram for an NPC entity, or null. */
    public NpcHologram hologramOf(Entity entity) { return holos.get(entity); }

    /** All holograms in this lobby (tests). */
    public List<NpcHologram> holograms() { return new ArrayList<NpcHologram>(holos.values()); }

    private static void addDefaults(String fam, Map<String, double[]> positions, Map<String, String> labels) {
        if (Lobby.MAIN.equals(fam)) {
            put(positions, labels, "bedwars", -25.5, 93, 2.5, 96, "BED WARS");
            put(positions, labels, "skywars", -26.5, 93, 10.5, 118, "SKYWARS");
            // Main-lobby Duels portal: same offset the Bukkit NpcManager uses when no pad is configured.
            placeAt(positions, labels, "duels", Lobby.spawnFor(Lobby.MAIN), Lobby.instanceFor(Lobby.MAIN),
                    0, 6, null, "DUELS");
        } else if (Lobby.BEDWARS.equals(fam)) {
            put(positions, labels, "bedwars_eight_one", -6.5, 68, -14.5, 90, "SOLO");
            put(positions, labels, "bedwars_eight_two", -3.5, 68, -11.5, 90, "DOUBLES");
            put(positions, labels, "bedwars_four_three", -1.5, 68, -7.5, 90, "3V3V3V3");
            put(positions, labels, "bedwars_four_four", -0.5, 68, -3.5, 90, "4V4V4V4");
        } else if (Lobby.SKYWARS.equals(fam)) {
            put(positions, labels, "solo_normal", 21.5, 64, -10.5, 90, "SOLO NORMAL");
            put(positions, labels, "solo_insane", 22.5, 64, -7.5, 90, "SOLO INSANE");
            put(positions, labels, "teams_normal", 23.5, 64, -4.5, 90, "TEAMS NORMAL");
            put(positions, labels, "teams_insane", 24.5, 64, -1.5, 90, "TEAMS INSANE");
        } else if (Lobby.DUELS.equals(fam)) {
            net.minestom.server.coordinate.Pos s = Lobby.spawnFor(Lobby.DUELS);
            InstanceContainer inst = Lobby.instanceFor(Lobby.DUELS);
            placeAt(positions, labels, "duels_classic", s, inst, -3, 6, null, "CLASSIC");
            placeAt(positions, labels, "duels_sumo", s, inst, 0, 6, null, "SUMO");
            placeAt(positions, labels, "duels_boxing", s, inst, 3, 6, null, "BOXING");
            placeAt(positions, labels, "duels_nodebuff", s, inst, 6, 6, null, "NODEBUFF");
        } else if (Lobby.PRACTICE.equals(fam)) {
            placeAt(positions, labels, "practice", Lobby.spawnFor(Lobby.PRACTICE),
                    Lobby.instanceFor(Lobby.PRACTICE), 0, 5, null, "PRACTICE");
        }
    }

    private static void put(Map<String, double[]> positions, Map<String, String> labels, String key,
                            double x, double y, double z, double yaw, String label) {
        positions.put(key, new double[]{x, y, z, yaw});
        labels.put(key, label);
    }

    private static void placeAt(Map<String, double[]> positions, Map<String, String> labels, String key,
                                net.minestom.server.coordinate.Pos spawn, InstanceContainer inst,
                                double offsetX, double offsetZ, String labelOrNull, String fallbackLabel) {
        if (spawn == null) return;
        double rad = Math.toRadians(spawn.yaw());
        double fx = -Math.sin(rad), fz = Math.cos(rad);
        double rx = -fz, rz = fx;
        double x = spawn.x() + fx * offsetZ + rx * offsetX;
        double z = spawn.z() + fz * offsetZ + rz * offsetX;
        double y = spawn.y();
        double yaw = Math.toDegrees(Math.atan2(-(spawn.x() - x), spawn.z() - z));
        if (inst != null && inst.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4))
            y = ground(inst, x, spawn.y(), z);
        positions.put(key, new double[]{x, y, z, yaw});
        labels.put(key, labelOrNull != null ? labelOrNull : fallbackLabel);
    }

    private static double ground(InstanceContainer inst, double x, double y, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        int top = (int) Math.floor(y) + 4;
        for (int yy = top; yy > top - 16 && yy > 1; yy--) {
            if (!inst.getBlock(bx, yy - 1, bz).air() && inst.getBlock(bx, yy, bz).air()
                    && inst.getBlock(bx, yy + 1, bz).air()) return yy;
        }
        return y;
    }

    private static String labelFor(String key, String family) {
        if (key == null) return "";
        GameModes.Mode mode = GameModes.byId(key);
        if (mode != null) return mode.displayName().toUpperCase(Locale.ROOT);
        return switch (key.toLowerCase(Locale.ROOT)) {
            case "bedwars" -> "BED WARS";
            case "skywars" -> "SKYWARS";
            case "duels" -> "DUELS";
            case "practice" -> "PRACTICE";
            default -> key.toUpperCase(Locale.ROOT);
        };
    }

    private static Map<String, Object> readYaml(Path file) {
        if (file == null || !Files.isRegularFile(file)) return null;
        try (java.io.Reader r = Files.newBufferedReader(file)) {
            Object root = new Yaml().load(r);
            if (!(root instanceof Map<?, ?> m)) return null;
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> section(Map<String, Object> root, String family) {
        if (root == null) return null;
        if (Lobby.MAIN.equals(family)) return root;
        Object sec = root.get(family.toLowerCase(Locale.ROOT) + "_lobby");
        if (!(sec instanceof Map<?, ?> m)) return null;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }

    /** Read the spawn written in a family lobby section (or the root for the main lobby), or null. */
    public static net.minestom.server.coordinate.Pos readSpawn(Path file, String family) {
        String fam = Lobby.familyKey(family);
        Map<String, Object> root = readYaml(file);
        Map<String, Object> sec = section(root, fam);
        if (sec == null) return null;
        Object s = sec.get("spawn");
        if (!(s instanceof Map<?, ?> m)) return null;
        if (!(m.get("x") instanceof Number) || !(m.get("z") instanceof Number)) return null;
        double x = ((Number) m.get("x")).doubleValue();
        double y = m.get("y") instanceof Number n ? n.doubleValue() : 64;
        double z = ((Number) m.get("z")).doubleValue();
        double yaw = m.get("yaw") instanceof Number n ? n.doubleValue() : 0;
        return new net.minestom.server.coordinate.Pos(x, y, z, (float) yaw, 0f);
    }

    /** The portal/mode key a clicked entity is, or null when it is not one of ours. */
    public String portalOf(Entity entity) {
        Spec s = byEntity.get(entity);
        return s == null ? null : s.key();
    }

    /** The lobby key a clicked entity belongs to, or null. */
    public String familyOf(Entity entity) {
        Spec s = byEntity.get(entity);
        return s == null ? null : s.family();
    }

    public Spec specOf(Entity entity) { return byEntity.get(entity); }
    public String family() { return family; }
    public List<Entity> all() { return spawned; }
    public int count() { return spawned.size(); }
    public List<String> keys() {
        List<String> out = new ArrayList<String>();
        for (Spec s : byEntity.values()) out.add(s.key());
        return out;
    }

    /** Every NPC pad in this hub: id -> live feet position. */
    public Map<String, net.minestom.server.coordinate.Pos> positions() {
        Map<String, net.minestom.server.coordinate.Pos> out = new LinkedHashMap<String, net.minestom.server.coordinate.Pos>();
        for (Spec s : byEntity.values()) if (s.pos() != null) out.put(s.key(), s.pos());
        return out;
    }

    /**
     * Move one NPC pad in this hub, updating its live entity and persisting the position under
     * {@code core.npc-positions.<id>.worlds.<hubKey>} so it survives a restart.
     */
    public boolean move(String id, net.minestom.server.coordinate.Pos at) {
        if (id == null || at == null) return false;
        String wanted = id.toLowerCase(Locale.ROOT);
        Entity entity = byKey.get(wanted);
        if (entity == null) {
            for (Map.Entry<String, Entity> e : byKey.entrySet())
                if (e.getKey().equalsIgnoreCase(id)) { entity = e.getValue(); wanted = e.getKey(); break; }
        }
        if (entity == null) return false;
        entity.teleport(at);
        NpcHologram h = holos.get(entity);
        if (h != null) h.moveTo(at.add(0, 2.1, 0));
        Spec old = byEntity.get(entity);
        if (old != null) byEntity.put(entity, new Spec(old.family(), old.key(), old.label(), at));
        LatticeConfig.persistNpcPosition(wanted, Lobby.spawnKey(family), at.x(), at.y(), at.z(), at.yaw());
        return true;
    }

    /** Every NPC id across all hubs (for /lattice setlobby npc tab/help and validation). */
    public static List<String> ids() {
        List<String> out = new ArrayList<String>();
        for (String fam : new String[]{Lobby.MAIN, Lobby.BEDWARS, Lobby.SKYWARS, Lobby.DUELS, Lobby.PRACTICE}) {
            LobbyNpcs npcs = Lobby.npcsFor(fam);
            if (npcs == null) continue;
            for (String k : npcs.keys()) if (!out.contains(k)) out.add(k);
        }
        return out;
    }

    /** Read the config's core.npc-skins section (family -> username); empty when missing. */
    public static Map<String, String> readSkinNames(Path configFile) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (configFile != null && LatticeConfig.configFile() != null
                && configFile.toAbsolutePath().normalize().equals(
                        LatticeConfig.configFile().toAbsolutePath().normalize()))
            return new LinkedHashMap<String, String>(LatticeConfig.get().npcSkins);
        if (configFile == null || !Files.isRegularFile(configFile)) return out;
        try (java.io.Reader r = Files.newBufferedReader(configFile)) {
            Object rootObj = new Yaml().load(r);
            if (!(rootObj instanceof Map)) return out;
            @SuppressWarnings("unchecked")
            Map<String, Object> root = (Map<String, Object>) rootObj;
            Object skins = root.get("npc-skins");
            if (skins == null && root.get("core") instanceof Map<?, ?> coreMap) skins = coreMap.get("npc-skins");
            if (skins == null && root.get("core") instanceof Map<?, ?> coreMap2
                    && coreMap2.get("npc-skins") != null) skins = coreMap2.get("npc-skins");
            if (skins instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) skins;
                for (Map.Entry<String, Object> e : m.entrySet())
                    if (e.getValue() != null) out.put(e.getKey().toLowerCase(Locale.ROOT), String.valueOf(e.getValue()));
            }
        } catch (IOException ignored) { }
        return out;
    }
}
