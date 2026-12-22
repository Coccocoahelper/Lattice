package net.h2020.api.game;

import net.minestom.server.item.Material;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Adapts the core {@link net.h2020.minestom.GameModes.Mode} record to the shared API {@link GameMode} shape. */
public final class ApiModes {

    private static final Map<String, GameMode> CACHE = new ConcurrentHashMap<String, GameMode>();

    private ApiModes() { }

    public static GameMode of(net.h2020.minestom.GameModes.Mode mode) {
        if (mode == null) return null;
        return CACHE.computeIfAbsent(mode.id().toLowerCase(Locale.ROOT), k -> new Adapter(mode));
    }

    /** Register every core mode into the api GameModes registry (for stat displays and replay names). */
    public static void install() {
        for (net.h2020.minestom.GameModes.Mode m : net.h2020.minestom.GameModes.all()) {
            net.h2020.api.game.GameModes.register(of(m));
        }
    }

    private static GameFamily familyOf(String family) {
        try { return GameFamily.valueOf(family.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { return GameFamily.BEDWARS; }
    }

    private static final class Adapter implements GameMode {
        private final net.h2020.minestom.GameModes.Mode mode;
        private final GameFamily family;

        Adapter(net.h2020.minestom.GameModes.Mode mode) {
            this.mode = mode;
            this.family = familyOf(mode.family());
        }

        @Override public String id() { return mode.id(); }
        @Override public GameFamily family() { return family; }
        @Override public String displayName() { return mode.displayName(); }
        @Override public int teamSize() { return mode.teamSize(); }
        @Override public int teams() { return mode.teams(); }
        @Override public Material icon() {
            return switch (family) {
                case BEDWARS -> Material.RED_BED;
                case SKYWARS -> Material.ENDER_EYE;
                case DUELS -> Material.IRON_SWORD;
                case PRACTICE -> Material.PAPER;
            };
        }
        @Override public String menuSubtitle() {
            String s = net.h2020.minestom.GameModes.defaultSubtitle(mode);
            return s == null ? mode.displayName() : s;
        }
        @Override public String description() {
            String d = net.h2020.minestom.GameModes.defaultDescription(mode);
            return d == null ? mode.displayName() : d;
        }
        @Override public boolean insane() { return mode.id().contains("insane"); }
        @Override public String toString() { return mode.id(); }
    }
}
