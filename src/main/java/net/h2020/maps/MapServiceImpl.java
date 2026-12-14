package net.h2020.maps;

import net.h2020.api.H2020;
import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameType;
import net.h2020.api.map.MapService;
import net.h2020.api.map.MapTemplate;
import net.h2020.maps.gen.GeneratedMap;
import net.h2020.maps.gen.LobbyGenerator;
import net.h2020.maps.gen.SwoftyLobbies;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.TreeMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * MapService implementation. On start: cleans stale instance folders, loads every template folder under
 * plugins/Hypixel2020/maps, generates the default procedural rotation for any (family, team count) group that
 * has no maps, then loads (or generates once) the three hub worlds. Everything happens synchronously during
 * module enable, so templates are ready before any game can be created.
 *
 * Optional config section "maps":
 * main-lobby-world / bedwars-lobby-world / skywars-lobby-world (use an existing world folder instead).
 */
public final class MapServiceImpl implements MapService {
    /** Bumped when the hub spawn/NPC table changes, so an old lobby-npcs.yml is rewritten. */
    static final int LOBBY_VERSION = 2;

    final JavaPlugin plugin;
    private final Logger log;
    final File mapsDir;
    Slime slime;

    /** Import one staged world folder into the slime store under an explicit id (used by /lattice slimeimport). */
    public boolean importSlime(String folder, String slimeId) {
        if (slime == null) return false;
        java.io.File src = new java.io.File(folder);
        if (!src.isDirectory()) return false;
        return slime.importFolder(src, slimeId);
    }

    /** Is the slime store attached? */
    public boolean hasSlime() { return slime != null; }
    private final Map<String, StoredMapTemplate> templates = new LinkedHashMap<String, StoredMapTemplate>();
    /** instance world name (lower case) -> template */
    final Map<String, StoredMapTemplate> instances = new ConcurrentHashMap<String, StoredMapTemplate>();
    private World mainLobby, bedwarsLobby, skywarsLobby, duelsLobby;
    private volatile boolean ready;
    /** in-game map editor, created by MapsModule once the service is up */
    net.h2020.maps.MapEditService editor;

    public MapServiceImpl(JavaPlugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        this.mapsDir = new File(plugin.getDataFolder(), "maps");
    }

    // ============================================================================================ lifecycle
    public void start() {
        long t0 = System.currentTimeMillis();
        if (!mapsDir.isDirectory() && !mapsDir.mkdirs()) log.warning("[maps] could not create " + mapsDir);
        writeFormatHelp();
        cleanupStale();
        // slime worlds: optional, and only for maps already converted, so a server without the world manager is unchanged
        Slime slime = Slime.install(log);
        this.slime = slime;
        loadAll();
        pruneWorldFolders();
        if (!lobbiesFromSlime()) finishBoot(t0);
        if (slime != null) {
            int n = 0;
            for (StoredMapTemplate t : templates.values()) {
                if (!slime.has(t.name, t.family())) continue;
                slime.prepare(t.name, t.family());
                n++;
            }
            log.info("[slime] " + n + " map(s) have a slime copy; games and replays on them get their own world");
        }
    }

