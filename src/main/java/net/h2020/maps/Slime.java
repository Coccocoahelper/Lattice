package net.h2020.maps;

import net.h2020.api.game.GameFamily;
import net.h2020.api.map.SlimeWorlds;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.logging.Logger;

/**
 * Continued Slime World Manager, used for the two things folder copying could not do: a world is materialised from the
 * map's slime file in milliseconds, and every game or replay gets its own copy, so two of them can never share blocks.
 *
 * <p>Spawning is asynchronous. The world manager builds the NMS world on its own thread and registers it on the main
 * one, so {@link #spawn(String, String)} hands out a world that was built earlier and asks for a replacement; when none
 * is ready it answers null and the caller keeps using the old folder copy. Nothing here is required for a game to
 * start, it is only faster and isolated.
 *
 * <p>Reflection is deliberate: the world manager is an optional plugin and must not be a compile dependency.
 */
public final class Slime implements SlimeWorlds.FamilySpawner {
    private final Logger log;
    private final Object plugin;
    private final Object fileLoader;
    private final java.lang.reflect.Method loadWorld, importWorld, worldExists, clone, generateWorld, unloadWorld;

    /** Read-only template per map id. */
    private final Map<String, Object> templates = new ConcurrentHashMap<String, Object>();
    /** Built worlds waiting for a caller, per map id. */
    private final Map<String, Deque<World>> pool = new ConcurrentHashMap<String, Deque<World>>();
    /** Bukkit world name to the slime world behind it, so release() can unload the right one. */
    private final Map<String, Object> live = new ConcurrentHashMap<String, Object>();

    /** Ids with a pool build in flight, so concurrent callers cannot start duplicate clones. */
    private final java.util.Set<String> refilling = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final AtomicInteger seq = new AtomicInteger();

    private Slime(Logger log, Object plugin, Object fileLoader) throws Exception {
        this.log = log;
        this.plugin = plugin;
        this.fileLoader = fileLoader;
        Class<?> slimePlugin = Class.forName("net.swofty.swm.api.SlimePlugin");
        Class<?> loader = Class.forName("net.swofty.swm.api.loaders.SlimeLoader");
        Class<?> slimeWorld = Class.forName("net.swofty.swm.api.world.SlimeWorld");
        this.loadWorld = slimePlugin.getMethod("loadWorld", loader, String.class, boolean.class,
                Class.forName("net.swofty.swm.api.world.properties.SlimePropertyMap"));
        this.importWorld = slimePlugin.getMethod("importWorld", File.class, String.class, loader);
        this.worldExists = loader.getMethod("worldExists", String.class);
        this.clone = slimeWorld.getMethod("clone", String.class);
        this.generateWorld = slimePlugin.getMethod("generateWorld", slimeWorld);
        this.unloadWorld = slimeWorld.getMethod("unloadWorld", boolean.class, String.class);
    }

    /** Attach to the world manager when it is installed; leave folder worlds untouched when it is not. */
    public static Slime install(Logger log) {
        Plugin p = Bukkit.getPluginManager().getPlugin("SwoftyWorldManager");
        if (p == null) return null;
        try {
            Object loader = p.getClass().getMethod("getLoader", String.class).invoke(p, "file");
            if (loader == null) {
                log.warning("[slime] the file data source is missing, keeping folder worlds");
                return null;
            }
            Slime s = new Slime(log, p, loader);
            SlimeWorlds.spawner(s);
            log.info("[slime] world manager " + p.getDescription().getVersion() + " attached (data source: file)");
            return s;
        } catch (Throwable t) {
            log.warning("[slime] could not attach the world manager: " + root(t));
            return null;
        }
    }

    /** Slime name for a map: folder name, lower case, runs of anything else collapsed to one underscore. */
    public static String id(String mapName) {
        return mapName == null ? null : mapName.toLowerCase().replaceAll("[^a-z0-9]+", "_");
    }

