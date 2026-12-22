package net.h2020.minestom;

import net.minestom.server.entity.PlayerSkin;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A small pool of player skins for bots: the cached default profile is always available immediately, and the
 * configured accounts (bots.skinSources, or the default list) are fetched once on a background thread unless
 * bots.fetchSkins is false.
 */
public final class BotSkins {

    private static final String[] DEFAULT_SOURCES = {
            "Notch", "jeb_", "Dinnerbone", "Grumm", "NathanSword", "Searge"
    };
    private static final List<PlayerSkin> POOL = new CopyOnWriteArrayList<PlayerSkin>();
    private static final Random RND = new Random();
    private static volatile boolean started;
    private static volatile List<String> configuredSources = List.of(DEFAULT_SOURCES);

    private BotSkins() { }

    public static synchronized void start() {
        if (started) return;
        started = true;
        PlayerSkin base = NpcSkins.defaultSkin();
        if (base != null) POOL.add(base);
        LatticeConfig.Config cfg = LatticeConfig.get();
        boolean fetch = cfg == null || cfg.fetchSkins;
        fetchEnabled = fetch;
        List<String> sources = cfg == null || cfg.skinSources == null || cfg.skinSources.isEmpty()
                ? List.of(DEFAULT_SOURCES) : new ArrayList<String>(cfg.skinSources);
        configuredSources = sources;
        if (!fetch) return;
        Thread t = new Thread(() -> {
            for (String name : sources) {
                try {
                    PlayerSkin s = NpcSkins.skinFor(name);
                    if (s != null && POOL.stream().noneMatch(x -> x.textures().equals(s.textures()))) POOL.add(s);
                } catch (Throwable ignored) { }
            }
        }, "lattice-bot-skins");
        t.setDaemon(true);
        t.start();
    }

    /** A skin for a new bot, or null when Mojang is unreachable and nothing is cached. */
    public static PlayerSkin pick() {
        start();
        if (POOL.isEmpty()) return NpcSkins.defaultSkin();
        return POOL.get(RND.nextInt(POOL.size()));
    }

    public static int poolSize() { return POOL.size(); }

    /** The skin-usernames list currently configured (bots.skinSources). */
    public static List<String> sources() { return new ArrayList<String>(configuredSources); }

    /** True when the configured fetchSkins switch allows background skin fetching. */
    public static boolean fetchEnabled() { return fetchEnabled; }

    private static volatile boolean fetchEnabled = true;

    /**
     * Re-read bots.fetchSkins / bots.skinSources after a config reload: update the source list and, if fetching
     * is enabled, fetch any new accounts once on the background thread.
     */
    public static void reloadConfig() {
        LatticeConfig.Config cfg = LatticeConfig.get();
        if (cfg == null) return;
        fetchEnabled = cfg.fetchSkins;
        List<String> sources = cfg.skinSources == null || cfg.skinSources.isEmpty()
                ? List.of(DEFAULT_SOURCES) : new ArrayList<String>(cfg.skinSources);
        configuredSources = sources;
        if (!fetchEnabled) return;
        Thread t = new Thread(() -> {
            for (String name : sources) {
                try {
                    PlayerSkin s = NpcSkins.skinFor(name);
                    if (s != null && POOL.stream().noneMatch(x -> x.textures().equals(s.textures()))) POOL.add(s);
                } catch (Throwable ignored) { }
            }
        }, "lattice-bot-skins-reload");
        t.setDaemon(true);
        t.start();
    }
}
