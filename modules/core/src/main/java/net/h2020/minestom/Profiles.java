package net.h2020.minestom;

import net.minestom.server.entity.Player;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Network profile, ported from the Bukkit {@code ProfileData}/{@code ProfileServiceImpl} and the Hypixel progression
 * formulas: network level/XP, achievement points, rank/plus colour, lobby choices and plugin data, Bed Wars
 * star/XP/coins/kills/finals/wins/beds and SkyWars level/XP/coins/tokens/kills/wins. Real players are persisted in
 * the same YAML format as main's {@code profiles.yml} (default {@code run/plugins/Lattice/profiles.yml}); bots are
 * kept in memory only.
 */
public final class Profiles {

    public static final class Profile {
        public final UUID uuid;
        public volatile String name;
        public volatile Rank rank = Rank.NONE;
        public volatile String plusColor = "RED";
        public volatile int networkLevel = 1;
        public volatile double levelProgress;
        public volatile int achievementPoints;
        public volatile int karma;
        public volatile String guild;
        public volatile int lobbyNumber = 1;
        public volatile boolean playersHidden;
        public volatile int simulatedPing;
        public volatile int simulatedJitter;

        public volatile int bwStar, bwExp, bwCoins, bwKills, bwFinalKills, bwWins, bwBedsBroken, bwLootChests;
        public volatile int bwLosses, bwDeaths, bwFinalDeaths, bwBedsLost, bwWinStreak, bwBestWinStreak;
        /** Per-mode Bed Wars stats, keyed by mode id (bedwars_eight_one, ...). */
        public final Map<String, int[]> bwModes = new LinkedHashMap<String, int[]>();
        public volatile int swLevel = 1, swExp, swExpProgressPct, swCoins, swSouls, swTokens, swKills, swWins;

        public static final int MODE_WINS = 0, MODE_LOSSES = 1, MODE_KILLS = 2, MODE_DEATHS = 3,
                MODE_FINAL_KILLS = 4, MODE_FINAL_DEATHS = 5, MODE_BEDS_BROKEN = 6, MODE_BEDS_LOST = 7,
                MODE_WINSTREAK = 8, MODE_BEST_WINSTREAK = 9, MODE_SIZE = 10;

        public int[] bwMode(String modeId) {
            String key = modeId == null || modeId.isBlank() ? "all" : modeId;
            return bwModes.computeIfAbsent(key, k -> new int[MODE_SIZE]);
        }

        public void recordBwWin(String modeId) {
            bwWins++;
            bwWinStreak++;
            if (bwWinStreak > bwBestWinStreak) bwBestWinStreak = bwWinStreak;
            int[] m = bwMode(modeId);
            m[MODE_WINS]++;
            m[MODE_WINSTREAK] = bwWinStreak;
            if (bwWinStreak > m[MODE_BEST_WINSTREAK]) m[MODE_BEST_WINSTREAK] = bwWinStreak;
        }

        public void recordBwLoss(String modeId) {
            bwLosses++;
            bwWinStreak = 0;
            int[] m = bwMode(modeId);
            m[MODE_LOSSES]++;
            m[MODE_WINSTREAK] = 0;
        }

        public void recordBwKill(String modeId, boolean finalKill) {
            bwKills++;
            int[] m = bwMode(modeId);
            m[MODE_KILLS]++;
            if (finalKill) {
                bwFinalKills++;
                m[MODE_FINAL_KILLS]++;
            }
        }

        public void recordBwDeath(String modeId, boolean finalDeath) {
            bwDeaths++;
            int[] m = bwMode(modeId);
            m[MODE_DEATHS]++;
            if (finalDeath) {
                bwFinalDeaths++;
                m[MODE_FINAL_DEATHS]++;
                bwWinStreak = 0;
                m[MODE_WINSTREAK] = 0;
            }
        }

        public void recordBwBedBreak(String modeId) {
            bwBedsBroken++;
            bwMode(modeId)[MODE_BEDS_BROKEN]++;
        }

