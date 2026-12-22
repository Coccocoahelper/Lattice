package net.h2020.minestom;

/** Player counts for NPC holograms, menus and boards (port of main's {@code PlayerCounts}). */
public final class PlayerCounts {

    private PlayerCounts() { }

    private static double drift(long salt) {
        double t = System.currentTimeMillis() / 1000.0;
        return 1.0 + 0.04 * Math.sin(t / 97.0 + salt) + 0.015 * Math.sin(t / 13.0 + salt * 3);
    }

    private static int fakeBase(String id) {
        if (id == null) return 1000;
        switch (id.toLowerCase(java.util.Locale.ROOT)) {
            case "bedwars_eight_one": return 9800;
            case "bedwars_eight_two": return 13400;
            case "bedwars_four_three": return 6900;
            case "bedwars_four_four": return 8700;
            case "solo_normal": return 4100;
            case "solo_insane": return 6300;
            case "teams_normal": return 1200;
            case "teams_insane": return 2400;
            default: return 1000;
        }
    }

    private static boolean fakeFor(String family) {
        LatticeConfig.Config cfg = LatticeConfig.get();
        if (cfg == null) return false;
        if (cfg.fakePlayerCounts) return true;
        if (family == null) return false;
        if (family.equalsIgnoreCase("BEDWARS")) return cfg.bedwarsFakePlayerCounts;
        if (family.equalsIgnoreCase("SKYWARS")) return cfg.skywarsFakePlayerCounts;
        return false;
    }

    /** Players currently inside a running game of a mode. */
    public static int playingMode(GameModes.Mode mode) {
        if (mode == null) return 0;
        int n = 0;
        Games games = Games.current();
        if (games != null) for (Object raw : games.all()) {
            if (!(raw instanceof LatticeGame lg)) continue;
            if ("PLAYING".equalsIgnoreCase(lg.gameState())
                    && mode.id().equalsIgnoreCase(lg.gameModeId())) n += lg.gamePlayerCount();
        }
        return n;
    }

    /** Players currently inside running games of a family. */
    public static int playingFamily(String family) {
        if (family == null) return 0;
        int n = 0;
        Games games = Games.current();
        if (games != null) for (Object raw : games.all()) {
            if (!(raw instanceof LatticeGame lg)) continue;
            if (family.equalsIgnoreCase(lg.family())) n += lg.gamePlayerCount();
        }
        return n;
    }

    public static int count(GameModes.Mode mode) {
        if (mode == null) return 0;
        int real = playingMode(mode);
        if (!fakeFor(mode.family())) return real;
        return (int) (fakeBase(mode.id()) * drift(mode.id().hashCode())) + real;
    }

    public static int count(String family) {
        if (family == null) return 0;
        String fam = family.toUpperCase(java.util.Locale.ROOT);
        if (fam.equals("MAIN")) return network();
        int real = playingFamily(fam);
        if (!fakeFor(fam)) return real;
        int sum = 0;
        for (GameModes.Mode m : GameModes.of(fam)) sum += fakeBase(m.id());
        if (sum == 0) sum = 1000;
        return (int) (sum * 1.08 * drift(fam.hashCode())) + real;
    }

    /** Count for an NPC: mode key when it names a mode, else its family. */
    public static int forNpc(String family, String key) {
        GameModes.Mode m = GameModes.byId(key);
        if (m != null) return count(m);
        return count(family);
    }

    /** Whole-network count shown on the main lobby board and game menu. */
    public static int network() {
        return MinecraftServerPlayers.network();
    }

    /** Count shown for a game this server does not run (Game Menu decoration). */
    public static int decorative(int base, int salt) {
        LatticeConfig.Config cfg = LatticeConfig.get();
        if (cfg == null || !cfg.fakePlayerCounts) return 0;
        return (int) (base * drift(salt));
    }
}
