package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

/**
 * Central loader for the Spigot configuration surface on the Minestom port: {@code config.yml}, {@code network.yml},
 * {@code messages.yml}, {@code sidebar.yml} and {@code menus.yml}.
 *
 * <p>Bundled defaults live under {@code /net/h2020/minestom/defaults/} and are copied into the plugin data folder
 * (default {@code run/plugins/Lattice}) on first boot; an existing file is never overwritten, so operator edits
 * survive restarts. {@link #reload()} re-reads the same files and runs every registered reload listener, which is
 * what {@code /h2020 reload} and {@code /lattice reload} call.
 */
public final class LatticeConfig {

    private static final Logger LOG = Logger.getLogger("Lattice");
    private static final String RES = "/net/h2020/minestom/defaults/";
    public static final String[] FILES = {
            "config.yml", "network.yml", "messages.yml", "sidebar.yml", "menus.yml"
    };

    /** One sidebar line from sidebar.yml, with its optional comma-separated condition flags. */
    public static final class BoardLine {
        public final String text;
        public final Set<String> when;

        BoardLine(String text, Set<String> when) {
            this.text = text == null ? "" : text;
            this.when = when == null || when.isEmpty()
                    ? Collections.<String>emptySet()
                    : Collections.unmodifiableSet(new LinkedHashSet<String>(when));
        }
    }

    /** One sidebar board from sidebar.yml. {@code custom} is false while the entry matches the bundled default. */
    public static final class Board {
        public final String name;
        public final boolean enabled;
        public final String title;
        public final List<BoardLine> lines;
        public final boolean custom;

        Board(String name, boolean enabled, String title, List<BoardLine> lines, boolean custom) {
            this.name = name;
            this.enabled = enabled;
            this.title = title == null ? "" : title;
            this.lines = Collections.unmodifiableList(new ArrayList<BoardLine>(lines));
            this.custom = custom;
        }

        public List<String> render(Map<String, String> vars, Set<String> flags, List<String> teamLines) {
            List<String> out = new ArrayList<String>();
            for (BoardLine line : lines) {
                if (!line.when.isEmpty() && (flags == null || !flags.containsAll(line.when))) continue;
                String text = substitute(line.text, vars);
                if ("%teams%".equals(text)) {
                    if (teamLines == null) continue;
                    for (String teamLine : teamLines) out.add(color(substitute(teamLine, vars)));
                    continue;
                }
                out.add(color(text));
            }
            return out;
        }

        public String renderTitle(Map<String, String> vars) {
            return color(substitute(title, vars));
        }

        boolean sameAs(Board other) {
            if (other == null || enabled != other.enabled || !title.equals(other.title)) return false;
            if (lines.size() != other.lines.size()) return false;
            for (int i = 0; i < lines.size(); i++) {
                BoardLine a = lines.get(i), b = other.lines.get(i);
                if (!a.text.equals(b.text) || !a.when.equals(b.when)) return false;
            }
            return true;
        }
    }

    /** Snapshot of every configurable value, refreshed as a unit on reload. */
    public static final class Config {
        // maps:
        public List<String> disabledTags = new ArrayList<String>();
        public String mainLobbyWorld = "swofty_lobby_main";
        public String bedwarsLobbyWorld = "swofty_lobby_bedwars";
        public String skywarsLobbyWorld = "swofty_lobby_skywars";
        public String duelsLobbyWorld = "Duels Lobby 2021";