    /**
     * The slime id for a map in a family: {@code <family>/<id>}, the nested form CSWM 5.x stores in
     * subfolders, falling back to the flat {@link #id(String)} when no nested world exists.
     *
     * <p>Two reasons for the prefix and the fallback. A map NAME is not unique across families - the
     * archive has a Bedwars and a Skywars {@code Frost}, {@code Glacier}, {@code Temple}, {@code
     * Sanctuary} and a dozen more - so a flat id is ambiguous the moment both are installed; nesting
     * gives each its own file. But every install that already ran the flat import has its worlds at
     * {@code slime_worlds/<id>.swofty}, and those must keep working without a re-import, hence the
     * fallback rather than a rename.
     */
    public static String id(GameFamily family, String mapName) {
        String flat = id(mapName);
        if (flat == null) return null;
        if (family == null) return flat;
        return family.name().toLowerCase(java.util.Locale.ROOT) + "/" + flat;
    }

    /** True when this exact id exists in the store. */
    private boolean existsAs(String id) {
        try {
            return Boolean.TRUE.equals(worldExists.invoke(fileLoader, id));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The id that is actually present for this map, nested first then flat, or null when neither is.
     * Every lookup resolves through here so nothing else has to know the layout.
     */
    public String resolve(GameFamily family, String mapName) {
        String nested = id(family, mapName);
        if (nested != null && existsAs(nested)) return nested;
        String flat = id(mapName);
        return flat != null && existsAs(flat) ? flat : nested;
    }

    /** True when a copy of this map is built and waiting, so a world can be handed out without a delay. */
    public boolean ready(String mapName) {
        return ready(mapName, null);
    }

    @Override
    public boolean ready(String mapName, GameFamily family) {
        String id = resolve(family, mapName);
        if (id == null) return false;
        Deque<World> d = pool.get(id);
        return d != null && !d.isEmpty();
    }

    @Override
    public boolean has(String mapName) {
        return resolve(null, mapName) != null && existsAs(resolve(null, mapName));
    }

    /** Family-aware form: nested {@code <family>/<id>} first, then the flat id. */
    public boolean has(String mapName, GameFamily family) {
        String id = resolve(family, mapName);
        return id != null && existsAs(id);
    }

    @Override
    public World spawn(String mapName, String purpose) {
        return spawn(mapName, null, purpose);
    }

    public World spawn(String mapName, GameFamily family, String purpose) {
        String id = resolve(family, mapName);
        if (id == null) return null;
        Deque<World> ready = pool.get(id);
        World w = ready == null ? null : ready.pollFirst();
        if (w == null) {
            prepare(mapName, family);
            return null;
        }
        Worlds.applyRules(w, true);
        refill(mapName, family);
        log.info("[slime] " + purpose + " got " + w.getName() + " (" + mapName + ")");
        return w;
    }

    /**
     * A private copy under an exact Bukkit world name, for the lobbies: other code looks them up as
     * {@code Bukkit.getWorld("h2020_lobby")}, so the clone has to carry that name. Returns null when the world manager
     * has no template for the id yet.
     */
    public World spawnNamed(final String templateId, final String worldName) {
        return spawnNamed(templateId, worldName, 0);
    }

    private World spawnNamed(final String templateId, final String worldName, final int attempt) {
        Object template = templates.get(templateId);
        if (template == null) {
            // the template is fetched asynchronously, so come back for it rather than giving up on the first tick
            prepare(templateId);
            if (attempt < 40) Bukkit.getScheduler().runTaskLater(plugin(), new Runnable() {
                @Override public void run() { spawnNamed(templateId, worldName, attempt + 1); }
            }, 5L);
            return null;
        }
        if (Bukkit.getWorld(worldName) != null) return null;
        try {
            final Object copy = clone.invoke(template, worldName);
            CompletableFuture<?> f = (CompletableFuture<?>) generateWorld.invoke(plugin, copy);
            final String id = templateId;
            final String name = worldName;
            f.whenComplete((v, err) -> {
                if (err != null) { log.warning("[slime] could not build " + name + ": " + root((Throwable) err)); return; }
                World w = Bukkit.getWorld(name);
                if (w == null) return;
                w.setAutoSave(false);
                live.put(name.toLowerCase(), copy);
            });
            return null;   // same as spawn(): the caller builds the world the old way this time
        } catch (Throwable t) {
            log.warning("[slime] could not clone " + templateId + " as " + worldName + ": " + root(t));
            return null;
        }
    }

    /** Template has been loaded and a world under this name exists right now. */
    public boolean loaded(String worldName) {
        return Bukkit.getWorld(worldName) != null && live.containsKey(worldName.toLowerCase());
    }

    @Override
    public void release(World world) {
        if (world == null) return;
        Object slime = live.remove(world.getName().toLowerCase());
        if (slime == null) return;
        try {
            unloadWorld.invoke(slime, false, null);
            log.info("[slime] released " + world.getName());
        } catch (Throwable t) {
            log.warning("[slime] could not release " + world.getName() + ": " + root(t));
        }
    }

    /** Load the template for a map (once), then make sure one world is waiting. Safe to call repeatedly. */
    public void prepare(String mapName) {
        prepare(mapName, null);
    }

    public void prepare(String mapName, GameFamily family) {
        final String id = resolve(family, mapName);
        if (id == null) return;
        if (templates.containsKey(id)) { refill(mapName, family); return; }
        Bukkit.getScheduler().runTaskAsynchronously(plugin( ), new Runnable() {
            @Override public void run() {
                try {
                    Object props = Class.forName("net.swofty.swm.api.world.properties.SlimePropertyMap")
                            .getConstructor().newInstance();
                    Object slime = loadWorld.invoke(plugin, fileLoader, id, true, props);
                    templates.put(id, slime);
                    log.info("[slime] template " + id + " loaded");
                } catch (Throwable t) {
                    log.fine("[slime] no template for " + id + " (" + root(t) + ")");
                    return;
                }
                Bukkit.getScheduler().runTask(plugin(), new Runnable() {
                    @Override public void run() { refill(mapName, family); }
                });
            }
        });
    }

    private void refill(String mapName) {
        refill(mapName, null);
    }

    private void refill(String mapName, GameFamily family) {
        String id = resolve(family, mapName);
        Object template = id == null ? null : templates.get(id);
        if (template == null) { if (id != null) prepare(mapName, family); return; }
        Deque<World> ready = pool.get(id);
        if (ready != null && !ready.isEmpty()) return;
        // Only one build per id at a time. Without this every caller that finds an empty pool starts its own clone,
        // and since the build is async they pile up (a lobby poll loop produced 45 copies of one map).
        if (!refilling.add(id)) return;
        try {
            // the Bukkit world name must not carry the nested path: 'instances/swm_bedwars/airshow_7' makes
            // Bukkit try to create a subdirectory for every clone, so the '/' becomes '_' here only
            final String name = "instances/swm_" + id.replace('/', '_') + "_" + seq.incrementAndGet();
            final Object copy = clone.invoke(template, name);
            @SuppressWarnings("unchecked")
            CompletableFuture<Void> future = (CompletableFuture<Void>) generateWorld.invoke(plugin, copy);
            future.whenComplete(new BiConsumer<Void, Throwable>() {
                @Override public void accept(Void v, Throwable err) {
                    refilling.remove(id);
                    if (err != null) { log.warning("[slime] could not build " + name + ": " + root(err)); return; }
                    World w = Bukkit.getWorld(name);
                    if (w == null) return;
                    w.setAutoSave(false);
                    live.put(name.toLowerCase(), copy);
                    pool.computeIfAbsent(id, k -> new ArrayDeque<World>()).addLast(w);
                }
            });
        } catch (Throwable t) {
            refilling.remove(id);
            log.warning("[slime] refill for " + mapName + " failed: " + root(t));
        }
    }

    /** Import a Bukkit world folder into the slime data source. The manager needs level.dat, region/ and data/. */
    public boolean importFolder(File worldDir, String slimeName) {
        try {
            File data = new File(worldDir, "data");
            if (!data.isDirectory()) data.mkdirs();
            importWorld.invoke(plugin, worldDir, slimeName, fileLoader);
            log.info("[slime] imported " + slimeName + " from " + worldDir);
            return true;
        } catch (Throwable t) {
            log.warning("[slime] import of " + slimeName + " failed: " + root(t));
            // the root cause is what actually explains the failure; the reflective frames are noise
            Throwable c = t;
            while (c.getCause() != null && c.getCause() != c) c = c.getCause();
            for (StackTraceElement el : c.getStackTrace())
                if (el.getClassName().startsWith("net.swofty") || el.getClassName().startsWith("net.h2020"))
                    log.warning("[slime]   at " + el);
            return false;
        }
    }

    private Plugin plugin() { return (Plugin) plugin; }

    private static String root(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c) c = c.getCause();
        return c.getClass().getSimpleName() + (c.getMessage() == null ? "" : ": " + c.getMessage());
    }
}
