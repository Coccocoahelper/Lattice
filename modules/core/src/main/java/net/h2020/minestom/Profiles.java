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
        public volatile int swLevel = 1, swExp, swExpProgressPct, swCoins, swSouls, swTokens, swKills, swWins;
        /** Plugin-owned per-player data, keyed by namespace (for example "bedwars.quickbuy"). */
        public final Map<String, String> pluginData = new ConcurrentHashMap<String, String>();
        /** Per-family hub choice and when it was picked, so login lands in the most recently chosen hub. */
        public final Map<String, String> lobbyChoice = new ConcurrentHashMap<String, String>();
        public final Map<String, Long> lobbyPickedAt = new ConcurrentHashMap<String, Long>();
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
        if (!Lobby.isBot(p)) pr.real = true;
        return pr;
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
}