        // core:
        public String date = "07/14/20";
        public Rank defaultRank = Rank.MVP_PLUS;
        public String defaultPlusColor = "RED";
        public int defaultLevel = 87;
        public String tabHeader = color("\u00a7bYou are playing on \u00a7e\u00a7lMC.HYPIXEL.NET");
        public String tabFooter = color("\u00a7bRanks, Boosters & MORE! \u00a7c\u00a7lSTORE.HYPIXEL.NET");
        public int lobbyNumber = 3;
        public int lobbyCount = 12;
        public int lobbyBots = 0;
        public boolean fakePlayerCounts = false;
        public boolean bedwarsFakePlayerCounts = false;
        public boolean skywarsFakePlayerCounts = false;
        public int backgroundGames = 0;
        public List<String> backgroundTypes = new ArrayList<String>(List.of(
                "bedwars_eight_one", "bedwars_eight_two", "solo_normal", "solo_insane"));
        public boolean botFillEnabled = true;
        public boolean fetchSkins = true;
        public List<String> skinSources = new ArrayList<String>(List.of(
                "Notch", "jeb_", "Dinnerbone", "Grumm", "NathanSword", "Searge"));
        public long botsAiPathBudgetMicros = 4000L;
        public int botsAiRaycastsPerTick = 240;
        public String quickBuyCacheApi = "https://api.bordic.xyz/v3/cache/hypixel";
        public double fillMinSeconds = 20, fillMaxSeconds = 60, fillSpeed = 1.0, cheaterPercent = 0;
        public List<String> cheatTypes = new ArrayList<String>(List.of(
                "KILLAURA", "REACH", "AUTOCLICKER", "FLY", "SPEED", "SCAFFOLD", "VELOCITY", "NOFALL", "FASTPLACE"));
        public double requeueChance = 0.55, lobbyChance = 0.25, leaveAfterElimination = 0.7;
        public Map<String, String> npcSkins = new LinkedHashMap<String, String>();
        public Map<String, Object> npcPositions = new LinkedHashMap<String, Object>();
        public boolean opLocalPlayers = true;
        public boolean simulatedPing = false;
        // spark profiler: /spark works out of the box; set core.spark: false to keep it off
        public boolean spark = true;

        // via module: built-in 1.8 (protocol 47) compatibility endpoint
        public boolean viaEnabled = true;
        public String viaBind = "0.0.0.0:25566";
        public String viaBackend = "";
        public String viaAuthMethod = "NONE";
        public boolean viaOnlineMode = false;
        public int viaCompressionThreshold = 256;
        public Map<String, Object> viaRaw = new LinkedHashMap<String, Object>();

        // network.yml brand:
        public String networkName = "MC.HYPIXEL.NET";
        public String motd = "&e&lHYPIXEL &7- &fBed Wars, SkyWars and more";

        // bots:
        public double averageSkill = -1;
        public boolean perceivedLatency = true;
        public boolean combatBlockPlay = true;
        public boolean fireballPlay = true;
        public boolean bedRaid = true;
        public boolean diagonalStance = false;

        // bedwars:
        public int bwMinPlayers = 0;
        public int bwCountdown = 20;
        public int bwFullCountdown = 10;
        public int bwRespawnSeconds = 5;
        public int bwEndSeconds = 10;
        public double bwTimelineScale = 1.0;
        public int bwIslandRadius = 12;

        // skywars:
        public int skywarsMinPlayers = 0;
        public Map<String, Integer> skywarsModeMinPlayers = new LinkedHashMap<String, Integer>();

        // watchdog (kept so the section is parsed even though the port has no watchdog)
        public Map<String, Object> watchdog = new LinkedHashMap<String, Object>();

        public Map<String, Board> boards = new LinkedHashMap<String, Board>();
        public Map<String, Map<String, Object>> customMenus = new LinkedHashMap<String, Map<String, Object>>();
        /** menus.yml {@code menus:} and {@code hotbar:}, as written. */
        public Map<String, Object> menuStyles = new LinkedHashMap<String, Object>();
        public Map<String, Object> hotbar = new LinkedHashMap<String, Object>();

        public String dateText() {
            String d = date == null ? "" : date.trim();
            if (d.isEmpty() || d.equalsIgnoreCase("today"))
                return new SimpleDateFormat("MM/dd/yy").format(new Date());
            return d;
        }

        public Board board(String name) {
            return name == null ? null : boards.get(name);
        }

        public List<String> disabledTags() {
            return disabledTags;
        }

        public int skywarsMinPlayers(String modeId, int fallback) {
            if (modeId != null) {
                Integer per = skywarsModeMinPlayers.get(modeId.toLowerCase(Locale.ROOT));
                if (per != null) return per;
            }
            return skywarsMinPlayers > 0 ? skywarsMinPlayers : fallback;
        }

