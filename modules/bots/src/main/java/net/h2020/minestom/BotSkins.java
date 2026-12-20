package net.h2020.minestom;

import net.minestom.server.entity.PlayerSkin;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A small pool of player skins for bots: the cached default profile is always available immediately, and a handful
 * of well-known accounts are fetched once on a background thread so the lobby does not show identical Steves.
 */
public final class BotSkins {

    private static final String[] SOURCES = {
            "Notch", "jeb_", "Dinnerbone", "Grumm", "NathanSword", "Searge"
    };
    private static final List<PlayerSkin> POOL = new CopyOnWriteArrayList<>();
    private static final Random RND = new Random();
    private static volatile boolean started;

    private BotSkins() { }

    public static synchronized void start() {
        if (started) return;
        started = true;
        PlayerSkin base = NpcSkins.defaultSkin();
        if (base != null) POOL.add(base);
        Thread t = new Thread(() -> {
            for (String name : SOURCES) {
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
}
