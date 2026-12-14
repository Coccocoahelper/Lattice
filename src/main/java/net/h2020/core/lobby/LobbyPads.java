package net.h2020.core.lobby;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * Reads plugins/Hypixel2020/lobby-npcs.yml, written by the maps module for its generated hubs: the spawn (with yaw)
 * and the NPC pad of every game / mode. Top-level "world"/"spawn"/"bedwars"/"skywars" describe the main lobby;
 * "bedwars_lobby" / "skywars_lobby" sections describe the family lobbies, with pads keyed by GameType id.
 * Everything returns null when the file or the entry is missing (imported hubs), so callers keep their defaults.
 */
public final class LobbyPads {
    private final JavaPlugin plugin;
    private YamlConfiguration yml;
    private long loadedStamp = -1;

    public LobbyPads(JavaPlugin plugin) { this.plugin = plugin; }

    private long checkedAt;

    private YamlConfiguration yml() {
        long now = System.currentTimeMillis();
        if (yml != null && now - checkedAt < 10000) return yml;
        checkedAt = now;
        File f = new File(plugin.getDataFolder(), "lobby-npcs.yml");
        long stamp = f.isFile() ? f.lastModified() : 0;
        if (yml == null || stamp != loadedStamp) {
            yml = stamp == 0 ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(f);
            loadedStamp = stamp;
        }
        return yml;
    }

    /** The section describing this lobby world (root for the main lobby), or null. */
    private ConfigurationSection sectionFor(World w) {
        if (w == null) return null;
        YamlConfiguration y = yml();
        if (sameHub(w.getName(), y.getString("world"))) return y;
        for (String k : new String[]{"bedwars_lobby", "skywars_lobby"}) {
            ConfigurationSection s = y.getConfigurationSection(k);
            if (s != null && sameHub(w.getName(), s.getString("world"))) return s;
        }
        return null;
    }

    /**
     * Does a live world belong to the hub this section describes? A hub that comes out of the world manager is an
     * instance with a generated name ({@code instances/swm_swofty_lobby_main_7}), so an exact match is not enough.
     */
    private static boolean sameHub(String actual, String configured) {
        if (actual == null || configured == null || configured.isEmpty()) return false;
        return actual.equals(configured) || actual.contains(configured);
    }

    /**
     * Hub spawn with its yaw, or null.
     *
     * <p>The lobby's own map.yml wins over lobby-npcs.yml. That is what makes a hub editable the same way an arena
     * is: the map editor writes {@code spawn:} into the map the lobby came from, and every instance of that lobby
     * reads it back, instead of the position being a constant compiled into the server.
     */
    public Location spawn(World w) {
        Location fromMap = fromMap(w, "spawn");
        return fromMap != null ? fromMap : loc(w, sectionFor(w), "spawn");
    }

    /** NPC pad by key ("bedwars", "skywars" in the main lobby; a GameType id in a family lobby), or null. */
    public Location pad(World w, String key) {
        Location fromMap = fromMap(w, "npc." + key);
        return fromMap != null ? fromMap : loc(w, sectionFor(w), key);
    }

    /**
     * A point written into the map.yml of the lobby this world was copied from.
     *
     * <p>The lookup goes through the map service by template name, because a live hub is an instance
     * ({@code instances/swm_summer_bedwars_lobby_2025_3}) with no folder of its own - the authored points live on the
     * template, not on the copy standing in the world.
     */
    private Location fromMap(World w, String pointKey) {
        if (w == null) return null;
        try {
            net.h2020.api.map.MapService ms = net.h2020.api.H2020.find(net.h2020.api.map.MapService.class);
            if (ms == null) return null;
            net.h2020.api.map.MapTemplate t = templateForWorld(ms, w);
            if (t == null) return null;
            org.bukkit.util.Vector v = t.point(pointKey);
            if (v == null) return null;
            // yaw rides in the same point as a fourth component when the editor set one; default to the stored
            // section's yaw so a map with only x/y/z still faces the way the hub was authored
            float yaw = t.yaw(pointKey, 0);
            return new Location(w, v.getX(), v.getY(), v.getZ(), yaw, 0f);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * The template whose world this is.
     *
     * <p>A live hub is an instance: {@code instances/swm_swofty_lobby_bedwars_652}, where the trailing number is the
     * pool slot. Comparing the whole name to a map id never matches - {@code Slime.id()} turns the slashes into
     * underscores - so the wrapper is stripped first and the remainder matched against each template's id, longest
     * first so {@code swofty_lobby_bedwars} is not shadowed by a shorter prefix.
     */
    private static net.h2020.api.map.MapTemplate templateForWorld(net.h2020.api.map.MapService ms, World w) {
        String name = w.getName();
        net.h2020.api.map.MapTemplate direct = ms.byName(name);
        if (direct != null) return direct;
        for (String candidate : candidates(name)) {
            net.h2020.api.map.MapTemplate found = ms.byName(candidate);
            if (found != null) return found;
        }
        java.util.List<net.h2020.api.map.MapTemplate> all = ms.templates(null);
        if (all == null) return null;
        String key = instanceKey(name);
        // longest id first: "summer_bedwars_lobby_2025" must beat "lobby_2025"
        java.util.List<net.h2020.api.map.MapTemplate> sorted =
                new java.util.ArrayList<net.h2020.api.map.MapTemplate>(all);
        java.util.Collections.sort(sorted, new java.util.Comparator<net.h2020.api.map.MapTemplate>() {
            @Override public int compare(net.h2020.api.map.MapTemplate a, net.h2020.api.map.MapTemplate b) {
                return Integer.compare(b.name() == null ? 0 : b.name().length(), a.name() == null ? 0 : a.name().length());
            }
        });
        for (net.h2020.api.map.MapTemplate t : sorted) {
            if (t.name() == null) continue;
            String id = net.h2020.maps.Slime.id(t.name());
            if (key.equals(id) || key.startsWith(id + "_")) return t;
        }
        return null;
    }

    /** The slime id inside an instance name: strips {@code instances/swm_} and the trailing pool slot. */
    private static String instanceKey(String worldName) {
        String n = worldName == null ? "" : worldName.toLowerCase(java.util.Locale.ROOT);
        // both wrappers the server puts in front of a map id: an instance from the pool, and the stable name a
        // player's chosen hub is parked under
        int slash = n.indexOf("swm_");
        if (slash >= 0) n = n.substring(slash + 4);
        else if (n.startsWith("h2020_lobby_choice/")) n = n.substring("h2020_lobby_choice/".length());
        else if (n.startsWith("instances/")) n = n.substring("instances/".length());
        return n.replaceAll("[^a-z0-9]+", "_");
    }

    /** Plausible map names for an instance, to try against the registry before falling back to id matching. */
    private static java.util.List<String> candidates(String worldName) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String key = instanceKey(worldName);
        out.add(key);
        // "swofty_lobby_bedwars_652" -> also try without the slot
        int cut = key.lastIndexOf('_');
        if (cut > 0) out.add(key.substring(0, cut));
        return out;
    }

    

    private static Location loc(World w, ConfigurationSection s, String key) {
        if (s == null) return null;
        ConfigurationSection p = s.getConfigurationSection(key);
        if (p == null || !p.contains("x") || !p.contains("z")) return null;
        return new Location(w, p.getDouble("x"), p.getDouble("y"), p.getDouble("z"), (float) p.getDouble("yaw"), 0f);
    }
}