        /** core.npc-positions.<id>[.worlds.<world>] to {x,y,z,yaw}, or null when not set. */
        public double[] npcPosition(String id, String world) {
            Object node = npcPositions.get(id);
            if (node instanceof Map<?, ?> m) {
                Object worlds = m.get("worlds");
                if (world != null && worlds instanceof Map<?, ?> wm && wm.get(world) instanceof Map<?, ?>)
                    node = wm.get(world);
                if (node instanceof Map<?, ?> pos && pos.get("x") instanceof Number
                        && pos.get("y") instanceof Number && pos.get("z") instanceof Number) {
                    double yaw = pos.get("yaw") instanceof Number n ? n.doubleValue() : 0;
                    return new double[]{((Number) pos.get("x")).doubleValue(),
                            ((Number) pos.get("y")).doubleValue(),
                            ((Number) pos.get("z")).doubleValue(), yaw};
                }
            }
            return null;
        }
    }

    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<Runnable>();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static volatile Config current = new Config();
    private static volatile Path dataDir = Path.of("run/plugins/Lattice");
    private static volatile Path configFile = Path.of("run/plugins/Lattice/config.yml");

    private LatticeConfig() { }

    /** Resolve the data folder, copy any missing bundled defaults, load everything. Call once at boot. */
    public static synchronized void init() {
        reload();
    }

    /** Re-read the configured files (resolving {@code lattice.config} again) and run reload listeners. */
    public static synchronized void reload() {
        Path cf = Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
        Path dir = cf.toAbsolutePath().getParent();
        if (dir == null) dir = Path.of("run/plugins/Lattice").toAbsolutePath();
        configFile = cf;
        dataDir = dir;
        ensureDefaults(dir);
        Config next = load(cf, dir);
        current = next;
        for (Runnable listener : LISTENERS) {
            try {
                listener.run();
            } catch (Throwable t) {
                LOG.warning("[config] reload listener failed: " + t);
            }
        }
    }

    public static Config get() { return current; }
    public static Path dataDir() { return dataDir; }
    public static Path configFile() { return configFile; }

