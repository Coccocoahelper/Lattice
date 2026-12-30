package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.Weather;
import net.minestom.server.timer.TaskSchedule;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The lobbies: the main lobby plus one per game family (Bed Wars, SkyWars, Duels, Practice).
 *
 * <p>This is the Minestom equivalent of the Bukkit {@code LobbyManager}: each lobby is its own instance with its
 * own spawn, NPCs and hotbar, and {@link #send(Player, String)} is the instance switch used by the Game Menu,
 * the hub NPCs and the queue routing. The main-lobby helpers ({@link #instance()} / {@link #spawn()}) stay as they
 * were for existing callers.
 */
public final class Lobby {

    public static final String MAIN = "MAIN";
    public static final String BEDWARS = "BEDWARS";
    public static final String SKYWARS = "SKYWARS";
    public static final String DUELS = "DUELS";
    public static final String PRACTICE = "PRACTICE";
    public static final String[] GAME_FAMILIES = {BEDWARS, SKYWARS, DUELS, PRACTICE};

    private static final Map<String, InstanceContainer> INSTANCES = new LinkedHashMap<String, InstanceContainer>();
    private static final Map<String, Pos> SPAWNS = new LinkedHashMap<String, Pos>();
    private static final Map<String, LobbyNpcs> NPCS = new LinkedHashMap<String, LobbyNpcs>();
    private static final Map<String, InstanceContainer> CHOICE_INSTANCES = new LinkedHashMap<String, InstanceContainer>();
    private static final Map<String, Pos> CHOICE_SPAWNS = new LinkedHashMap<String, Pos>();
    private static final Map<InstanceContainer, String> CHOICE_FAMILY = new java.util.IdentityHashMap<InstanceContainer, String>();
    private static final Map<java.util.UUID, String> ACTIVE_CHOICE = new java.util.concurrent.ConcurrentHashMap<java.util.UUID, String>();
    private static MapCatalog catalog;

    private static InstanceContainer lobby;
    private static Pos spawn;
    private static Games games;
    private static boolean started;
    private static long lastJoinMessage;

    private Lobby() { }

    /** Bind the map catalog used to materialise a player-picked hub. */
    public static void setCatalog(MapCatalog c) { catalog = c; }

    /** Bind the main lobby instance and start its once-a-second board and void-guard tasks. */
    public static void init(InstanceContainer instance, Pos spawnPos, Games running) {
        lobby = instance;
        spawn = spawnPos;
        games = running;
        if (instance != null) INSTANCES.put(MAIN, instance);
        if (spawnPos != null) SPAWNS.put(MAIN, spawnPos);
        if (lobby != null) {
            try {
                lobby.setTime(6000);
                lobby.setWeather(Weather.CLEAR);
            } catch (Throwable ignored) { }
            LobbyWorldSettings.apply(lobby);
        }
        if (started) return;
        started = true;
        MinecraftServer.getSchedulerManager().buildTask(Lobby::tickLobby)
                .repeat(TaskSchedule.tick(20)).schedule();
        MinecraftServer.getSchedulerManager().buildTask(Lobby::tickVoidGuard)
                .repeat(TaskSchedule.tick(4)).schedule();
        MinecraftServer.getSchedulerManager().buildTask(Cosmetics::tickAll)
                .repeat(TaskSchedule.tick(5)).schedule();
    }

    /** Normalise a family tag to the lobby key used here. */
    public static String familyKey(String family) {
        if (family == null || family.isBlank()) return MAIN;
        String f = family.toUpperCase(java.util.Locale.ROOT);
        if (f.equals("MAIN") || f.equals("HUB") || f.equals("LOBBY")) return MAIN;
        if (f.startsWith("BEDWARS")) return BEDWARS;
        if (f.startsWith("SKYWARS")) return SKYWARS;
        if (f.startsWith("DUELS")) return DUELS;
        if (f.startsWith("PRACTICE")) return PRACTICE;
        return f;
    }

    /** Register a family's lobby instance and spawn. Called by the boot loader and the selftest fixtures. */
    public static void registerLobby(String family, InstanceContainer instance, Pos spawnPos) {
        String key = familyKey(family);
        if (instance == null || spawnPos == null) return;
        INSTANCES.put(key, instance);
        SPAWNS.put(key, spawnPos);
        try {
            instance.setTime(6000);
            instance.setWeather(Weather.CLEAR);
        } catch (Throwable ignored) { }
        LobbyWorldSettings.apply(instance);
        if (key.equals(MAIN)) {
            lobby = instance;
            spawn = spawnPos;
        }
    }

    /** Remember the NPCs spawned for a lobby, for the click handler and the selftest. */
    public static void registerNpcs(String family, LobbyNpcs npcs) {
        NPCS.put(familyKey(family), npcs);
    }

    public static LobbyNpcs npcsFor(String family) { return NPCS.get(familyKey(family)); }

    public static InstanceContainer instance() { return lobby; }
    public static Pos spawn() { return spawn; }
    public static void setSpawn(Pos pos) {
        setSpawn(MAIN, pos);
    }

    /** Set a lobby's live spawn (MAIN also updates the legacy main-lobby fields). */
    public static void setSpawn(String family, Pos pos) {
        if (pos == null) return;
        String key = familyKey(family);
        SPAWNS.put(key, pos);
        if (key.equals(MAIN)) spawn = pos;
    }

    /** The lobby instance for a family, falling back to the main lobby when that family is not loaded. */
    public static InstanceContainer instanceFor(String family) {
        String key = familyKey(family);
        InstanceContainer out = INSTANCES.get(key);
        return out != null ? out : lobby;
    }

    /** The spawn of a family lobby, falling back to the main lobby spawn. */
    public static Pos spawnFor(String family) {
        String key = familyKey(family);
        Pos out = SPAWNS.get(key);
        return out != null ? out : spawn;
    }

    /** The lobby key an instance belongs to, or null when it is not one of our lobby instances. */
    public static String familyOf(Instance instance) {
        if (instance == null) return null;
        for (Map.Entry<String, InstanceContainer> e : INSTANCES.entrySet())
            if (e.getValue() == instance) return e.getKey();
        String ch = CHOICE_FAMILY.get(instance);
        return ch;
    }

    /** The lobby key a player is standing in, or null when they are not in a lobby instance. */
    public static String familyOf(Player p) {
        return p == null ? null : familyOf(p.getInstance());
    }

    public static boolean isMainLobby(Instance instance) {
        return instance != null && instance == lobby;
    }

    public static boolean isLobbyInstance(Instance instance) {
        return familyOf(instance) != null;
    }

    public static java.util.List<String> registeredFamilies() {
        return new java.util.ArrayList<String>(INSTANCES.keySet());
    }

    /** The server config file (same property as the admin command and module settings). */
    public static Path configPath() {
        return Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
    }

    /** The lobby-npcs.yml path: the property, then the two plugin data locations used by the run task. */
    public static Path npcFile() {
        String prop = System.getProperty("lattice.npcs");
        if (prop != null && !prop.isBlank()) return Path.of(prop);
        Path main = Path.of("run/plugins/Lattice/lobby-npcs.yml");
        if (Files.isRegularFile(main)) return main;
        Path nested = Path.of("run/plugins/Lattice/Lattice/lobby-npcs.yml");
        return Files.isRegularFile(nested) ? nested : main;
    }

    /** The hub key under {@code core.lobby-spawns}, matching main's configuredHubKey for the main lobby. */
    public static String spawnKey() { return spawnKey(MAIN); }

    /** The hub key for a family, read from maps.<family>-lobby-world or the canonical default. */
    public static String spawnKey(String family) {
        String key = familyKey(family);
        if (key.equals(MAIN)) {
            Map<String, Object> root = readConfig(configPath());
            Object maps = root.get("maps");
            if (maps instanceof Map<?, ?> mm) {
                Object v = mm.get("main-lobby-world");
                if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v);
            }
            return "swofty_lobby_main";
        }
        String field = switch (key) {
            case BEDWARS -> "bedwars-lobby-world";
            case SKYWARS -> "skywars-lobby-world";
            case DUELS -> "duels-lobby-world";
            case PRACTICE -> "practice-lobby-world";
            default -> key.toLowerCase(java.util.Locale.ROOT) + "-lobby-world";
        };
        Map<String, Object> root = readConfig(configPath());
        Object maps = root.get("maps");
        if (maps instanceof Map<?, ?> mm) {
            Object v = mm.get(field);
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v);
        }
        return switch (key) {
            case BEDWARS -> "swofty_lobby_bedwars";
            case SKYWARS -> "swofty_lobby_skywars";
            case DUELS -> "Duels Lobby 2021";
            case PRACTICE -> "h2020_lobby_practice";
            default -> "h2020_lobby_" + key.toLowerCase(java.util.Locale.ROOT);
        };
    }

    /** The saved lobby spawn from config, or null when none has been set via /h2020 setspawn. */
    public static Pos savedSpawn() {
        return readSavedSpawn(configPath(), spawnKey());
    }

    /** The saved spawn for a family lobby, checked under its configured name, id and picked-hub key. */
    public static Pos savedSpawn(String family) {
        String key = familyKey(family);
        if (key.equals(MAIN)) return savedSpawn();
        Path file = configPath();
        String name = spawnKey(key);
        Set<String> candidates = new LinkedHashSet<String>();
        candidates.add(name);
        String id = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        candidates.add(id);
        candidates.add("h2020_lobby_choice/" + id);
        for (String c : candidates) {
            Pos p = readSavedSpawn(file, c);
            if (p != null) return p;
        }
        return null;
    }

    /** Read {@code core.lobby-spawns.<key>} from a config file; null when absent or incomplete. */
    public static Pos readSavedSpawn(Path file, String key) {
        if (file == null || key == null) return null;
        Object cur = readConfig(file);
        for (String part : new String[]{"core", "lobby-spawns", key}) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            cur = m.get(part);
        }
        if (!(cur instanceof Map<?, ?> c)) return null;
        Object x = c.get("x"), y = c.get("y"), z = c.get("z");
        if (!(x instanceof Number) || !(y instanceof Number) || !(z instanceof Number)) return null;
        double yaw = c.get("yaw") instanceof Number yn ? yn.doubleValue() : 0;
        double pitch = c.get("pitch") instanceof Number pn ? pn.doubleValue() : 0;
        return new Pos(((Number) x).doubleValue(), ((Number) y).doubleValue(), ((Number) z).doubleValue(),
                (float) yaw, (float) pitch);
    }

    /** Set the live main-lobby spawn and persist it under {@code core.lobby-spawns.<hubKey>}. */
    public static boolean persistSpawn(Pos pos) {
        return persistSpawn(MAIN, pos);
    }

    /** Set a lobby's live spawn and persist it under {@code core.lobby-spawns.<spawnKey(family)>}. */
    public static boolean persistSpawn(String family, Pos pos) {
        if (pos == null) return false;
        String fam = familyKey(family);
        setSpawn(fam, pos);
        Path file = configPath();
        String key = spawnKey(fam);
        Map<String, Object> root = readConfig(file);
        Map<String, Object> core = child(root, "core");
        Map<String, Object> spawns = child(core, "lobby-spawns");
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("x", round2(pos.x()));
        entry.put("y", round2(pos.y()));
        entry.put("z", round2(pos.z()));
        entry.put("yaw", Math.round(pos.yaw()));
        entry.put("pitch", 0);
        spawns.put(key, entry);
        return writeConfig(file, root);
    }

    /** The stable hub key a player's current lobby is stored under. */
    public static String configuredHubKey(Player p) {
        return spawnKey(familyOf(p));
    }

    private static double round2(double v) { return Math.round(v * 100) / 100.0; }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> parent, String key) {
        Object cur = parent.get(key);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (cur instanceof Map<?, ?> m)
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        parent.put(key, out);
        return out;
    }

    static Map<String, Object> readConfig(Path file) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        try {
            if (file == null || !Files.isRegularFile(file)) return out;
            Object root = new Yaml().load(Files.readString(file, StandardCharsets.UTF_8));
            if (root instanceof Map<?, ?> m)
                for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        } catch (Throwable ignored) { }
        return out;
    }

    private static boolean writeConfig(Path file, Map<String, Object> root) {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            DumperOptions opts = new DumperOptions();
            opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            opts.setIndent(2);
            opts.setPrettyFlow(true);
            opts.setAllowUnicode(true);
            opts.setWidth(4096);
            Files.writeString(file, new Yaml(opts).dump(root), StandardCharsets.UTF_8);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isBot(Player p) {
        return p == null || p.getPlayerConnection() instanceof FakeConnection;
    }

    /** True when the player is standing in any lobby instance and not in a running game. */
    public static boolean isInLobby(Player p) {
        return p != null && isLobbyInstance(p.getInstance())
                && (games == null || games.gameAt(p.getInstance()) == null);
    }

    /** Send a player to their picked hub / most recent lobby family, else the main lobby. */
    public static void send(Player p) { sendInternal(p, null); }

    /** Send a player to a family's lobby (honouring their picked hub), leaving any running game first. */
    public static void send(Player p, String family) { sendInternal(p, family); }

    /** The family key a player is routed to when no explicit family is named. */
    public static String loginFamily(Player p) {
        if (p == null) return MAIN;
        String fam = Profiles.mostRecentLobbyFamily(p);
        if (fam == null || fam.isBlank()) return MAIN;
        return familyKey(fam);
    }

    private static void sendInternal(Player p, String family) {
        if (p == null) return;
        String key;
        String choice = null;
        if (family == null || family.isBlank() || family.equalsIgnoreCase("auto")) {
            key = loginFamily(p);
            if (!MAIN.equals(key)) choice = Profiles.lobbyChoice(p, key);
        } else {
            key = family.equalsIgnoreCase("main") ? MAIN : familyKey(family);
            choice = MAIN.equals(key) ? null : Profiles.lobbyChoice(p, key);
        }
        InstanceContainer target = null;
        Pos at = null;
        if (choice != null && !choice.isBlank() && !choice.equalsIgnoreCase(spawnKey(key))) {
            String loc = choiceInstance(key, choice);
            if (loc != null) {
                String ck = choiceKey(key, choice);
                target = CHOICE_INSTANCES.get(ck);
                at = CHOICE_SPAWNS.get(ck);
            }
        }
        if (target == null) {
            target = instanceFor(key);
            at = spawnFor(key);
        }
        if (target == null) return;
        if (!key.equals(MAIN) && target == instanceFor(key) && INSTANCES.get(key) == null) {
            key = MAIN;
            target = instanceFor(MAIN);
            at = spawnFor(MAIN);
            choice = null;
        }
        if (at == null) return;
        leaveGame(p);
        fresh(p);
        p.setGameMode(GameMode.ADVENTURE);
        if (p.getInstance() == target) p.teleport(at);
        else p.setInstance(target, at);
        if (choice == null) ACTIVE_CHOICE.remove(p.getUuid());
        else ACTIVE_CHOICE.put(p.getUuid(), choice);
        LobbyWorldSettings.apply(target);
        enter(p, key);
    }

    private static String choiceKey(String family, String world) {
        return family.toUpperCase(java.util.Locale.ROOT) + "|" + world.toLowerCase(java.util.Locale.ROOT);
    }

    /** Materialise a player-picked hub from its slime capture; null when it cannot be loaded. */
    private static String choiceInstance(String family, String world) {
        String key = choiceKey(family, world);
        if (CHOICE_INSTANCES.containsKey(key)) return key;
        MapCatalog cat = catalog != null ? catalog : MapSelectorMenu.catalog();
        if (cat == null) return null;
        MapInfo info = cat.byName(family, world);
        if (info == null) info = cat.resolveAny(world);
        if (info == null) return null;
        java.nio.file.Path slimeRoot = games == null ? null : games.slimeRoot();
        if (slimeRoot == null) return null;
        java.nio.file.Path file = SlimeWorldBuilder.slimeFile(slimeRoot, info.family(), info.name());
        if (file == null) {
            java.nio.file.Path flat = slimeRoot.resolve(info.name() + ".swofty");
            if (Files.isRegularFile(flat)) file = flat;
        }
        if (file == null) return null;
        Pos fallback = spawnFor(family);
        Pos at = pointPos(info, "spawn");
        if (at == null) at = pointPos(info, "waiting.lobby");
        if (at == null) at = fallback;
        if (at == null) return null;
        try {
            InstanceContainer inst = MinecraftServer.getInstanceManager().createInstanceContainer();
            java.util.List<SlimeReader.Section> sections = SlimeReader.read(file);
            int cx = Math.floorDiv((int) Math.floor(at.x()), 16);
            int cz = Math.floorDiv((int) Math.floor(at.z()), 16);
            SlimeWorldBuilder.Stats st = SlimeWorldBuilder.placeWithin(inst, sections, cx, cz, 3);
            if (st.blocks() <= 0) return null;
            try {
                inst.setTime(6000);
                inst.setWeather(Weather.CLEAR);
            } catch (Throwable ignored) { }
            CHOICE_INSTANCES.put(key, inst);
            CHOICE_SPAWNS.put(key, at);
            CHOICE_FAMILY.put(inst, familyKey(family));
            return key;
        } catch (Throwable t) {
            System.out.println("[lobby] picked hub " + world + " load failed: " + t);
            return null;
        }
    }

    private static Pos pointPos(MapInfo info, String name) {
        double[] pt = info == null ? null : info.point(name);
        if (pt == null) return null;
        return new Pos(pt[0], pt[1], pt[2], (float) pt[3], 0f);
    }

    /** Resolve a configured world name in /setspawn [yaw] [world] to a lobby family key. */
    public static String familyForWorldName(String world) {
        if (world == null || world.isBlank()) return null;
        String w = world.trim().toLowerCase(java.util.Locale.ROOT);
        for (String fam : new String[]{MAIN, BEDWARS, SKYWARS, DUELS, PRACTICE}) {
            if (w.equals(spawnKey(fam).toLowerCase(java.util.Locale.ROOT))) return fam;
        }
        if (w.contains("bedwars") || w.contains("bw_lobby")) return BEDWARS;
        if (w.contains("skywars") || w.contains("sw_lobby")) return SKYWARS;
        if (w.contains("duels") || w.contains("duel_lobby")) return DUELS;
        if (w.contains("practice")) return PRACTICE;
        if (w.contains("main") || w.contains("lobby_main") || w.equals("hub")) return MAIN;
        MapCatalog cat = catalog != null ? catalog : MapSelectorMenu.catalog();
        if (cat != null) {
            for (String fam : new String[]{BEDWARS, SKYWARS, DUELS, MAIN}) {
                if (cat.byName(fam, world) != null || cat.byName(fam.toLowerCase(java.util.Locale.ROOT), world) != null)
                    return fam;
            }
        }
        return null;
    }

    /** Whether a lobby pick can be materialised from the slime store (no load performed). */
    public static boolean choiceMaterialisable(String family, String world) {
        if (world == null || world.isBlank()) return false;
        String key = familyKey(family);
        if (world.equalsIgnoreCase(spawnKey(key))) return true;
        String ck = choiceKey(key, world);
        if (CHOICE_INSTANCES.containsKey(ck)) return true;
        MapCatalog cat = catalog != null ? catalog : MapSelectorMenu.catalog();
        java.nio.file.Path slimeRoot = games == null ? null : games.slimeRoot();
        if (cat == null || slimeRoot == null) return false;
        MapInfo info = cat.byName(key, world);
        if (info == null) info = cat.resolveAny(world);
        if (info == null) return false;
        if (SlimeWorldBuilder.slimeFile(slimeRoot, info.family(), info.name()) != null) return true;
        return Files.isRegularFile(slimeRoot.resolve(info.name() + ".swofty"))
                || Files.isRegularFile(slimeRoot.resolve(world + ".swofty"));
    }

    /** Pick resolution for admin probes: chosen world when usable, else the family default hub name. */
    public static String probeResolvedName(Player p, String family) {
        String key = familyKey(family);
        String choice = p == null ? null : Profiles.lobbyChoice(p, key);
        if (choice == null || choice.isBlank()) return spawnKey(key);
        if (choiceMaterialisable(key, choice)) return choice;
        return spawnKey(key);
    }

    /** The picked hub world name currently routed for a player, or null for the family default. */
    public static String activeChoice(Player p) {
        return p == null ? null : ACTIVE_CHOICE.get(p.getUuid());
    }

    /** The world name a player's pick for a family resolves to (choice when usable, else default hub name). */
    public static String resolvedLobbyName(Player p, String family) {
        String key = familyKey(family);
        String choice = p == null ? null : Profiles.lobbyChoice(p, key);
        if (choice != null && !choice.isBlank()) {
            String ck = choiceInstance(key, choice);
            if (ck != null) return choice;
        }
        return spawnKey(key);
    }

    /** Alias matching the Bukkit LobbyManager.connectFamily routing. */
    public static void connectFamily(Player p, String family) { send(p, family); }

    /** Put the lobby hotbar on a player and show them the lobby board. */
    public static void enter(Player p) {
        enter(p, p == null ? MAIN : familyOf(p));
    }

    public static void enter(Player p, String family) {
        String key = familyKey(family);
        LobbyItems.give(p, key);
        LobbySidebar.show(p, key);
        try {
            Profiles.Profile pr = Profiles.get(p);
            p.setLevel(pr.networkLevel);
            p.setExp((float) Math.max(0, Math.min(0.999, pr.levelProgress)));
            if (!isBot(p)) {
                LobbyNametag.apply(p, pr);
                LobbyVisibility.sync(p);
                broadcastJoin(p);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * Called when a player starts a game: the game they are in loses them, and the lobby board and hotbar give way to
     * the new game's own.
     */
    public static void enterGame(Player p) {
        leaveGame(p);
        LobbySidebar.hide(p);
        Cosmetics.leaveLobby(p);
        fresh(p);
    }

    /** The game a player stands in, playing or watching; null in a lobby. */
    public static LatticeGame gameOf(Player p) {
        Object g = games != null && p != null && p.getInstance() != null ? games.gameAt(p.getInstance()) : null;
        return g instanceof LatticeGame game ? game : null;
    }

    private static void leaveGame(Player p) {
        LatticeGame game = gameOf(p);
        if (game != null) game.leave(p.getUuid());
    }

    /** Nothing of the last game stays on a player: health, fire, effects, flight, looks, who may see them, items. */
    public static void fresh(Player p) {
        p.stopSpectating();
        p.closeInventory();
        p.getInventory().setCursorItem(net.minestom.server.item.ItemStack.AIR);
        p.getInventory().clear();
        p.clearEffects();
        p.setFireTicks(0);
        p.setAdditionalHearts(0f);
        if (!p.isDead()) p.setHealth(20f);
        p.setFood(20);
        p.setFoodSaturation(5f);
        p.setInvisible(false);
        p.setInvulnerable(false);
        p.setFlying(false);
        p.setAllowFlying(false);
        p.setVelocity(net.minestom.server.coordinate.Vec.ZERO);
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
        p.updateViewableRule(viewer -> true);
        p.updateViewerRule();
    }

    /** Puts a player into a game's world to watch it. Only others who watch see them. */
    public static void watch(Player p, Instance world, Pos at) {
        LatticeGame from = gameOf(p);
        if (from != null && (from.instance() != world || !from.isGhost(p))) from.leave(p.getUuid());
        LobbySidebar.hide(p);
        Cosmetics.leaveLobby(p);
        fresh(p);
        p.setGameMode(GameMode.SPECTATOR);
        p.setInvisible(true);
        p.updateViewableRule(viewer -> viewer.getGameMode() == GameMode.SPECTATOR);
        if (p.getInstance() == world) p.teleport(at);
        else p.setInstance(world, at);
    }

    public static void hideSidebar(Player p) { LobbySidebar.hide(p); }

    private static void tickLobby() {
        if (lobby == null) return;
        int online = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            String fam = familyOf(p.getInstance());
            boolean in = fam != null && (games == null || games.gameAt(p.getInstance()) == null);
            if (in) {
                if (!isBot(p)) {
                    online++;
                    if (LobbyItems.missing(p)) LobbyItems.give(p, fam);
                    if (LobbyVisibility.isHidden(p.getUuid())) LobbyVisibility.apply(p);
                    if (p.getFood() != 20) p.setFood(20);
                    LobbySidebar.show(p, fam);
                }
            } else {
                LobbySidebar.hide(p);
            }
        }
        LobbySidebar.update(online);
    }

    private static void tickVoidGuard() {
        if (lobby == null || spawn == null) return;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (!isInLobby(p) || isBot(p)) continue;
            String fam = familyOf(p.getInstance());
            Pos s = spawnFor(fam);
            if (s == null) s = spawn;
            double floor = Math.max(1, s.y() - 25);
            GameMode mode = p.getGameMode();
            if (mode == GameMode.SPECTATOR || mode == GameMode.CREATIVE) continue;
            if (p.getPosition().y() > floor) continue;
            double from = p.getPosition().y();
            p.teleport(s);
            io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
            p.setVelocity(net.minestom.server.coordinate.Vec.ZERO);
            System.out.println("[void] " + p.getUsername() + " fell out of the lobby from y="
                    + Math.round(from) + ", returned to the hub spawn");
        }
    }

    /** MVP+/MVP++ join line in the lobby the player is in (main's LobbyManager.joinMessage). */
    public static void broadcastJoin(Player p) {
        if (p == null || !isInLobby(p) || isBot(p)) return;
        Profiles.Profile d = Profiles.get(p);
        String msg;
        if (d.rank == Rank.MVP_PLUS_PLUS) {
            msg = " \u00a7b>\u00a7c>\u00a7a>\u00a7r " + d.prefix() + p.getUsername()
                    + "\u00a76 joined the lobby! \u00a7a<\u00a7c<\u00a7b<";
        } else if (d.rank == Rank.MVP_PLUS) {
            msg = d.prefix() + p.getUsername() + "\u00a76 joined the lobby!";
        } else {
            return;
        }
        for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (isInLobby(o) && !isBot(o) && o.getInstance() == p.getInstance()) o.sendMessage(Component.text(msg));
    }
}