        public void recordBwBedLost(String modeId) {
            bwBedsLost++;
            bwMode(modeId)[MODE_BEDS_LOST]++;
        }

        /** FKDR ignoring finals deaths (final kills when no final deaths). */
        public double fkdr() {
            return bwFinalDeaths > 0 ? (double) bwFinalKills / bwFinalDeaths : bwFinalKills;
        }

        public double wlr() {
            return bwLosses > 0 ? (double) bwWins / bwLosses : bwWins;
        }
        /** Plugin-owned per-player data, keyed by namespace (for example "bedwars.quickbuy"). */
        public final Map<String, String> pluginData = new ConcurrentHashMap<String, String>();
        /** Per-family hub choice and when it was picked, so login lands in the most recently chosen hub. */
        public final Map<String, String> lobbyChoice = new ConcurrentHashMap<String, String>();
        public final Map<String, Long> lobbyPickedAt = new ConcurrentHashMap<String, Long>();
        /** True once a real (non-bot) player has used this profile; only real profiles are written to disk. */
        public volatile boolean real;
        /** True when this profile came from profiles.yml (as opposed to a fresh in-memory default). */
        public volatile boolean fromDisk;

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

        /** Rank display name, e.g. §bMVP§c+ (main HypixelFormat.rankName). */
        public String rankDisplay() { return Rank.display(rank, plusColor); }

        public String prefix() { return Rank.prefix(rank, plusColor); }

        public String displayName(String username) { return prefix() + username; }

        public String lobbyFor(String family) {
            return family == null ? null : lobbyChoice.get(family.toLowerCase(java.util.Locale.ROOT));
        }

        public void setLobbyFor(String family, String world) {
            if (family == null) return;
            String key = family.toLowerCase(java.util.Locale.ROOT);
            if (world == null || world.isEmpty()) {
                lobbyChoice.remove(key);
                lobbyPickedAt.remove(key);
            } else {
                lobbyChoice.put(key, world);
                lobbyPickedAt.put(key, System.currentTimeMillis());
            }
        }

        public String mostRecentLobbyFamily() {
            String best = null;
            long at = Long.MIN_VALUE;
            for (Map.Entry<String, String> e : lobbyChoice.entrySet()) {
                Long when = lobbyPickedAt.get(e.getKey());
                long stamp = when == null ? 0L : when;
                if (best == null || stamp > at) { at = stamp; best = e.getKey(); }
            }
            return best;
        }
    }

    private static final Logger LOG = Logger.getLogger("Lattice");
    private static final Map<UUID, Profile> BY_ID = new ConcurrentHashMap<UUID, Profile>();
    private static Path file;
    /** Top-level YAML map of profiles.yml; entries for profiles not loaded this session are preserved on save. */
    private static final Map<String, Object> YAML_ROOT = new LinkedHashMap<String, Object>();

    private Profiles() { }

    /** Bind the store and load the file. Called once at boot before any profile is read. */
    public static synchronized void init(Path path) {
        file = path;
        YAML_ROOT.clear();
        BY_ID.clear();
        if (path != null && Files.isRegularFile(path)) {
            Map<String, Object> loaded = readRoot(path);
            if (loaded != null) YAML_ROOT.putAll(loaded);
        }
    }

    public static Path file() { return file; }

    public static Profile get(UUID id) {
        return BY_ID.computeIfAbsent(id, k -> {
            Profile pr = new Profile(k, "");
            Object raw = YAML_ROOT.get(k.toString());
            if (raw instanceof Map<?, ?> section) {
                loadSection(pr, (Map<?, ?>) section);
                pr.real = true;
            }
            return pr;
        });
    }

    public static Profile get(Player p) {
        Profile pr = get(p.getUuid());
        pr.name = p.getUsername();
        if (!Lobby.isBot(p)) {
            if (!pr.real) {
                if (!pr.fromDisk) applyConfigDefaults(pr);
                pr.real = true;
            }
        }
        return pr;
    }