    /**
     * Second half of the boot. It runs straight away when the lobbies are generated, or a few ticks later when they are
     * clones, because a slime world can only be registered on a later tick. Nothing may use a lobby before this runs.
     */
    private void finishBoot(long t0) {
        loadLobbies();
        writeLobbyNpcs();
        ready = true;
        StringBuilder sb = new StringBuilder();
        for (StoredMapTemplate t : templates.values()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(t.name).append(' ').append(t.teamCounts);
        }
        log.info("[maps] ready in " + (System.currentTimeMillis() - t0) + "ms: " + templates.size() + " templates (" + sb + ")");
        // anybody who connected during the deferred boot landed in the fallback world: put them where they belong
        final net.h2020.api.game.GameManager gm = net.h2020.api.H2020.find(net.h2020.api.game.GameManager.class);
        if (gm != null) Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override public void run() {
                for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                    if (gm.gameOf(p) != null) continue;
                    if (p.getWorld().getName().startsWith(Worlds.INSTANCE_DIR + "/")) continue;
                    if (p.getWorld().equals(mainLobby) || p.getWorld().equals(bedwarsLobby) || p.getWorld().equals(skywarsLobby)) continue;
                    try { gm.sendToLobby(p, null); } catch (Throwable ignored) { }
                }
            }
        }, 1L);
    }

    /**
     * Ask the world manager for the three lobby clones and finish the boot once they are registered. Returns false when
     * there is no slime copy of a lobby, in which case the caller generates them the old way this boot.
     */
    private boolean lobbiesFromSlime() {
        if (slime == null) return false;
        ConfigurationSection cfg = config();
        final String[] names = {cfg.getString("main-lobby-world", "h2020_lobby"),
                cfg.getString("bedwars-lobby-world", "h2020_lobby_bedwars"),
                cfg.getString("skywars-lobby-world", "h2020_lobby_skywars")};
        // an explicitly configured world is somebody's own map: leave it on the folder path
        // an explicitly configured world is somebody's own map: leave it on the folder path. The
        // DUELS hub is a template, not one of these three, so it does not participate here.
        if (!names[0].equals("h2020_lobby") || !names[1].equals("h2020_lobby_bedwars")
                || !names[2].equals("h2020_lobby_skywars")) return false;
        final String[] ids = {"lobby_main", "lobby_bedwars", "lobby_skywars"};
        for (String id : ids) if (!slime.has(id)) return false;
        for (int i = 0; i < ids.length; i++) {
            slime.spawnNamed(ids[i], names[i]);
            log.info("[slime] lobby " + names[i] + " will load from slime");
        }
        final long t0 = System.currentTimeMillis();
        final int[] tries = {0};
        final org.bukkit.scheduler.BukkitTask[] holder = new org.bukkit.scheduler.BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() {
                boolean all = true;
                for (String n : names) if (Bukkit.getWorld(n) == null) all = false;
                if (all) {
                    holder[0].cancel();
                    finishBoot(t0);
                } else if (++tries[0] > 100) {          // ~20 s: build them instead of waiting forever
                    holder[0].cancel();
                    log.warning("[slime] lobbies did not materialise, generating them instead");
                    finishBoot(t0);
                }
            }
        }, 2L, 4L);
        return true;
    }

    /**
     * A configured lobby that lives in the slime store arrives a few ticks after it is asked for. Poll for it, then
     * re-point the lobby fields at it and put anybody who landed in the fallback world where they belong.
     */
    /** Configured lobbies whose slime copy is already requested, so a retry cannot request a second one. */
    private final java.util.Set<String> lobbySpawning = new java.util.HashSet<String>();

    /**
     * The configured lobby is standing up as an empty void world. Ask the slime pool for the real map and, once a copy
     * is handed out, move every player across and re-point the lobby field.
     */
    private void scheduleLobbySwap(final String worldName) {
        final int[] tries = {0};
        final org.bukkit.scheduler.BukkitTask[] holder = new org.bukkit.scheduler.BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() {
                World real = null;
                if (slime != null) real = slime.spawn(worldName, "lobby");
                if (real == null && ++tries[0] <= 200) return;   // ~40 s at 4-tick intervals; the pool refills itself
                holder[0].cancel();
                lobbySpawning.remove(worldName);
                if (real == null) {
                    log.warning("[maps] lobby " + worldName + " has no slime copy yet; the empty world stays");
                    return;
                }
                // re-point the lobby field and move everyone standing in the empty stand-in
                World standIn = Bukkit.getWorld(worldName);
                if (worldName.contains("bedwars")) bedwarsLobby = real;
                else if (worldName.contains("skywars")) skywarsLobby = real;
                else if (worldName.contains("duels")) duelsLobby = real;
                else mainLobby = real;
                final org.bukkit.Location spawn = real.getSpawnLocation();
                if (standIn != null) for (org.bukkit.entity.Player p : standIn.getPlayers()) p.teleport(spawn);
                if (standIn != null && standIn != real) {
                    // the empty world has served its purpose: unload it so nothing can wander into it
                    Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
                        @Override public void run() { if (standIn.getPlayers().isEmpty()) WorldUnloader.unload(standIn); }
                    }, 100L);
                }
                log.info("[maps] lobby " + worldName + " swapped to its slime copy " + real.getName()
                        + " (" + spawn.getBlockX() + "," + spawn.getBlockY() + "," + spawn.getBlockZ() + ")");
            }
        }, 4L, 4L);
    }

    /** A map's blocks live in its slime file once converted, so the world folder is dead weight. */
    private void pruneWorldFolders() {
        if (slime == null) return;
        long freed = 0;
        int n = 0;
        for (StoredMapTemplate t : templates.values()) {
            File w = t.worldFolder();
            if (!w.isDirectory()) continue;
            if (!slime.has(t.name, t.family())) continue;
            long size = Worlds.sizeOf(w);
            if (Worlds.delete(w)) { freed += size; n++; }
        }
        if (n > 0)
            log.info("[maps] removed " + n + " map world folder(s), " + (freed / (1024 * 1024)) + " MB freed; blocks live in slime");
        // copies left behind by the folder path
        File inst = new File(Worlds.container(), Worlds.INSTANCE_DIR);
        File[] old = inst.listFiles();
        if (old != null) for (File f : old) {
            if (!f.isDirectory()) continue;
            if (Bukkit.getWorld(Worlds.INSTANCE_DIR + "/" + f.getName()) != null) continue;
            Worlds.delete(f);
        }
    }

    public void shutdown() {
        ready = false;
        for (World w : new ArrayList<World>(Bukkit.getWorlds())) {
            StoredMapTemplate t = instances.get(w.getName().toLowerCase());
            if (t != null) {
                try { t.destroyNow(w); } catch (Throwable e) { log.log(Level.WARNING, "[maps] failed to remove " + w.getName(), e); }
            }
        }
        instances.clear();
    }

    public boolean isReady() { return ready; }

    public MapEditService editor() { return editor; }

    private ConfigurationSection config() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("maps");
        return s != null ? s : new YamlConfiguration();
    }

    /** Remove instance folders and half-finished generation worlds left by a crash. */
    private void cleanupStale() {
        File inst = new File(Worlds.container(), Worlds.INSTANCE_DIR);
        if (inst.isDirectory()) {
            File[] files = inst.listFiles();
            if (files != null) for (File f : files) {
                if (Bukkit.getWorld(Worlds.INSTANCE_DIR + "/" + f.getName()) == null) Worlds.delete(f);
            }
        }
        File[] roots = Worlds.container().listFiles();
        if (roots != null) for (File f : roots)
            if (f.isDirectory() && f.getName().startsWith(Worlds.GEN_PREFIX) && Bukkit.getWorld(f.getName()) == null) Worlds.delete(f);
    }

    // ============================================================================================ templates
    @Override
    public void reload() {
        templates.clear();
        loadAll();
    }

    @Override
    public int convertToSlime(String mapName) {
        if (slime == null) return -1;
        int done = 0;
        java.util.List<StoredMapTemplate> todo = new java.util.ArrayList<StoredMapTemplate>();
        if (mapName == null || mapName.equalsIgnoreCase("all")) todo.addAll(templates.values());
        else {
            StoredMapTemplate t = lookup(mapName);
            if (t == null) return -2;
            todo.add(t);
        }
        if (mapName == null || mapName.equalsIgnoreCase("all")) {
            // the lobbies are still Minecraft-format folders on disk; they go into the same store so every world this
            // server owns is in one format
            World[] lobbies = {mainLobby, bedwarsLobby, skywarsLobby};
            String[] ids = {"lobby_main", "lobby_bedwars", "lobby_skywars"};
            for (int i = 0; i < lobbies.length; i++) {
                if (lobbies[i] == null) continue;
                if (slime.has(ids[i])) { done++; continue; }
                if (convertWorld(lobbies[i].getWorldFolder(), ids[i], lobbies[i].getName())) done++;
            }
        }
        for (StoredMapTemplate t : todo) {
            // nested by family so a Bedwars 'Frost' and a Skywars 'Frost' cannot share one file
            String id = Slime.id(t.family(), t.name);
            if (slime.has(t.name, t.family())) { slime.prepare(t.name, t.family()); done++; continue; }
            // the importer refuses a folder that is inside a loaded world, so stage a copy outside the server world list
            File stage = new File(plugin.getDataFolder(), "swm_import/" + t.name);
            Worlds.delete(stage);
            try {
                Worlds.copyWorld(t.worldFolder(), stage);
            } catch (IOException e) {
                log.warning("[slime] could not stage " + t.name + ": " + e.getMessage());
                continue;
            }
            if (slime.importFolder(stage, id)) {
                slime.prepare(t.name, t.family());
                Worlds.delete(t.worldFolder());   // the blocks are in the slime file now
                done++;
            }
            Worlds.delete(stage);
        }
        return done;
    }

    /** Stage a copy of a world folder and import it, because the importer refuses a folder that is loaded. */
    private boolean convertWorld(File worldFolder, String slimeId, String label) {
        File stage = new File(plugin.getDataFolder(), "swm_import/" + slimeId);
        Worlds.delete(stage);
        try {
            Worlds.copyWorld(worldFolder, stage);
        } catch (IOException e) {
            log.warning("[slime] could not stage " + label + ": " + e.getMessage());
            return false;
        }
        boolean ok = slime.importFolder(stage, slimeId);
        Worlds.delete(stage);
        if (ok) log.info("[slime] " + label + " stored as " + slimeId);
        return ok;
    }

    @Override
    public java.util.List<String> slimeMaps() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (slime == null) return out;
        for (StoredMapTemplate t : templates.values()) if (slime.has(t.name, t.family())) out.add(t.name);
        return out;
    }

    /** Folder a map lives in, or null if there is no such map. */
    public java.io.File folderOf(String name) {
        StoredMapTemplate t = lookup(name);
        if (t == null) return null;
        java.io.File f = t.folder();
        java.io.File[] candidates = {f, f.getAbsoluteFile(), new java.io.File(familyDir(t.family), f.getName()),
                new java.io.File(mapsDir, f.getName())};
        for (java.io.File c : candidates) {
            if (new java.io.File(c, MapFiles.MAP_YML).isFile()) return c;
            if (c.getParentFile() != null && new java.io.File(c.getParentFile(), MapFiles.MAP_YML).isFile()) {
                return c.getParentFile();
            }
        }
        return null;
    }

    /** Bed Wars and SkyWars maps live in their own folder so nobody has to read map.yml to tell them apart. */
    public java.io.File familyDir(GameFamily f) {
        return new java.io.File(mapsDir, f.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void loadAll() {
        templates.clear();
        File[] dirs = mapsDir.listFiles();
        if (dirs == null) return;
        java.util.Arrays.sort(dirs);
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            // every family gets its own subfolder; a family added later used to be skipped here entirely, which is
            // why four imported duels maps sat on disk and the queue still said "no maps"
            if (dir.getName().equalsIgnoreCase("bedwars") || dir.getName().equalsIgnoreCase("skywars")
                    || dir.getName().equalsIgnoreCase("duels")) {
                File[] inner = dir.listFiles();
                if (inner == null) continue;
                java.util.Arrays.sort(inner);
                for (File m : inner) if (m.isDirectory()) loadOne(m);
                continue;
            }
            if (new File(dir, MapFiles.MAP_YML).isFile()) {
                // an old flat map: read it, put it where it belongs, and carry on from the new path
                File moved = migrate(dir);
                if (moved != null) { loadOne(moved); continue; }
            }
            if (new File(dir, "level.dat").isFile() || new File(dir, "world").isDirectory())
                log.warning("[maps] " + dir.getName() + " has no map.yml - skipped (see maps/FORMAT.txt)");
        }
    }

    /** Read one map folder. */
    private void loadOne(File dir) {
            if (!new File(dir, MapFiles.MAP_YML).isFile()) {
                if (new File(dir, "level.dat").isFile() || new File(dir, "world").isDirectory())
                    log.warning("[maps] " + dir.getName() + " has no map.yml - skipped (see maps/FORMAT.txt)");
                return;
            }
            try {
                StoredMapTemplate t = MapFiles.read(this, dir);
                if (!new File(t.worldFolder(), "level.dat").isFile() && (slime == null || !slime.has(t.name, t.family()))) {
                    log.warning("[maps] " + dir.getName() + ": no block data - neither world/level.dat nor "
                            + "slime_worlds/" + Slime.id(t.name) + ".swofty. Copy the shipped slime_worlds/ folder next to"
                            + " the jars, or run /lattice convert " + t.name);
                    return;
                }
                register(t);
            } catch (Throwable e) {
                log.warning("[maps] could not load map " + dir.getName() + ": " + e.getMessage());
            }
    }

    /**
     * Move a map that still sits at maps/&lt;name&gt; into maps/bedwars/&lt;name&gt; or maps/skywars/&lt;name&gt;, using the
     * family in its map.yml. Returns the new folder, or null when it could not be read or moved.
     */
    private File migrate(File dir) {
        try {
            StoredMapTemplate t = MapFiles.read(this, dir);
            File dest = new File(familyDir(t.family), dir.getName());
            if (dest.isDirectory()) {
                // the map is already filed away: the flat folder is the copy an older install left behind
                StoredMapTemplate there = MapFiles.read(this, dest);
                if (there.name.equalsIgnoreCase(t.name) && there.family == t.family) {
                    Worlds.delete(dir);
                    log.info("[maps] removed duplicate flat copy of " + t.name);
                } else {
                    log.warning("[maps] " + dir.getName() + " already exists in " + dest.getParentFile().getName()
                            + "/ with a different map.yml - leaving the flat copy alone");
                }
                return null;
            }
            if (!dest.getParentFile().isDirectory() && !dest.getParentFile().mkdirs()) return null;
            try {
                java.nio.file.Files.move(dir.toPath(), dest.toPath());
            } catch (Exception moveFailed) {
                // a different filesystem or a locked world folder: copy then remove
                Worlds.copyWorld(dir, dest);
                Worlds.delete(dir);
            }
            log.info("[maps] moved " + dir.getName() + " into maps/" + dest.getParentFile().getName() + "/");
            return dest;
        } catch (Throwable e) {
            log.warning("[maps] could not move " + dir.getName() + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Registry key for a map: family and name.
     *
     * <p>A map NAME is not unique across families. The archive holds a Bedwars and a Duels
     * 'Lighthouse', 'Rooftop', 'Mirage' and 'Grave', and an Agni Temple in both Duels and Skywars -
     * about 95 collisions in the current set. Keying on the name alone silently skipped every second
     * one ("duplicate map name ... - skipped" on every boot) and left those maps unreachable by
     * lookup, which is a whole family's worth of arenas for the same label.
     */
    private static String key(GameFamily family, String name) {
        return (family == null ? "?" : family.name().toLowerCase(Locale.ROOT))
                + "/" + (name == null ? "" : name.toLowerCase(Locale.ROOT));
    }

    /**
     * Look a map up by bare name.
     *
     * <p>Commands take a bare name, and a name can exist in more than one family. This returns the
     * first match in enum order, which is enough for `/lattice edit Airshow`; anything that cares
     * which family must ask with {@link #byName(GameFamily, String)} or filter by family itself.
     */
    private StoredMapTemplate lookup(String name) {
        if (name == null) return null;
        String want = name.toLowerCase(Locale.ROOT);
        for (GameFamily f : GameFamily.values()) {
            StoredMapTemplate t = templates.get(key(f, name));
            if (t != null) return t;
        }
        // a folder-name match, for a map whose yml name differs from its id
        for (StoredMapTemplate t : templates.values())
            if (t.name.toLowerCase(Locale.ROOT).equals(want)) return t;
        return null;
    }

    /** Exact lookup within a family - the only unambiguous form when names are reused. */
    @Override
    public MapTemplate byName(GameFamily family, String name) {
        if (name == null) return null;
        StoredMapTemplate t = templates.get(key(family, name));
        if (t != null) return t;
        for (StoredMapTemplate s : templates.values())
            if (s.family == family && s.name.equalsIgnoreCase(name)) return s;
        return null;
    }

    private void register(StoredMapTemplate t) {
        String k = key(t.family, t.name);
        if (templates.containsKey(k)) {
            StoredMapTemplate other = templates.get(k);
            log.warning("[maps] duplicate map " + t.family + " " + t.name + " in " + t.folder
                    + " - skipped (already loaded from " + other.folder + ")");
            return;
        }
        templates.put(k, t);
    }

    // ============================================================================================ lobbies
    private void loadLobbies() {
        ConfigurationSection cfg = config();
        mainLobby = lobby(cfg.getString("main-lobby-world", ""), LobbyGenerator.MAIN, 0);
        bedwarsLobby = lobby(cfg.getString("bedwars-lobby-world", ""), LobbyGenerator.BEDWARS, 1);
        skywarsLobby = lobby(cfg.getString("skywars-lobby-world", ""), LobbyGenerator.SKYWARS, 2);
        // Duels has its own hub on Hypixel, and it is a real one from the archive rather than a
        // generated stand-in. duelsLobby used to be assigned only inside a slime-swap path, so it was
        // null on a normal boot and every Duels queue sent players to the SkyWars hub.
        final String duels = cfg.getString("duels-lobby-world", DEFAULT_DUELS_LOBBY);
        if (duels == null || duels.isEmpty()) {
            duelsLobby = null;
            return;
        }
        duelsLobby = lobbyFromTemplate(duels);
        if (duelsLobby != null) return;
        // finishBoot runs before every template is registered and the clone itself takes seconds, so a
        // single retry was doomed. Poll until the hub stands, then stop: the Duels default is worth
        // waiting for because otherwise every Duels queue lands on the SkyWars hub.
        final int[] dtries = {0};
        final org.bukkit.scheduler.BukkitTask[] dtask = new org.bukkit.scheduler.BukkitTask[1];
        dtask[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() {
                if (duelsLobby != null) { dtask[0].cancel(); return; }
                duelsLobby = lobbyFromTemplate(duels);
                if (duelsLobby != null) {
                    log.info("[maps] Duels lobby ready: " + duels);
                    dtask[0].cancel();
                } else if (++dtries[0] > 150) {
                    log.warning("[maps] no Duels lobby after 30s; tried '" + duels
                            + "' - set duels-lobby-world in config.yml");
                    dtask[0].cancel();
                }
            }
        }, 20L, 4L);
    }

    /** The Duels hub used when config.yml does not name one. */
    public static final String DEFAULT_DUELS_LOBBY = "Duels Lobby 2021";

    /**
     * Stand up a hub from a lobby MAP TEMPLATE rather than from a world name.
     *
     * <p>The archive ships eight Duels lobbies as `lobby`-tagged maps (2018, 2021, and six seasonal
     * ones), the same way it ships the Bed Wars hubs. They are templates in the slime store, not
     * worlds, so they are cloned under a stable name and reused; that is what makes both the default
     * Duels hub and a player's pick of "Summer Duels Lobby 2025" actually appear.
     */
    private World lobbyFromTemplate(String templateName) {
        MapTemplate t = byName(templateName);
        if (t == null) {
            log.warning("[maps] " + templateName + " is not a loaded map template");
            return null;
        }
        final String worldName = CHOICE_PREFIX + Slime.id(templateName);
        World w = Bukkit.getWorld(worldName);
        if (w != null) return w;
        if (slime == null) return null;
        // spawnNamed is keyed by the SLIME id, not by the map's display name: the store nests worlds
        // by family ("duels/duels_lobby_2021"), so passing "Duels Lobby 2021" found no template and
        // every Duels lobby silently failed to stand up.
        final String slimeId = Slime.id(t.family(), t.name());
        // request the clone exactly once: a second spawnNamed for the same name throws "already exists"
        // inside the world manager and the world is left half-built. The poll below waits for it.
        if (choiceSpawning.add(worldName)) slime.spawnNamed(slimeId, worldName);
        final int[] tries = {0};
        final org.bukkit.scheduler.BukkitTask[] task = new org.bukkit.scheduler.BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() {
                World got = Bukkit.getWorld(worldName);
                if (got != null) {
                    choiceSpawning.remove(worldName);
                    if (worldName.toLowerCase(Locale.ROOT).contains("duels")) duelsLobby = got;
                    log.info("[maps] lobby " + worldName + " standing");
                    task[0].cancel();
                    return;
                }
                // a lobby template is ~850KB of slime data and the clone plus chunk generation takes
                // seconds, not ticks: 100 polls at 4 ticks gave up after 5s and the world then loaded
                // fine a moment later. 30s is the real budget.
                if (++tries[0] > 150) {
                    log.warning("[maps] lobby " + worldName + " never materialised after 30s");
                    choiceSpawning.remove(worldName);
                    task[0].cancel();
                }
            }
        }, 4L, 4L);
        return null;
    }

    private World lobby(String override, String name, int kind) {
        try {
            if (override != null && !override.isEmpty()) {
                World w = Bukkit.getWorld(override);
                // A slime copy outranks a world folder. The stand-in void world that keeps the boot alive writes its
                // own folder, so if the folder were consulted first the empty world would win from the second boot on
                // and the real lobby would never be reached.
                if (w == null && (slime == null || !slime.has(override))
                        && new File(Worlds.container(), override + "/level.dat").isFile()) {
                    w = Bukkit.createWorld(new org.bukkit.WorldCreator(override));
                }
                // An explicitly configured lobby may live in the slime store: that is how a replacement lobby (the
                // Swofty hub) is installed beside the generated one without overwriting it. spawnNamed is async, so
                // this tick returns the generated fallback and the deferred sweep below moves everyone once the clone
                // has materialised - the same pattern the default lobbies already use.
                if (w == null && slime != null && slime.has(override)) {
                    // The lobby lives in the slime store. spawnNamed cannot be trusted to pin a world name (CSWM hands
                    // the clone an instanced name instead, so the world we asked for never appears), so instead:
                    // stand up an empty void world under the configured name this tick, keep the server bootable, and
                    // let the pool deliver the real lobby - the same path a game's world takes. When it arrives the
                    // players are moved across and the lobby field is re-pointed.
                    Worlds.delete(new File(Worlds.container(), override));
                    w = Worlds.loadVoid(override, org.bukkit.block.Biome.PLAINS, 0.5, 64.5, 0.5);
                    if (w != null) {
                        Worlds.applyRules(w, false);
                        log.info("[maps] lobby " + override + " standing up empty; the slime copy will replace it");
                        scheduleLobbySwap(override);
                    }
                }
                if (w != null) { Worlds.applyRules(w, false); return w; }
                log.warning("[maps] configured lobby world '" + override + "' not found, using generated " + name);
            }
            World loaded = Bukkit.getWorld(name);
            if (loaded != null) {
                Worlds.applyRules(loaded, false);
                loaded.setSpawnLocation(0, LobbyGenerator.PY + 1, 0);
                for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 1; cz++) loaded.loadChunk(cx, cz, true);
                return loaded;
            }
            File dir = new File(Worlds.container(), name);
            File marker = new File(dir, "h2020-lobby.yml");
            boolean fresh = !marker.isFile() || YamlConfiguration.loadConfiguration(marker).getInt("version", 0) < LOBBY_VERSION;
            GeneratedMap gm = null;
            if (fresh) {
                log.info("[maps] generating lobby world " + name + "...");
                Worlds.delete(dir);
                gm = kind == 0 ? LobbyGenerator.main(31L) : kind == 1 ? LobbyGenerator.bedwars(32L) : LobbyGenerator.skywars(33L);
            }
            org.bukkit.block.Biome biome = gm != null ? gm.biome : org.bukkit.block.Biome.PLAINS;
            if (gm == null && marker.isFile()) {
                try { biome = org.bukkit.block.Biome.valueOf(YamlConfiguration.loadConfiguration(marker).getString("biome", "PLAINS")); }
                catch (IllegalArgumentException ignored) {}
            }
            World w = Worlds.loadVoid(name, biome, 0.5, LobbyGenerator.PY + 1, 0.5);
            if (w == null) throw new IllegalStateException("could not load " + name);
            if (gm != null) {
                w.setAutoSave(true);
                gm.canvas.flush(w, log);
                w.setSpawnLocation(0, LobbyGenerator.PY + 1, 0);
                Worlds.saveFully(w, log);
                YamlConfiguration y = new YamlConfiguration();
                y.set("version", LOBBY_VERSION);
                y.set("biome", gm.biome.name());
                y.set("generated", System.currentTimeMillis());
                y.save(marker);
            }
            Worlds.applyRules(w, false);
            w.setSpawnLocation(0, LobbyGenerator.PY + 1, 0);
            for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 1; cz++) w.loadChunk(cx, cz, true);
            return w;
        } catch (Throwable e) {
            log.log(Level.SEVERE, "[maps] lobby " + name + " unavailable", e);
            return null;
        }
    }

    /** plugins/Hypixel2020/lobby-npcs.yml: NPC pad positions for core (x,y,z,yaw per key). */
    private void writeLobbyNpcs() {
        File f = new File(plugin.getDataFolder(), "lobby-npcs.yml");
        if (f.isFile() && YamlConfiguration.loadConfiguration(f).getInt("version", 0) >= LOBBY_VERSION) return;
        YamlConfiguration y = new YamlConfiguration();
        y.options().header("Spawn and NPC pads of the hubs (written by the maps module). Positions are feet\n"
                + "positions; yaw is degrees. The coordinates are Swofty's Hypixel recreation's own. Top-level\n"
                + "bedwars/skywars are the main lobby game NPCs; *_lobby sections hold the per-mode NPCs of the\n"
                + "family lobbies. Keys under extra.* are that hub's other NPCs, kept for holograms and later NPCs.");
        y.set("version", LOBBY_VERSION);
        // The hubs are Swofty's maps now, so their spawn and NPC pads come from that project rather than from the
        // generator. LobbyGenerator still builds a hub when no slime copy exists, and its numbers stay reachable
        // through generated() below.
        y.set("world", SwoftyLobbies.MAIN);
        y.set("spawn", pos(SwoftyLobbies.spawn(SwoftyLobbies.MAIN)));
        for (Map.Entry<String, double[]> e : SwoftyLobbies.pads(SwoftyLobbies.MAIN).entrySet()) {
            y.set(e.getKey(), pos(e.getValue()));
        }
        section(y, "bedwars_lobby", SwoftyLobbies.BEDWARS, SwoftyLobbies.pads(SwoftyLobbies.BEDWARS));
        section(y, "skywars_lobby", SwoftyLobbies.SKYWARS, SwoftyLobbies.pads(SwoftyLobbies.SKYWARS));
        try {
            y.save(f);
        } catch (IOException e) {
            log.warning("[maps] could not write " + f + ": " + e.getMessage());
        }
    }

    private static void section(YamlConfiguration y, String key, String world, Map<String, double[]> pads) {
        y.set(key + ".world", world);
        y.set(key + ".spawn", pos(SwoftyLobbies.spawn(world)));
        for (Map.Entry<String, double[]> e : pads.entrySet()) y.set(key + "." + e.getKey(), pos(e.getValue()));
    }

    private static Map<String, Object> pos(double[] p) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("x", p[0]); m.put("y", p[1]); m.put("z", p[2]); m.put("yaw", (double) (float) p[3]);
        return m;
    }

    private void writeFormatHelp() {
        File f = new File(mapsDir, "FORMAT.txt");
        if (f.isFile()) {
            try {
                String old = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                if (old.contains("maps/bedwars/")) return;   // current text already
            } catch (IOException ignored) {
                return;
            }
        }
        String text = "Lattice maps\r\n"
                + "============\r\n"
                + "Bed Wars and SkyWars maps are kept apart:\r\n\r\n"
                + "  maps/bedwars/<folder>/world + map.yml\r\n"
                + "  maps/skywars/<folder>/world + map.yml\r\n\r\n"
                + "A map left at maps/<folder> is moved into the right folder on boot using the family in its map.yml.\r\n"
                + "Each map is <folder>/world (a normal Minecraft 1.8 world folder) plus <folder>/map.yml.\r\n"
                + "Generated maps are rebuilt when deleted. To import a community map, copy its world folder into\r\n"
                + "<folder>/world and write map.yml like the generated ones:\r\n\r\n"
                + "name: My Map\r\nfamily: BEDWARS            # or SKYWARS\r\nteams: [8]                 # bedwars 8 or 4, skywars 12 (solo) or 8 (teams)\r\n"
                + "build-limit: 91\r\nbiome: PLAINS\r\nbounds: {min: {x: -120, y: 0, z: -120}, max: {x: 120, y: 91, z: 120}}\r\n"
                + "points:\r\n  waiting.lobby: [{x: 0.5, y: 106, z: 0.5}]\r\n  spectator: [{x: 0.5, y: 95, z: 0.5}]\r\n  mid: [{x: 0.5, y: 69, z: 5.5}]\r\n"
                + "  team.red.spawn: [{x: -27.5, y: 66, z: -80.5, yaw: 0}]\r\n  team.red.bed: [\"-28,66,-74\", \"-28,66,-73\"]   # foot then head\r\n"
                + "  team.red.generator: [{x: -27.5, y: 66, z: -85.5}]\r\n  team.red.shop: [{x: -33.5, y: 66, z: -80.5, yaw: 90}]\r\n"
                + "  team.red.upgrades: [{x: -21.5, y: 66, z: -80.5, yaw: 270}]\r\n  team.red.base: [\"-41,53,-91\", \"-15,79,-65\"]   # min, max\r\n"
                + "  gen.diamond: [...]\r\n  gen.emerald: [...]\r\n\r\n"
                + "SkyWars keys: island.<i>.cage (feet position inside the cage), island.<i>.chests (block positions),\r\n"
                + "island.<i>.bounds (min,max), mid.chests. Team colours: red blue green yellow aqua white pink gray.\r\n"
                + "Points may also be written as nested YAML (team: {red: {spawn: [...]}}) or as \"x,y,z[,yaw]\" strings.\r\n";
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8);
            w.write(text);
        } catch (IOException ignored) {
        } finally {
            if (w != null) try { w.close(); } catch (IOException ignored) {}
        }
    }

    // ============================================================================================ MapService
    @Override
    public List<MapTemplate> templates(GameFamily family) {
        List<MapTemplate> l = new ArrayList<MapTemplate>();
        for (StoredMapTemplate t : templates.values()) if (family == null || t.family == family) l.add(t);
        for (MapTemplate t : virtual.values()) if (family == null || t.family() == family) l.add(t);
        return Collections.unmodifiableList(l);
    }

    /**
     * Maps that can host this mode.
     *
     * <p>Family and team count are not enough for DUELS: all 142 duels worlds are two-team maps, so a
     * Sumo duel was being handed a Bridge arena or a Spleef court. The pool a map came from is carried
     * in its tags (imported from the archive's own folder: 'sumo', 'bridge', 'spleef'...) and this
     * filters on it. A map with NO arena tag is kept, so an imported map nobody has tagged yet still
     * queues rather than silently disappearing; 'lobby' maps are always excluded because they are a
     * hub, not a place to fight.
     */
    @Override
    public List<MapTemplate> templatesFor(net.h2020.api.game.GameMode type) {
        List<MapTemplate> l = new ArrayList<MapTemplate>();
        if (type == null) return l;
        List<String> off = disabledTags();
        String want = poolTagFor(type);
        for (StoredMapTemplate t : templates.values()) {
            if (t.family != type.family() || !t.teamCounts.contains(type.teams()) || taggedOff(t, off)) continue;
            if (isLobby(t)) continue;
            if (want != null && hasArenaTag(t) && !t.tags().contains(want)) continue;
            l.add(t);
        }
        for (MapTemplate t : virtual.values())
            if (t.family() == type.family() && t.supportedTeamCounts().contains(type.teams())) l.add(t);
        return Collections.unmodifiableList(l);
    }

    /** Arena pool tags, which are exactly the archive's duels folders. */
    private static final java.util.Set<String> POOL_TAGS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "sumo", "bridge", "spleef", "bowspleef", "bedwars", "bedrush", "skywars", "quake", "parkour", "uhc",
            "classic"));

    /** The pool tag this mode wants, or null when the mode does not care. */
    private static String poolTagFor(net.h2020.api.game.GameMode type) {
        String id = type.id() == null ? "" : type.id().toLowerCase(Locale.ROOT);
        if (type.family() != GameFamily.DUELS) return null;
        if (id.equals("duels_sumo")) return "sumo";
        if (id.equals("duels_uhc")) return "uhc";
        if (id.contains("bridge")) return "bridge";
        if (id.contains("spleef")) return "spleef";
        if (id.contains("parkour")) return "parkour";
        if (id.contains("quake")) return "quake";
        // classic, boxing, nodebuff, combo, op and bow are all fought on the plain arena capture
        return "classic";
    }

    /** True when the map carries any arena-pool tag, i.e. somebody has told us what it is. */
    private static boolean hasArenaTag(MapTemplate t) {
        for (String tag : t.tags()) if (POOL_TAGS.contains(tag)) return true;
        return false;
    }

    /** A duels/skywars hub is not an arena. */
    private static boolean isLobby(MapTemplate t) {
        return t.tags().contains("lobby");
    }

    /** Tags switched off in config.yml (maps/disabled-tags), lower case. */
    public List<String> disabledTags() {
        List<String> out = new ArrayList<String>();
        ConfigurationSection c = config();
        if (c.isList("disabled-tags")) {
            for (Object o : c.getList("disabled-tags")) addTag(out, String.valueOf(o));
        } else if (c.contains("disabled-tags")) {
            for (String t : c.getString("disabled-tags", "").split(",")) addTag(out, t);
        }
        return out;
    }

    private static void addTag(List<String> out, String raw) {
        String t = raw.trim().toLowerCase(Locale.ROOT);
        if (!t.isEmpty() && !out.contains(t)) out.add(t);
    }

    /** A map is off when any of its tags is switched off; an untagged map can never be switched off. */
    public static boolean taggedOff(StoredMapTemplate t, List<String> off) {
        if (off.isEmpty()) return false;
        for (String tag : t.tags) if (off.contains(tag)) return true;
        return false;
    }

    /** Every tag in use, with how many maps carry it and whether config has it switched off. */
    public java.util.Map<String, int[]> tagSummary() {
        java.util.Map<String, int[]> m = new java.util.TreeMap<String, int[]>();
        for (StoredMapTemplate t : templates.values())
            for (String tag : t.tags) {
                int[] n = m.get(tag);
                if (n == null) m.put(tag, n = new int[2]);
                n[0]++;
            }
        List<String> off = disabledTags();
        for (String tag : off) {
            int[] n = m.get(tag);
            if (n == null) m.put(tag, n = new int[2]);
            n[1] = 1;
        }
        return m;
    }

    @Override
    public MapTemplate byName(String name) {
        if (name == null) return null;
        StoredMapTemplate t = lookup(name);
        if (t != null) return t;
        MapTemplate v = virtual.get(name.toLowerCase(Locale.ROOT));
        if (v != null) return v;
        for (StoredMapTemplate s : templates.values())
            if (s.folder.getName().equalsIgnoreCase(name) || s.name.replace(" ", "").equalsIgnoreCase(name.replace(" ", "").replace("_", "")))
                return s;
        return null;
    }

    @Override
    public World mainLobby() {
        if (mainLobby != null && Bukkit.getWorld(mainLobby.getUID()) == null) mainLobby = null;
        return mainLobby;
    }

    /**
     * Is this lobby world a real, complete map yet?
     *
     * <p>Not the same as "does it exist". At boot each configured hub stands up as an EMPTY void world and is swapped
     * for the slime copy a few ticks later. Anything that only null-checks the world sees "ready" during that window,
     * drops players or bots in, and they fall through the floor - which is what produced hundreds of "fell out of the
     * world" lines in a single boot. A world is only ready once nothing is still being spawned for it AND there is
     * solid ground under its spawn.
     */
    public boolean lobbyReady(World w) {
        if (w == null) return false;
        String name = w.getName();
        for (String spawning : lobbySpawning) {
            // a swap or first spawn is still pending for this hub - whatever is standing is the placeholder
            if (name.equals(spawning) || name.contains(spawning)) return false;
        }
        org.bukkit.Location sp = w.getSpawnLocation();
        if (sp == null) return false;
        return w.getBlockAt(sp.getBlockX(), sp.getBlockY() - 1, sp.getBlockZ()).getType() != org.bukkit.Material.AIR;
    }

    /** The main lobby, ready to receive players. */
    public boolean mainLobbyReady() { return lobbyReady(mainLobby()); }

    @Override
    public World familyLobby(GameFamily family) {
        if (family == null) return mainLobby();
        World w = family == GameFamily.BEDWARS ? bedwarsLobby
                : family == GameFamily.DUELS ? duelsLobby
                : skywarsLobby;
        if (w != null && Bukkit.getWorld(w.getUID()) == null) w = null;
        return w != null ? w : mainLobby();
    }

    /**
     * The hub this player wants for a family, honouring their settings choice and falling back to the
     * server default.
     *
     * <p>A lobby world is not an arena, so it never comes from the map queue; it is either the
     * configured default for the family or the world the player picked in /settings. The choice is
     * stored per player and per family in profiles.yml, and a pick is validated here: a world that no
     * longer exists (a seasonal lobby removed from rotation) falls back rather than stranding the
     * player in the void.
     */
    /**
     * The hub a player should be sent to for a family: their pick if it resolves, else the default.
     *
     * <p>Returns null when the pick exists but its lobby has not been cloned yet, and that null is
     * deliberate. The alternative - handing back the default and following up with a teleport - is what
     * made a seasonal pick feel broken: the player visibly arrived in the wrong hub, then got yanked.
     * A null tells the caller to hold the player where they are and ask again in a tick, so they go
     * straight to the hub they chose.
     */
    public World lobbyFor(Player player, GameFamily family) {
        if (player == null) return familyLobby(family);
        net.h2020.api.core.ProfileService ps = H2020.find(net.h2020.api.core.ProfileService.class);

        // A joining player has NO family - they are just coming back to the server. Their pick is
        // stored per family (bedwars/skywars/duels), so asking for the "main" key finds nothing and the
        // choice was silently ignored on every login. Resolve it the way a player thinks about it: if
        // they picked exactly one family's hub, that is where they belong, and if they picked several,
        // the most recently chosen one wins.
        if (family == null && ps != null) {
            Resolved pick = latestPick(player, ps);
            if (pick != null) {
                World picked = lobbyByWorldName(pick.world);
                if (picked != null) return picked;
                if (!canStillMaterialise(pick.world)) {
                    // the same dead name, reached on a plain login - heal it and go to the main hub
                    healLobbyChoice(player, null, pick.world);
                    return mainLobby();
                }
                pendingLobby.put(player.getUniqueId(), pick.world);
                return null;
            }
            return mainLobby();
        }

        String want = ps == null ? null : ps.lobbyChoice(player, family.name());
        if (want == null || want.isEmpty()) return familyLobby(family);
        World picked = lobbyByWorldName(want);
        if (picked != null) return picked;
        if (!canStillMaterialise(want)) {
            // The stored name does not match any hub, and nothing is being cloned for it, so waiting is
            // pointless - this is the "stuck forever" case: a pick made while a lobby was mid-clone, or a
            // name saved under an older naming scheme. Drop it and use the default rather than leave the
            // player hanging in limbo every single time they join.
            healLobbyChoice(player, family, want);
            return familyLobby(family);
        }
        // the clone is in flight: report "not ready" rather than the wrong hub
        pendingLobby.put(player.getUniqueId(), want);
        return null;
    }

    /**
     * Whether a stored hub name could still become a world.
     *
     * <p>True when a clone for it is already being built, or when the name matches a hub the server actually
     * has. A name that satisfies neither is dead - there is nothing to wait for - and the caller should fall
     * back instead of parking the player. This is the distinction between "your seasonal lobby is still
     * loading" and "the lobby you picked no longer exists".
     */
    private boolean canStillMaterialise(String name) {
        if (name == null || name.isEmpty()) return false;
        if (choiceSpawning.contains(Slime.id(name))) return true;
        String key = name.toLowerCase(Locale.ROOT);
        for (StoredMapTemplate t : templates.values()) {
            if (!t.tags().contains("lobby")) continue;
            if (t.name().toLowerCase(Locale.ROOT).equals(key)) return true;
        }
        // the configured hubs count, and a world for it may already be standing
        for (World w : new World[]{mainLobby, bedwarsLobby, skywarsLobby, duelsLobby})
            if (w != null && w.getName().equalsIgnoreCase(name)) return true;
        String stable = CHOICE_PREFIX + Slime.id(name);
        if (Bukkit.getWorld(stable) != null) return true;
        for (World w : Bukkit.getWorlds())
            if (w.getName().toLowerCase(Locale.ROOT).startsWith("instances/swm_" + key)) return true;
        return false;
    }

    /** Public view of {@link #canStillMaterialise}, for the /lattice lobbyprobe check. */
    public boolean canStillMaterialiseForProbe(String name) { return canStillMaterialise(name); }

    /**
     * Forget a hub choice that can never be honoured.
     *
     * <p>Written back to the profile so it stays fixed - a self-healing fallback that only corrected the
     * teleport would leave the bad name in {@code profiles.yml} and re-trigger on every login.
     */
    private void healLobbyChoice(Player player, GameFamily family, String bad) {
        log.warning("[lobby] " + player.getName() + " had " + family + " hub '" + bad
                + "' which matches no hub - clearing it and using the default");
        try {
            net.h2020.api.core.ProfileService ps = H2020.find(net.h2020.api.core.ProfileService.class);
            if (ps instanceof net.h2020.core.profile.ProfileServiceImpl) {
                net.h2020.core.profile.ProfileServiceImpl impl = (net.h2020.core.profile.ProfileServiceImpl) ps;
                impl.healLobbyChoice(player, bad);
            }
        } catch (Throwable ignored) { }
    }

    /** A lobby a player picked, and which family picked it. */
    private static final class Resolved {
        final String world, family;
        Resolved(String world, String family) { this.world = world; this.family = family; }
    }

    /**
     * The pick to honour when no family is named: the most recently stored one.
     *
     * <p>Ordering comes from {@code profiles.yml}, where a re-set key is re-inserted and therefore
     * loads last - so the last entry in the loaded map is the newest choice. That is a property of the
     * YAML writer rather than a timestamp, so an explicit empty result falls back to the main lobby
     * instead of guessing.
     */
    private Resolved latestPick(Player p, net.h2020.api.core.ProfileService ps) {
        // the profile records when each family was picked, so this is real recency rather than map order
        if (!(ps instanceof net.h2020.core.profile.ProfileServiceImpl)) return null;
        String fam = ((net.h2020.core.profile.ProfileServiceImpl) ps).mostRecentLobbyFamily(p);
        if (fam == null) return null;
        String world = ps.lobbyChoice(p, fam.toUpperCase(java.util.Locale.ROOT));
        return world == null || world.isEmpty() ? null : new Resolved(world, fam);
    }

    /** A pick that is still being cloned, per player, so /settings and the trip can report it. */
    private final Map<java.util.UUID, String> pendingLobby = new java.util.concurrent.ConcurrentHashMap<java.util.UUID, String>();

    /** The pick this player is waiting on, or null. */
    public String pendingLobby(Player p) {
        return p == null ? null : pendingLobby.get(p.getUniqueId());
    }

    /**
     * Is this player's picked hub standing now? Called on a short timer by whoever is holding them.
     *
     * @return the world, or null while it is still being cloned
     */
    public World pickedLobbyReady(Player p, GameFamily family) {
        if (p == null) return null;
        String want = pendingLobby.get(p.getUniqueId());
        if (want == null) return null;
        World w = lobbyByWorldName(want);
        if (w != null) pendingLobby.remove(p.getUniqueId());
        return w;
    }

    /**
     * A lobby world for a pick, spawning it if it is not standing yet.
     *
     * <p>This is the piece that made the picker do nothing. The old version only looked at worlds
     * that were ALREADY loaded: the three configured hubs and whatever an instance happened to be
     * named. Every entry the picker listed was a lobby TEMPLATE that had never been spawned, so the
     * lookup returned null, lobbyFor() fell through to the family default, and the player landed in
     * the same place they were already standing. The menu stored the pick and nothing moved.
     *
     * <p>So a pick now materialises its lobby: if the template is in the slime store it is cloned
     * under a stable world name and reused from then on, and a pick naming something that does not
     * exist at all returns null so the caller falls back rather than dropping the player into void.
     */
    private World lobbyByWorldName(String name) {
        if (name == null || name.isEmpty()) return null;
        String key = name.toLowerCase(Locale.ROOT);
        // the configured hubs first, by the name the config uses
        for (World w : new World[]{mainLobby, bedwarsLobby, skywarsLobby, duelsLobby}) {
            if (w == null) continue;
            if (w.getName().equalsIgnoreCase(name) || Slime.id(w.getName()).equals(key)) return w;
        }
        World direct = Bukkit.getWorld(name);
        if (direct != null) return direct;
        // a lobby instance that is already standing signposts itself as instances/swm_<id>_<n>, and a
        // previous pick under this very name lives at h2020_lobby_choice/<id>
        String stable = CHOICE_PREFIX + Slime.id(name);
        World already = Bukkit.getWorld(stable);
        if (already != null) return already;
        for (World w : Bukkit.getWorlds())
            if (w.getName().toLowerCase(Locale.ROOT).startsWith("instances/swm_" + key)) return w;
        return spawnLobbyChoice(name, stable);
    }

    /** Lobby world names a clone has already been requested for, so a race cannot build one twice. */
    private final java.util.Set<String> choiceSpawning = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** World-name prefix for a lobby spawned because somebody picked it. */
    private static final String CHOICE_PREFIX = "h2020_lobby_choice/";

    /**
     * Clone a picked lobby out of the slime store under a stable name, once.
     *
     * <p>The clone arrives asynchronously - the world manager registers it a tick or two later - so
     * this returns null on the tick it starts and the caller falls back to the family default for
     * that instant. From the next tick on the world exists and the pick resolves to it.
     */
    private World spawnLobbyChoice(String templateName, String worldName) {
        if (slime == null) return null;
        MapTemplate t = byName(templateName);
        if (t == null) return null;
        World standing = Bukkit.getWorld(worldName);
        if (standing != null) return standing;
        // one request per world name, for the same reason as lobbyFromTemplate
        if (choiceSpawning.add(worldName)) slime.spawnNamed(Slime.id(t.family(), t.name()), worldName);
        // the clone is asynchronous and spawnNamed returns null until the template has been fetched,
        // so the caller falls back to the default hub for a tick or two and then lands in the pick
        return Bukkit.getWorld(worldName);
    }

    /** Every lobby world of a family, for the selector: the configured hub plus each `lobby`-tagged map. */
    public java.util.List<String> lobbyChoices(GameFamily family) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String fam = family == null ? "main" : family.name().toLowerCase(Locale.ROOT);
        for (StoredMapTemplate t : templates.values()) {
            if (!t.tags().contains("lobby")) continue;
            // a lobby belongs to the family whose hub it is, which the tagger recorded
            if (!t.tags().contains(fam + "_lobby")) continue;
            out.add(t.name());
        }
        // the configured default hub is a legitimate choice too, and it is what a player returns to
        // when they clear their pick - listing it means the menu never looks empty for a family
        MapTemplate def = familyLobbyTemplate(family);
        if (def != null && !out.contains(def.name())) out.add(0, def.name());
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** The configured default hub for a family, as a template - what the picker lists as "default". */
    public MapTemplate familyLobbyTemplate(GameFamily family) {
        ConfigurationSection cfg = config();
        String name = family == null ? cfg.getString("main-lobby-world", "")
                : family == GameFamily.BEDWARS ? cfg.getString("bedwars-lobby-world", "")
                : family == GameFamily.DUELS ? cfg.getString("duels-lobby-world", DEFAULT_DUELS_LOBBY)
                : cfg.getString("skywars-lobby-world", "");
        if (name == null || name.isEmpty()) return null;
        MapTemplate direct = byName(name);
        if (direct != null) return direct;
        // the Bed Wars and SkyWars hubs are configured by their SLIME id (swofty_lobby_bedwars),
        // which is a world, not a map template, so byName cannot see them. The picker needs the
        // family's lobby MAP, so fall back to the first `lobby`-tagged template of that family.
        String fam = family == null ? "main" : family.name().toLowerCase(Locale.ROOT);
        MapTemplate best = null;
        for (StoredMapTemplate t : templates.values()) {
            if (!t.tags().contains("lobby") || !t.tags().contains(fam + "_lobby")) continue;
            // "Bedwars Lobby 2023" reads as the canonical hub: no season in the name
            boolean seasonal = t.name().toLowerCase(Locale.ROOT).matches(
                    ".*(autumn|winter|spring|summer|christmas|halloween|easter|lunar).*");
            if (!seasonal) return t;
            if (best == null || t.name().compareTo(best.name()) > 0) best = t;
        }
        return best;
    }

    /** Templates with no folder (a family that builds its arenas in code), kept apart from the disk-loaded ones. */
    private final Map<String, MapTemplate> virtual = new LinkedHashMap<String, MapTemplate>();

    @Override
    public void registerTemplate(MapTemplate template) {
        if (template == null || template.name() == null) return;
        virtual.put(template.name().toLowerCase(Locale.ROOT), template);
    }

    @Override
    public void unregisterTemplate(MapTemplate template) {
        if (template != null && template.name() != null) virtual.remove(template.name().toLowerCase(Locale.ROOT));
    }

    @Override
    public MapTemplate templateOf(World w) {
        return w == null ? null : instances.get(w.getName().toLowerCase());
    }
}
