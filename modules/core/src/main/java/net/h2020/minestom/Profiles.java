package net.h2020.minestom;

import net.minestom.server.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Session network profile, ported from the Bukkit {@code ProfileData} and the Hypixel progression formulas:
 * network level/XP, achievement points, Bed Wars star/XP/coins/kills/finals/wins/beds and SkyWars
 * level/XP/coins/tokens/kills/wins. Kept in memory for the session (no YAML store yet).
 */
public final class Profiles {

    public static final class Profile {
        public final UUID uuid;
        public volatile String name;
        public volatile int networkLevel = 1;
        public volatile double levelProgress;
        public volatile int achievementPoints;
        public volatile int karma;
        public volatile String guild;
        public volatile int lobbyNumber = 1;

        public volatile int bwStar, bwExp, bwCoins, bwKills, bwFinalKills, bwWins, bwBedsBroken, bwLootChests;
        public volatile int swLevel = 1, swExp, swExpProgressPct, swCoins, swSouls, swTokens, swKills, swWins;
        /** Plugin-owned per-player data, keyed by namespace (for example "bedwars.quickbuy"). */
        public final Map<String, String> pluginData = new ConcurrentHashMap<String, String>();
        /** True once a real (non-bot) player has used this profile; only real profiles are written to disk. */
        public volatile boolean real;

        Profile(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }

        public int networkExpForLevel() { return 10000 + 2500 * Math.max(0, networkLevel - 1); }
        public int bedwarsExpForStar() {
            switch (bwStar % 100) {
                case 0: return 500;
                case 1: return 1000;
                case 2: return 2000;
                case 3: return 3500;
                default: return 5000;
            }
        }

        public void addBedwarsExp(int exp) {
            bwExp += exp;
            while (bwExp >= bedwarsExpForStar()) {
                bwExp -= bedwarsExpForStar();
                bwStar++;
            }
        }

        public void addNetworkExp(int exp) {
            double p = levelProgress + exp / (double) networkExpForLevel();
            while (p >= 1) { p -= 1; networkLevel++; }
            levelProgress = p;
        }

        public void addSkywarsExp(int exp) {
            swExp += Math.max(0, exp);
            swLevel = Math.max(1, skywarsLevelForExp(swExp));
            int need = skywarsExpForLevel(swLevel + 1);
            int into = skywarsProgressInto(swExp);
            swExpProgressPct = (int) Math.round(100.0 * into / Math.max(1, need));
        }
    }

    private static final Map<UUID, Profile> BY_ID = new ConcurrentHashMap<UUID, Profile>();

    private Profiles() { }

    public static Profile get(UUID id) {
        return BY_ID.computeIfAbsent(id, k -> new Profile(k, ""));
    }

    public static Profile get(Player p) {
        Profile pr = get(p.getUuid());
        pr.name = p.getUsername();
        if (!Lobby.isBot(p)) pr.real = true;
        return pr;
    }

    /** Plugin-owned value for this player, or null. */
    public static String playerData(java.util.UUID id, String namespace) {
        return namespace == null ? null : get(id).pluginData.get(namespace);
    }

    public static String playerData(Player p, String namespace) {
        return namespace == null ? null : get(p).pluginData.get(namespace);
    }

    public static void setPlayerData(java.util.UUID id, String namespace, String value) {
        if (namespace == null) return;
        Profile pr = get(id);
        if (value == null) pr.pluginData.remove(namespace);
        else pr.pluginData.put(namespace, value);
        save();
    }

    public static void setPlayerData(Player p, String namespace, String value) {
        if (namespace == null) return;
        Profile pr = get(p);
        pr.real = true;
        if (value == null) pr.pluginData.remove(namespace);
        else pr.pluginData.put(namespace, value);
        save();
    }

    /** Flush profiles to their YAML store. No-op until {@link #init(java.nio.file.Path)} is called. */
    public static void save() {
        // persistence lands with the YAML store; session profiles work without it
    }

    /** Hypixel's per-level SkyWars XP table; 5000 from level 20 onward. */
    public static int skywarsExpForLevel(int level) {
        final int[] early = {0, 10, 25, 40, 50, 125, 250, 500, 750, 1000, 1250, 1500, 1750, 2000, 2500, 3000,
                3500, 4000, 4500};
        if (level < 1) return 0;
        if (level <= 19) return early[level - 1];
        return 5000;
    }

    public static int skywarsLevelForExp(int totalExp) {
        int level = 1, left = Math.max(0, totalExp);
        while (true) {
            int cost = skywarsExpForLevel(level + 1);
            if (left < cost) return level;
            left -= cost;
            level++;
        }
    }

    public static int skywarsProgressInto(int totalExp) {
        int level = 1, left = Math.max(0, totalExp);
        while (true) {
            int cost = skywarsExpForLevel(level + 1);
            if (left < cost) return left;
            left -= cost;
            level++;
        }
    }

    /** Bed Wars XP for a win by mode size: solo/doubles 100, 3s/4s 50, 4v4 25. */
    public static int bedwarsWinExp(boolean soloOrDoubles) {
        return soloOrDoubles ? 100 : 50;
    }

    public static String commas(long n) {
        StringBuilder s = new StringBuilder(Long.toString(Math.max(0, n)));
        for (int i = s.length() - 3; i > 0; i -= 3) s.insert(i, ',');
        return s.toString();
    }
}