    /** Rank, plus colour, network level and lobby number for a first-time real player (core.* config keys). */
    public static void applyConfigDefaults(Profile pr) {
        if (pr == null) return;
        LatticeConfig.Config c = LatticeConfig.get();
        if (c.defaultRank != null) pr.rank = c.defaultRank;
        pr.plusColor = Rank.colorName(c.defaultPlusColor);
        pr.networkLevel = Math.max(1, c.defaultLevel);
        pr.lobbyNumber = Math.max(1, c.lobbyNumber);
    }

    public static void setRank(Player p, Rank rank, String plusColor) {
        Profile pr = get(p);
        if (!Lobby.isBot(p)) pr.real = true;
        pr.rank = rank == null ? Rank.NONE : rank;
        if (plusColor != null && !plusColor.isBlank()) pr.plusColor = Rank.colorName(plusColor);
        else if (pr.rank == Rank.MVP_PLUS || pr.rank == Rank.MVP_PLUS_PLUS) pr.plusColor = "RED";
        save();
    }

    public static void setNetworkLevel(Player p, int level) {
        Profile pr = get(p);
        if (!Lobby.isBot(p)) pr.real = true;
        pr.networkLevel = Math.max(1, level);
        save();
    }

    /** Plugin-owned value for this player, or null. */
    public static String playerData(UUID id, String namespace) {
        return namespace == null ? null : get(id).pluginData.get(namespace);
    }

    public static String playerData(Player p, String namespace) {
        return namespace == null ? null : get(p).pluginData.get(namespace);
    }

    public static void setPlayerData(UUID id, String namespace, String value) {
        if (namespace == null) return;
        Profile pr = get(id);
        if (value == null) pr.pluginData.remove(namespace);
        else pr.pluginData.put(namespace, value);
        save();
    }

    public static void setPlayerData(Player p, String namespace, String value) {
        if (namespace == null) return;
        Profile pr = get(p);
        if (!Lobby.isBot(p)) pr.real = true;
        if (value == null) pr.pluginData.remove(namespace);
        else pr.pluginData.put(namespace, value);
        save();
    }

    public static String lobbyChoice(Player p, String family) {
        return get(p).lobbyFor(family);
    }

    public static void setLobbyChoice(Player p, String family, String world) {
        Profile pr = get(p);
        if (!Lobby.isBot(p)) pr.real = true;
        pr.setLobbyFor(family, world);
        save();
    }

    public static String mostRecentLobbyFamily(Player p) {
        return get(p).mostRecentLobbyFamily();
    }

    /** Flush every real profile to the bound YAML file. No-op until {@link #init(Path)} is called. */
    public static synchronized void save() {
        if (file == null) return;
        writeRoot(snapshot(), file);
    }

    /** Write the current profiles (and preserved untouched entries) to an arbitrary file, for tests. */
    public static synchronized void saveTo(Path target) {
        writeRoot(snapshot(), target);
    }

    /** Parse one profile from a profiles.yml without touching the live cache (restart check). */
    public static Profile readProfile(Path source, UUID id) {
        Map<String, Object> root = readRoot(source);
        if (root == null) return null;
        Object section = root.get(id.toString());
        if (!(section instanceof Map<?, ?>)) return null;
        Profile pr = new Profile(id, "");
        loadSection(pr, (Map<?, ?>) section);
        pr.real = true;
        return pr;
    }

    private static Map<String, Object> snapshot() {
        Map<String, Object> root = new LinkedHashMap<String, Object>(YAML_ROOT);
        for (Profile pr : BY_ID.values()) {
            if (!pr.real) continue;
            root.put(pr.uuid.toString(), encode(pr));
        }
        return root;
    }