    /**
     * Persist one hub NPC pad under {@code core.npc-positions.<id>.worlds.<world>} and update the live config
     * snapshot, matching the shape {@link Config#npcPosition(String, String)} reads. Used by {@code /lattice
     * setlobby npc} and the map editor on a hub.
     */
    @SuppressWarnings("unchecked")
    public static synchronized boolean persistNpcPosition(String id, String world, double x, double y, double z,
                                                           float yaw) {
        if (id == null || world == null) return false;
        Map<String, Object> root = readYaml(configFile);
        Map<String, Object> core = mapOrNew(root, "core");
        root.put("core", core);
        Map<String, Object> positions = mapOrNew(core, "npc-positions");
        core.put("npc-positions", positions);
        Map<String, Object> npc = mapOrNew(positions, id);
        positions.put(id, npc);
        Map<String, Object> worlds = mapOrNew(npc, "worlds");
        npc.put("worlds", worlds);
        Map<String, Object> at = new LinkedHashMap<String, Object>();
        at.put("x", Math.round(x * 100) / 100.0);
        at.put("y", Math.round(y * 100) / 100.0);
        at.put("z", Math.round(z * 100) / 100.0);
        at.put("yaw", Math.round(yaw));
        worlds.put(world, at);
        // update the live snapshot too, so the next LobbyNpcs.spawn/read sees the move without a full reload
        Map<String, Object> live = current.npcPositions;
        Map<String, Object> liveNpc = mapOrNew(live, id);
        live.put(id, liveNpc);
        Map<String, Object> liveWorlds = mapOrNew(liveNpc, "worlds");
        liveNpc.put("worlds", liveWorlds);
        liveWorlds.put(world, new LinkedHashMap<String, Object>(at));
        try {
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(configFile, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Map<String, Object> mapOrNew(Map<String, Object> parent, String key) {
        Object cur = parent.get(key);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (cur instanceof Map<?, ?> m)
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        parent.put(key, out);
        return out;
    }

    /** Register a callback run after every successful reload (modules use this to re-apply settings). */
    public static void onReload(Runnable listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    /** Remove all reload listeners (selftest only). */
    public static void clearListeners() { LISTENERS.clear(); }

    /** Copy a bundled default to {@code dir/name} when the file does not exist yet. */
    private static void ensureDefaults(Path dir) {
        try {
            if (dir != null) Files.createDirectories(dir);
            for (String name : FILES) {
                Path target = dir.resolve(name);
                if (Files.exists(target)) continue;
                try (InputStream in = LatticeConfig.class.getResourceAsStream(RES + name)) {
                    if (in == null) continue;
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (Throwable t) {
            LOG.warning("[config] could not install default config files in " + dir + ": " + t);
        }
    }

    /** Read one bundled default YAML resource as a map, or null when missing. */
    public static Map<String, Object> bundled(String name) {
        try (InputStream in = LatticeConfig.class.getResourceAsStream(RES + name)) {
            if (in == null) return null;
            Object root = new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return asMap(root);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Config load(Path cf, Path dir) {
        Config c = new Config();
        Map<String, Object> root = readYaml(cf);
        Map<String, Object> maps = map(root.get("maps"));
        if (maps != null) {
            c.disabledTags = stringList(maps.get("disabled-tags"), true);
            c.mainLobbyWorld = str(maps.get("main-lobby-world"), c.mainLobbyWorld).trim().isEmpty()
                    ? c.mainLobbyWorld : str(maps.get("main-lobby-world"), c.mainLobbyWorld);
            c.bedwarsLobbyWorld = str(maps.get("bedwars-lobby-world"), c.bedwarsLobbyWorld);
            c.skywarsLobbyWorld = str(maps.get("skywars-lobby-world"), c.skywarsLobbyWorld);
            c.duelsLobbyWorld = str(maps.get("duels-lobby-world"), c.duelsLobbyWorld);
        }
        Map<String, Object> core = map(root.get("core"));
        if (core != null) {
            c.date = str(core.get("date"), c.date);
            Rank rank = Rank.parse(str(core.get("default-rank"), null));
            if (rank != null) c.defaultRank = rank;
            String pc = str(core.get("default-plus-color"), null);
            if (pc != null && !pc.isBlank()) c.defaultPlusColor = Rank.colorName(pc);
            c.defaultLevel = Math.max(1, intVal(core.get("default-level"), c.defaultLevel));
            Map<String, Object> tab = map(core.get("tab"));
            if (tab != null) {
                if (tab.get("header") instanceof String s) c.tabHeader = color(s);
                if (tab.get("footer") instanceof String s) c.tabFooter = color(s);
            }
            c.lobbyNumber = Math.max(1, intVal(core.get("lobby-number"), c.lobbyNumber));
            c.lobbyCount = Math.max(1, Math.min(28, intVal(core.get("lobby-count"), c.lobbyCount)));
            c.lobbyBots = Math.max(0, intVal(core.get("lobby-bots"), c.lobbyBots));
            c.fakePlayerCounts = bool(core.get("fake-player-counts"), c.fakePlayerCounts);
            Object fakeMap = core.get("fake-player-counts");
            if (fakeMap instanceof Map<?, ?> fm) {
                Object bw = fm.get("bedwars"); if (bw instanceof Boolean b) c.bedwarsFakePlayerCounts = b;
                Object sw = fm.get("skywars"); if (sw instanceof Boolean b) c.skywarsFakePlayerCounts = b;
            }
            c.backgroundGames = Math.max(0, intVal(core.get("background-games"), c.backgroundGames));
            List<String> bg = stringList(core.get("background-types"), true);
            if (!bg.isEmpty()) c.backgroundTypes = bg;
            Map<String, Object> fill = map(core.get("bot-fill"));
            if (fill != null) {
                c.botFillEnabled = bool(fill.get("enabled"), c.botFillEnabled);
                if (fill.containsKey("amount")) // written by an earlier version, minimum or full
                    System.out.println("[lattice] config: core.bot-fill.amount is no longer used, the line can go. Bots fill every game a player is in.");
                c.fillMinSeconds = Math.max(1, dbl(fill.get("min-seconds"), c.fillMinSeconds));
                c.fillMaxSeconds = Math.max(c.fillMinSeconds, dbl(fill.get("max-seconds"), c.fillMaxSeconds));
                c.fillSpeed = Math.max(0.05, dbl(fill.get("speed"), c.fillSpeed));
                c.cheaterPercent = clamp(dbl(fill.get("cheater-percent"), c.cheaterPercent), 0, 100);
                List<String> cheats = stringList(fill.get("cheat-types"), false);
                if (!cheats.isEmpty()) {
                    List<String> upper = new ArrayList<String>();
                    for (String cheat : cheats) upper.add(cheat.toUpperCase(Locale.ROOT));
                    c.cheatTypes = upper;
                }
            }
            Map<String, Object> churn = map(core.get("bot-churn"));
            if (churn != null) {
                c.requeueChance = dbl(churn.get("requeue-chance"), c.requeueChance);
                c.lobbyChance = dbl(churn.get("lobby-chance"), c.lobbyChance);
                c.leaveAfterElimination = dbl(churn.get("leave-after-elimination"), c.leaveAfterElimination);
            }
            Map<String, Object> skins = map(core.get("npc-skins"));
            if (skins != null) {
                for (Map.Entry<String, Object> e : skins.entrySet())
                    if (e.getValue() != null)
                        c.npcSkins.put(e.getKey().toLowerCase(Locale.ROOT), String.valueOf(e.getValue()));
            }
            Map<String, Object> pos = map(core.get("npc-positions"));
            if (pos != null) c.npcPositions = new LinkedHashMap<String, Object>(pos);
            c.opLocalPlayers = bool(core.get("op-local-players"), c.opLocalPlayers);
            c.simulatedPing = bool(core.get("simulated-ping"), c.simulatedPing);
            c.spark = bool(core.get("spark"), c.spark);
        }

        Map<String, Object> network = readYaml(dir == null ? null : dir.resolve("network.yml"));
        Map<String, Object> brand = map(network.get("brand"));
        if (brand != null) {
            if (brand.get("name") instanceof String s) c.networkName = s;
            if (brand.get("tab-header") instanceof String s) c.tabHeader = color(s);
            if (brand.get("tab-footer") instanceof String s) c.tabFooter = color(s);
            if (brand.get("motd") instanceof String s) c.motd = s;
            if (brand.get("fake-player-counts") instanceof Boolean b) c.fakePlayerCounts = b;
            if (brand.get("lobby-number") instanceof Number n) c.lobbyNumber = Math.max(1, n.intValue());
        }

        Map<String, Object> bots = map(root.get("bots"));
        if (bots != null) {
            c.averageSkill = dbl(bots.get("average-skill"), c.averageSkill);
            c.perceivedLatency = bool(bots.get("perceived-latency"), c.perceivedLatency);
            c.combatBlockPlay = bool(bots.get("combat-block-play"), c.combatBlockPlay);
            c.fireballPlay = bool(bots.get("fireball-play"), c.fireballPlay);
            c.bedRaid = bool(bots.get("bed-raid"), c.bedRaid);
            c.diagonalStance = bool(bots.get("diagonal-stance"), c.diagonalStance);
            c.fetchSkins = bool(bots.get("fetchSkins"), c.fetchSkins);
            c.fetchSkins = bool(bots.get("fetch-skins"), c.fetchSkins);
            List<String> sources = stringList(bots.get("skinSources"), false);
            if (sources.isEmpty()) sources = stringList(bots.get("skin-sources"), false);
            if (!sources.isEmpty()) c.skinSources = sources;
        }

        Map<String, Object> botsAi = map(root.get("bots-ai"));
        if (botsAi != null) {
            long budget = intVal(botsAi.get("path-budget-micros"), (int) c.botsAiPathBudgetMicros);
            if (botsAi.get("path-budget-micros") instanceof Number n) budget = n.longValue();
            c.botsAiPathBudgetMicros = Math.max(200L, budget);
            c.botsAiRaycastsPerTick = Math.max(16, intVal(botsAi.get("raycasts-per-tick"), c.botsAiRaycastsPerTick));
        }
        Map<String, Object> quickBuy = map(root.get("quick-buy"));
        if (quickBuy != null) {
            String api = str(quickBuy.get("cache-api"), c.quickBuyCacheApi);
            if (api != null && !api.isBlank()) c.quickBuyCacheApi = api;
        }

        Map<String, Object> bw = map(root.get("bedwars"));
        if (bw != null) {
            c.bwMinPlayers = Math.max(0, intVal(bw.get("min-players"), c.bwMinPlayers));
            c.bedwarsFakePlayerCounts = bool(bw.get("fake-player-counts"), c.bedwarsFakePlayerCounts);
            c.bwCountdown = Math.max(1, intVal(bw.get("countdown"), c.bwCountdown));
            c.bwFullCountdown = Math.max(1, intVal(bw.get("full-countdown"), c.bwFullCountdown));
            c.bwRespawnSeconds = Math.max(1, intVal(bw.get("respawn-seconds"), c.bwRespawnSeconds));
            c.bwEndSeconds = Math.max(3, intVal(bw.get("end-seconds"), c.bwEndSeconds));
            c.bwTimelineScale = Math.max(0.01, dbl(bw.get("timeline-scale"), c.bwTimelineScale));
            c.bwIslandRadius = Math.max(4, intVal(bw.get("island-radius"), c.bwIslandRadius));
        }

        Map<String, Object> sw = map(root.get("skywars"));
        if (sw != null) {
            c.skywarsFakePlayerCounts = bool(sw.get("fake-player-counts"), c.skywarsFakePlayerCounts);
            if (sw.get("min-players") instanceof Number n) c.skywarsMinPlayers = Math.max(0, n.intValue());
            else if (sw.get("min-players") instanceof Map<?, ?> per) {
                for (Map.Entry<?, ?> e : per.entrySet())
                    if (e.getValue() instanceof Number n)
                        c.skywarsModeMinPlayers.put(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT),
                                Math.max(0, n.intValue()));
            }
            if (sw.get("min-players") instanceof String s) {
                try { c.skywarsMinPlayers = Math.max(0, Integer.parseInt(s.trim())); }
                catch (NumberFormatException ignored) { }
            }
        }

        Map<String, Object> via = map(root.get("via"));
        if (via != null) {
            c.viaEnabled = bool(via.get("enabled"), c.viaEnabled);
            c.viaBind = str(via.get("bind-address"), c.viaBind);
            c.viaBackend = str(via.get("backend-address"), c.viaBackend);
            c.viaAuthMethod = str(via.get("auth-method"), c.viaAuthMethod);
            c.viaOnlineMode = bool(via.get("online-mode"), c.viaOnlineMode);
            c.viaCompressionThreshold = intVal(via.get("compression-threshold"), c.viaCompressionThreshold);
            c.viaRaw = new LinkedHashMap<String, Object>(via);
        }

        Map<String, Object> watchdog = map(root.get("watchdog"));
        if (watchdog != null) c.watchdog = new LinkedHashMap<String, Object>(watchdog);

        c.boards = loadBoards(dir);
        c.customMenus = loadCustomMenus(dir);
        Map<String, Object> menus = readYaml(dir == null ? null : dir.resolve("menus.yml"));
        c.menuStyles = MenuStyle.section(menus.get("menus"));
        c.hotbar = MenuStyle.section(menus.get("hotbar"));
        return c;
    }

    private static Map<String, Board> loadBoards(Path dir) {
        Map<String, Object> userRoot = readYaml(dir == null ? null : dir.resolve("sidebar.yml"));
        Map<String, Board> out = parseBoards(userRoot);
        Map<String, Board> defaults = parseBoards(bundled("sidebar.yml"));
        for (Map.Entry<String, Board> e : out.entrySet()) {
            Board def = defaults.get(e.getKey());
            if (def != null && e.getValue().sameAs(def)) {
                e.setValue(new Board(e.getKey(), e.getValue().enabled, e.getValue().title, e.getValue().lines, false));
            }
        }
        return out;
    }

    private static Map<String, Board> parseBoards(Map<String, Object> root) {
        Map<String, Board> out = new LinkedHashMap<String, Board>();
        if (root == null) return out;
        Map<String, Object> boards = map(root.get("boards"));
        if (boards == null) return out;
        for (Map.Entry<String, Object> e : boards.entrySet()) {
            Map<String, Object> b = map(e.getValue());
            if (b == null) continue;
            boolean enabled = bool(b.get("enabled"), true);
            String title = str(b.get("title"), "");
            List<BoardLine> lines = new ArrayList<BoardLine>();
            Object raw = b.get("lines");
            if (raw instanceof List<?> list) {
                for (Object entry : list) {
                    if (entry instanceof String s) {
                        lines.add(new BoardLine(s, null));
                    } else if (entry instanceof Map<?, ?> lm) {
                        Object text = lm.get("text");
                        Set<String> when = new LinkedHashSet<String>();
                        Object cond = lm.get("when");
                        if (cond instanceof List<?> lw) {
                            for (Object o : lw) if (o != null && !String.valueOf(o).trim().isEmpty())
                                when.add(String.valueOf(o).trim().toLowerCase(Locale.ROOT));
                        } else if (cond != null) {
                            for (String part : String.valueOf(cond).split(",")) {
                                String flag = part.trim().toLowerCase(Locale.ROOT);
                                if (!flag.isEmpty()) when.add(flag);
                            }
                        }
                        lines.add(new BoardLine(text == null ? "" : String.valueOf(text), when));
                    }
                }
            }
            out.put(e.getKey().toLowerCase(Locale.ROOT),
                    new Board(e.getKey(), enabled, title, lines, true));
        }
        return out;
    }

    private static Map<String, Map<String, Object>> loadCustomMenus(Path dir) {
        Map<String, Object> userRoot = readYaml(dir == null ? null : dir.resolve("menus.yml"));
        Map<String, Object> defaultRoot = bundled("menus.yml");
        Map<String, Map<String, Object>> out = new LinkedHashMap<String, Map<String, Object>>();
        if (userRoot == null) return out;
        for (Map.Entry<String, Object> e : userRoot.entrySet()) {
            Map<String, Object> entry = map(e.getValue());
            if (entry == null) continue;
            String id = e.getKey().toLowerCase(Locale.ROOT);
            if (id.equals("menus") || id.equals("hotbar")) continue;
            Map<String, Object> def = defaultRoot == null ? null : map(defaultRoot.get(e.getKey()));
            if (def != null && Objects.equals(entry, def)) continue;
            out.put(id, entry);
        }
        return out;
    }

    public static Map<String, Map<String, Object>> customMenus() { return current.customMenus; }

    /** What menus.yml says about one chest menu; empty when it says nothing. */
    public static Map<String, Object> menuStyle(String id) { return MenuStyle.section(current.menuStyles.get(id)); }

    /** Legacy-colour string from an &-coded config value. */
    public static String color(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '&' && i + 1 < s.length() && isColorCode(s.charAt(i + 1))) {
                sb.append('\u00a7').append(Character.toLowerCase(s.charAt(i + 1)));
                i++;
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static boolean isColorCode(char c) {
        char l = Character.toLowerCase(c);
        return (l >= '0' && l <= '9') || (l >= 'a' && l <= 'f') || l == 'k' || l == 'l' || l == 'm'
                || l == 'n' || l == 'o' || l == 'r' || l == 'x';
    }

    public static Component component(String legacy) {
        return LEGACY.deserialize(legacy == null ? "" : legacy);
    }

    /** The configured MOTD as a legacy-coloured string. */
    public static String motdLegacy() { return color(current.motd); }

    public static Map<String, Object> readYaml(Path file) {
        if (file == null || !Files.isRegularFile(file)) return new LinkedHashMap<String, Object>();
        try {
            Object root = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            Map<String, Object> m = asMap(root);
            return m == null ? new LinkedHashMap<String, Object>() : m;
        } catch (Throwable t) {
            LOG.warning("[config] could not read " + file + ": " + t);
            return new LinkedHashMap<String, Object>();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        if (!(o instanceof Map<?, ?> m)) return null;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return asMap(o);
    }

    private static String substitute(String text, Map<String, String> vars) {
        if (text == null) return "";
        if (vars == null || vars.isEmpty() || text.indexOf('%') < 0) return text;
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int open = text.indexOf('%', i);
            if (open < 0) { sb.append(text.substring(i)); break; }
            int close = text.indexOf('%', open + 1);
            if (close < 0) { sb.append(text.substring(i)); break; }
            sb.append(text, i, open);
            String key = text.substring(open + 1, close);
            String val = vars.get(key);
            sb.append(val == null ? text.substring(open, close + 1) : val);
            i = close + 1;
        }
        return sb.toString();
    }

    private static List<String> stringList(Object v, boolean lower) {
        List<String> out = new ArrayList<String>();
        if (v instanceof List<?> list) {
            for (Object o : list) {
                if (o == null) continue;
                String s = String.valueOf(o).trim();
                if (s.isEmpty()) continue;
                out.add(lower ? s.toLowerCase(Locale.ROOT) : s);
            }
        }
        return out;
    }

    private static String str(Object v, String def) {
        return v == null ? def : String.valueOf(v);
    }

    private static int intVal(Object v, int def) {
        return v instanceof Number n ? n.intValue() : def;
    }

    private static double dbl(Object v, double def) {
        return v instanceof Number n ? n.doubleValue() : def;
    }

    private static boolean bool(Object v, boolean def) {
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        return def;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