    private static Map<String, Object> encode(Profile pr) {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("name", pr.name == null ? "" : pr.name);
        s.put("rank", pr.rank.name());
        s.put("plus-color", pr.plusColor);
        s.put("level", pr.networkLevel);
        s.put("level-progress", pr.levelProgress);
        s.put("achievement-points", pr.achievementPoints);
        s.put("karma", pr.karma);
        s.put("guild", pr.guild);
        s.put("lobby-number", pr.lobbyNumber);
        s.put("players-hidden", pr.playersHidden);
        s.put("simulated-ping", pr.simulatedPing);
        s.put("simulated-jitter", pr.simulatedJitter);
        if (!pr.lobbyChoice.isEmpty()) {
            Map<String, Object> lob = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, String> e : pr.lobbyChoice.entrySet()) lob.put(e.getKey(), e.getValue());
            s.put("lobbies", lob);
        }
        if (!pr.lobbyPickedAt.isEmpty()) {
            Map<String, Object> when = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Long> e : pr.lobbyPickedAt.entrySet()) when.put(e.getKey(), e.getValue());
            s.put("lobbies-picked-at", when);
        }
        if (!pr.pluginData.isEmpty()) {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, String> e : pr.pluginData.entrySet())
                data.put(e.getKey().replace('.', '/'), e.getValue());
            s.put("data", data);
        }
        Map<String, Object> bw = new LinkedHashMap<String, Object>();
        bw.put("star", pr.bwStar);
        bw.put("exp", pr.bwExp);
        bw.put("coins", pr.bwCoins);
        bw.put("kills", pr.bwKills);
        bw.put("final-kills", pr.bwFinalKills);
        bw.put("wins", pr.bwWins);
        bw.put("beds-broken", pr.bwBedsBroken);
        bw.put("loot-chests", pr.bwLootChests);
        bw.put("losses", pr.bwLosses);
        bw.put("deaths", pr.bwDeaths);
        bw.put("final-deaths", pr.bwFinalDeaths);
        bw.put("beds-lost", pr.bwBedsLost);
        bw.put("winstreak", pr.bwWinStreak);
        bw.put("best-winstreak", pr.bwBestWinStreak);
        if (!pr.bwModes.isEmpty()) {
            Map<String, Object> modes = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, int[]> e : pr.bwModes.entrySet()) {
                int[] m = e.getValue();
                Map<String, Object> mm = new LinkedHashMap<String, Object>();
                mm.put("wins", m[Profile.MODE_WINS]);
                mm.put("losses", m[Profile.MODE_LOSSES]);
                mm.put("kills", m[Profile.MODE_KILLS]);
                mm.put("deaths", m[Profile.MODE_DEATHS]);
                mm.put("final-kills", m[Profile.MODE_FINAL_KILLS]);
                mm.put("final-deaths", m[Profile.MODE_FINAL_DEATHS]);
                mm.put("beds-broken", m[Profile.MODE_BEDS_BROKEN]);
                mm.put("beds-lost", m[Profile.MODE_BEDS_LOST]);
                mm.put("winstreak", m[Profile.MODE_WINSTREAK]);
                mm.put("best-winstreak", m[Profile.MODE_BEST_WINSTREAK]);
                modes.put(e.getKey(), mm);
            }
            bw.put("modes", modes);
        }
        s.put("bedwars", bw);
        Map<String, Object> sw = new LinkedHashMap<String, Object>();
        sw.put("exp", pr.swExp);
        sw.put("level", pr.swLevel);
        sw.put("progress", pr.swExpProgressPct);
        sw.put("coins", pr.swCoins);
        sw.put("souls", pr.swSouls);
        sw.put("tokens", pr.swTokens);
        sw.put("kills", pr.swKills);
        sw.put("wins", pr.swWins);
        s.put("skywars", sw);
        return s;
    }

    private static void loadSection(Profile pr, Map<?, ?> s) {
        pr.fromDisk = true;
        pr.name = str(s.get("name"), pr.name);
        Rank rank = Rank.parse(str(s.get("rank"), null));
        if (rank != null) pr.rank = rank;
        pr.plusColor = Rank.colorName(str(s.get("plus-color"), pr.plusColor));
        pr.networkLevel = Math.max(1, intVal(s.get("level"), pr.networkLevel));
        pr.levelProgress = doubleVal(s.get("level-progress"), pr.levelProgress);
        pr.achievementPoints = intVal(s.get("achievement-points"), pr.achievementPoints);
        pr.karma = intVal(s.get("karma"), pr.karma);
        Object guild = s.get("guild");
        pr.guild = guild == null ? null : String.valueOf(guild);
        pr.lobbyNumber = Math.max(1, intVal(s.get("lobby-number"), pr.lobbyNumber));
        pr.playersHidden = boolVal(s.get("players-hidden"), pr.playersHidden);
        pr.simulatedPing = Math.max(0, Math.min(1000, intVal(s.get("simulated-ping"), pr.simulatedPing)));
        pr.simulatedJitter = Math.max(0, Math.min(500, intVal(s.get("simulated-jitter"), pr.simulatedJitter)));
        pr.lobbyChoice.clear();
        if (s.get("lobbies") instanceof Map<?, ?> lob) {
            for (Map.Entry<?, ?> e : lob.entrySet()) {
                String k = String.valueOf(e.getKey()).toLowerCase(java.util.Locale.ROOT);
                String v = e.getValue() == null ? null : String.valueOf(e.getValue());
                if (v != null && !v.isEmpty()) pr.lobbyChoice.put(k, v);
            }
        }
        pr.lobbyPickedAt.clear();
        if (s.get("lobbies-picked-at") instanceof Map<?, ?> when) {
            for (Map.Entry<?, ?> e : when.entrySet())
                if (e.getValue() instanceof Number n)
                    pr.lobbyPickedAt.put(String.valueOf(e.getKey()).toLowerCase(java.util.Locale.ROOT), n.longValue());
        }
        pr.pluginData.clear();
        if (s.get("data") instanceof Map<?, ?> data) flattenData("", data, pr.pluginData);
        Map<?, ?> bw = s.get("bedwars") instanceof Map<?, ?> m ? m : Map.of();
        pr.bwStar = intVal(bw.get("star"), pr.bwStar);
        pr.bwExp = intVal(bw.get("exp"), pr.bwExp);
        pr.bwCoins = intVal(bw.get("coins"), pr.bwCoins);
        pr.bwKills = intVal(bw.get("kills"), pr.bwKills);
        pr.bwFinalKills = intVal(bw.get("final-kills"), pr.bwFinalKills);
        pr.bwWins = intVal(bw.get("wins"), pr.bwWins);
        pr.bwBedsBroken = intVal(bw.get("beds-broken"), pr.bwBedsBroken);
        pr.bwLootChests = intVal(bw.get("loot-chests"), pr.bwLootChests);
        pr.bwLosses = intVal(bw.get("losses"), pr.bwLosses);
        pr.bwDeaths = intVal(bw.get("deaths"), pr.bwDeaths);
        pr.bwFinalDeaths = intVal(bw.get("final-deaths"), pr.bwFinalDeaths);
        pr.bwBedsLost = intVal(bw.get("beds-lost"), pr.bwBedsLost);
        pr.bwWinStreak = intVal(bw.get("winstreak"), pr.bwWinStreak);
        pr.bwBestWinStreak = intVal(bw.get("best-winstreak"), pr.bwBestWinStreak);
        pr.bwModes.clear();
        if (bw.get("modes") instanceof Map<?, ?> modes) {
            for (Map.Entry<?, ?> me : modes.entrySet()) {
                if (!(me.getValue() instanceof Map<?, ?> mm)) continue;
                int[] m = new int[Profile.MODE_SIZE];
                m[Profile.MODE_WINS] = intVal(mm.get("wins"), 0);
                m[Profile.MODE_LOSSES] = intVal(mm.get("losses"), 0);
                m[Profile.MODE_KILLS] = intVal(mm.get("kills"), 0);
                m[Profile.MODE_DEATHS] = intVal(mm.get("deaths"), 0);
                m[Profile.MODE_FINAL_KILLS] = intVal(mm.get("final-kills"), 0);
                m[Profile.MODE_FINAL_DEATHS] = intVal(mm.get("final-deaths"), 0);
                m[Profile.MODE_BEDS_BROKEN] = intVal(mm.get("beds-broken"), 0);
                m[Profile.MODE_BEDS_LOST] = intVal(mm.get("beds-lost"), 0);
                m[Profile.MODE_WINSTREAK] = intVal(mm.get("winstreak"), 0);
                m[Profile.MODE_BEST_WINSTREAK] = intVal(mm.get("best-winstreak"), 0);
                pr.bwModes.put(String.valueOf(me.getKey()), m);
            }
        }
        Map<?, ?> sw = s.get("skywars") instanceof Map<?, ?> m ? m : Map.of();
        pr.swExp = intVal(sw.get("exp"), pr.swExp);
        pr.swLevel = intVal(sw.get("level"), pr.swLevel);
        pr.swExpProgressPct = intVal(sw.get("progress"), pr.swExpProgressPct);
        pr.swCoins = intVal(sw.get("coins"), pr.swCoins);
        pr.swSouls = intVal(sw.get("souls"), pr.swSouls);
        pr.swTokens = intVal(sw.get("tokens"), pr.swTokens);
        pr.swKills = intVal(sw.get("kills"), pr.swKills);
        pr.swWins = intVal(sw.get("wins"), pr.swWins);
    }

    private static void flattenData(String prefix, Map<?, ?> map, Map<String, String> out) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            String key = String.valueOf(e.getKey());
            String path = prefix.isEmpty() ? key : prefix + "/" + key;
            Object v = e.getValue();
            if (v instanceof Map<?, ?> nested) flattenData(path, nested, out);
            else if (v != null) out.put(path.replace('/', '.'), String.valueOf(v));
        }
    }

    private static String str(Object v, String def) { return v == null ? def : String.valueOf(v); }
    private static int intVal(Object v, int def) { return v instanceof Number n ? n.intValue() : def; }
    private static double doubleVal(Object v, double def) { return v instanceof Number n ? n.doubleValue() : def; }
    private static boolean boolVal(Object v, boolean def) {
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        return def;
    }

    private static Map<String, Object> readRoot(Path path) {
        try {
            if (!Files.isRegularFile(path)) return null;
            Object root = new Yaml().load(Files.readString(path, StandardCharsets.UTF_8));
            if (!(root instanceof Map<?, ?> m)) return null;
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        } catch (IOException | RuntimeException e) {
            LOG.warning("[profiles] could not read " + path + ": " + e);
            return null;
        }
    }

    private static void writeRoot(Map<String, Object> root, Path target) {
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            String text = new Yaml(opts).dump(root);
            Files.writeString(target, text, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOG.warning("[profiles] could not save " + target + ": " + e);
        }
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

    /** Bed Wars XP for a win by players per team: <=2 100, <=4 50, otherwise 25. */
    public static int bedwarsWinExp(int playersPerTeam) {
        if (playersPerTeam <= 2) return 100;
        if (playersPerTeam <= 4) return 50;
        return 25;
    }

    public static String commas(long n) {
        StringBuilder s = new StringBuilder(Long.toString(Math.max(0, n)));
        for (int i = s.length() - 3; i > 0; i -= 3) s.insert(i, ',');
        return s.toString();
    }

    /** Find a profile by username: online/cached profiles first, then any entry already in profiles.yml. */
    public static Profile findByName(String name) {
        if (name == null || name.isBlank()) return null;
        for (Profile pr : BY_ID.values())
            if (pr.real && pr.name != null && pr.name.equalsIgnoreCase(name)) return pr;
        for (Map.Entry<String, Object> e : YAML_ROOT.entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> sec)) continue;
            if (!name.equalsIgnoreCase(String.valueOf(sec.get("name")))) continue;
            try {
                UUID id = UUID.fromString(e.getKey());
                Profile pr = new Profile(id, name);
                loadSection(pr, sec);
                pr.real = true;
                return pr;
            } catch (RuntimeException ignored) { }
        }
        return null;
    }

    // ---------------------------------------------------------------- leaderboards (local profiles.yml)

    /** One leaderboard row: player name, uuid (may be null for a raw file entry), stat key and value. */
    public record TopEntry(UUID uuid, String name, String key, long value) { }

    private static List<String> statFields(String stat) {
        return switch (stat == null ? "wins" : stat.toLowerCase(java.util.Locale.ROOT)) {
            case "wins", "win" -> List.of("wins");
            case "losses" -> List.of("losses");
            case "final_kills", "finalkills", "fk" -> List.of("final-kills");
            case "beds_broken", "bedsbroken", "beds" -> List.of("beds-broken");
            case "kills" -> List.of("kills");
            case "star", "level", "stars" -> List.of("star");
            case "deaths" -> List.of("deaths");
            case "final_deaths" -> List.of("final-deaths");
            case "beds_lost" -> List.of("beds-lost");
            default -> List.of("wins");
        };
    }

    private static long statFromBw(Map<?, ?> bw, String stat) {
        for (String field : statFields(stat)) {
            long v = longVal(bw.get(field), 0L);
            if (v != 0 || field.equals(statFields(stat).get(0))) return v;
        }
        return 0L;
    }

    private static long longVal(Object v, long def) { return v instanceof Number n ? n.longValue() : def; }

    /**
     * Top players for a stat, read from live cached profiles plus every entry already in profiles.yml, newest
     * values winning for cached players. Sorted descending, ties by name.
     */
    public static List<TopEntry> top(String stat, int limit) {
        Map<String, TopEntry> rows = new LinkedHashMap<String, TopEntry>();
        for (Map.Entry<String, Object> e : YAML_ROOT.entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> sec)) continue;
            Map<?, ?> bw = sec.get("bedwars") instanceof Map<?, ?> m ? m : Map.of();
            String name = sec.get("name") == null ? "Unknown" : String.valueOf(sec.get("name"));
            UUID id = null;
            try { id = UUID.fromString(e.getKey()); } catch (Throwable ignored) { }
            rows.put(e.getKey(), new TopEntry(id, name, stat, statFromBw(bw, stat)));
        }
        for (Profile pr : BY_ID.values()) {
            if (!pr.real) continue;
            long v = switch (stat == null ? "wins" : stat.toLowerCase(java.util.Locale.ROOT)) {
                case "losses" -> pr.bwLosses;
                case "final_kills", "finalkills", "fk" -> pr.bwFinalKills;
                case "beds_broken", "bedsbroken", "beds" -> pr.bwBedsBroken;
                case "kills" -> pr.bwKills;
                case "star", "level", "stars" -> pr.bwStar;
                case "deaths" -> pr.bwDeaths;
                case "final_deaths" -> pr.bwFinalDeaths;
                case "beds_lost" -> pr.bwBedsLost;
                default -> pr.bwWins;
            };
            rows.put(pr.uuid.toString(), new TopEntry(pr.uuid, pr.name == null ? "Unknown" : pr.name, stat, v));
        }
        List<TopEntry> out = new ArrayList<TopEntry>(rows.values());
        out.removeIf(t -> t.value() <= 0);
        out.sort((a, b) -> {
            int c = Long.compare(b.value(), a.value());
            return c != 0 ? c : a.name().compareToIgnoreCase(b.name());
        });
        if (limit > 0 && out.size() > limit) return out.subList(0, limit);
        return out;
    }

    /** 1-based rank for a player on a stat, or 0 when unranked (value 0). */
    public static int leaderboardRank(UUID id, String stat) {
        if (id == null) return 0;
        List<TopEntry> all = top(stat, 0);
        for (int i = 0; i < all.size(); i++) {
            TopEntry t = all.get(i);
            if (id.equals(t.uuid())) return i + 1;
            if (t.uuid() == null && t.name().equalsIgnoreCase(get(id).name)) return i + 1;
        }
        return 0;
    }
}
