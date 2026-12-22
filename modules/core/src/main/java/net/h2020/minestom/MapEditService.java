package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.event.Event;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.inventory.InventoryPreClickEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockInteractEvent;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerStartDiggingEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.timer.TaskSchedule;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * In-game map editor, the BedWars1058 ArenaSetup equivalent ported from main's {@code MapEditService}.
 *
 * <p>Stand in a private copy of the map, open the setup book and move any point - spawns, beds, generators, shop and
 * upgrade NPCs, the waiting lobby, spectator spawn, mid, build limit and the team base boxes - by clicking the block
 * with the wand. Every write goes straight into that map's map.yml, so the map is fixed without regenerating or
 * re-importing it. On a generated hub (no map.yml) the two hub points - spawn and NPC pads - are written through the
 * lobby service and NPC manager instead.
 *
 * <p>The editor moves points only: blocks placed in the instance world are a copy and are not saved to the map.
 */
public final class MapEditService {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final String TITLE = "\u00a78Map Editor: ";
    private static final String[] TEAM_COLORS = {"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"};
    private static final Material[] TEAM_WOOL = {Material.RED_WOOL, Material.BLUE_WOOL, Material.LIME_WOOL,
            Material.YELLOW_WOOL, Material.LIGHT_BLUE_WOOL, Material.WHITE_WOOL, Material.PINK_WOOL, Material.GRAY_WOOL};

    private static volatile MapEditService instance;
    private static volatile HubHooks hubHooks;

    public static MapEditService instance() { return instance; }

    public static void installHubHooks(HubHooks h) { hubHooks = h; }
    private static HubHooks hooks() { return hubHooks; }

    // ------------------------------------------------------------------ hub hooks

    public static final class HubHooks {
        public final HubSpawn spawn;
        public final HubNpcs npcs;
        public HubHooks(HubSpawn spawn, HubNpcs npcs) { this.spawn = spawn; this.npcs = npcs; }
    }

    public interface HubSpawn {
        Pos spawn(InstanceContainer w);
        void setSpawn(InstanceContainer w, Pos at);
        InstanceContainer mainLobby();
        InstanceContainer familyLobby(String family);
        String familyOf(InstanceContainer w);
        boolean isMainLobby(InstanceContainer w);
    }

    public interface HubNpcs {
        Map<String, Pos> positions(InstanceContainer w);
        boolean move(String id, Pos at, InstanceContainer w);
        List<String> ids();
    }

    // ------------------------------------------------------------------ session

    public static final class Session {
        final UUID player;
        final String map;
        final Path dir;
        final InstanceContainer instance;
        final boolean privateWorld;
        String team = "red";
        int page = 0;
        String armed;
        boolean armedBed;
        int armedIndex = -1;
        List<String> queue = new ArrayList<String>();
        String queueTeam;
        boolean arenaWizard;
        List<String> arenaTeams = new ArrayList<String>();
        int arenaTeamIdx;
        int arenaStep;
        List<String> arenaTail = new ArrayList<String>();
        boolean awaitHeights;
        boolean holograms = true;
        BlockVec pickFrom;
        String pickKey;

        Session(UUID player, String map, Path dir, InstanceContainer instance, boolean privateWorld) {
            this.player = player;
            this.map = map;
            this.dir = dir;
            this.instance = instance;
            this.privateWorld = privateWorld;
        }

        public String map() { return map; }
        public Path dir() { return dir; }
        public InstanceContainer instance() { return instance; }
        public boolean isHub() { return dir == null; }
        public String team() { return team; }
        public String armed() { return armed; }
        public int armedIndex() { return armedIndex; }
        public List<String> queue() { return queue; }
    }

    private final MapCatalog catalog;
    private final Games games;
    private final Path slimeRoot;
    private final Map<UUID, Session> sessions = new LinkedHashMap<UUID, Session>();
    private final Map<Inventory, Map<Integer, String>> menuActions = new LinkedHashMap<Inventory, Map<Integer, String>>();
    private final Map<Inventory, UUID> menuOwners = new LinkedHashMap<Inventory, UUID>();

    public MapEditService(MapCatalog catalog, Games games, Path slimeRoot) {
        this.catalog = catalog;
        this.games = games;
        this.slimeRoot = slimeRoot;
        instance = this;
    }

    public MapCatalog catalog() { return catalog; }
    public Games games() { return games; }

    public boolean inSession(Player p) { return p != null && sessions.containsKey(p.getUuid()); }

    /** True while anybody is editing this map: setup commands must not write under an open editor. */
    public boolean inSession(String map) {
        if (map == null) return false;
        for (Session s : sessions.values()) if (map.equalsIgnoreCase(s.map)) return true;
        return false;
    }

    public Session session(Player p) { return p == null ? null : sessions.get(p.getUuid()); }
    public int sessionCount() { return sessions.size(); }

    // ------------------------------------------------------------------ open / close

    /** Enter the editor: a private copy of the map, creative flight, the setup book and the wand. */
    public String open(Player p, String mapName) {
        MapInfo t = catalog.resolveAny(mapName);
        if (t == null && isGeneratedHub(mapName)) return openGeneratedHub(p, mapName);
        if (t == null) return "No map " + mapName;
        Path dir = catalog.folderOf(t);
        if (dir == null || !Files.isRegularFile(dir.resolve(MapEditor.MAP_YML))) return "No map " + mapName;
        if (sessions.containsKey(p.getUuid())) close(sessions.get(p.getUuid()), true);

        InstanceContainer w = MinecraftServer.getInstanceManager().createInstanceContainer();
        try {
            new Arena(t, w, slimeRoot);
        } catch (Throwable e) {
            return "Could not open a copy of " + t.name() + ": " + e.getMessage();
        }
        Session s = new Session(p.getUuid(), t.name(), dir, w, true);
        sessions.put(p.getUuid(), s);

        double[] at = t.point("waiting.lobby");
        if (at == null) at = t.point("mid");
        Pos spawn = at == null ? new Pos(0.5, 96, 0.5, 0f, 0f)
                : new Pos(at[0], at[1], at[2], (float) at[3], 0f);
        p.setInstance(w, spawn).join();
        enterEditor(p, false, t.name());
        p.sendMessage(Component.text("\u00a7bEditing \u00a7f" + t.name()
                + "\u00a7b. Right-click the book for the menu, arm a point, then left-click the block with the wand."));
        return null;
    }

    /** A hub this server builds rather than loads from maps/: the named main lobby, or a family hub. */
    public boolean isGeneratedHub(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("main") || n.equals("hub") || n.contains("lobby");
    }

    private String openGeneratedHub(Player p, String mapName) {
        InstanceContainer w = lobbyWorldFor(mapName);
        if (w == null) return "No hub " + mapName + " is standing";
        if (sessions.containsKey(p.getUuid())) close(sessions.get(p.getUuid()), true);
        Session s = new Session(p.getUuid(), mapName, null, w, false);
        sessions.put(p.getUuid(), s);
        Pos at = hubSpawn(w);
        if (at != null) p.setInstance(w, at).join();
        enterEditor(p, true, mapName);
        p.sendMessage(Component.text("\u00a7bEditing hub \u00a7f" + mapName
                + "\u00a7b. Left-click a block with the wand to place the armed point."));
        return null;
    }

    private void enterEditor(Player p, boolean hub, String mapName) {
        p.setGameMode(GameMode.CREATIVE);
        p.setAllowFlying(true);
        p.setFlying(true);
        p.getInventory().clear();
        String editorName = hub ? "\u00a7bLobby Editor" : "\u00a7bMap Editor";
        String mapLabel = hub ? "Hub: " : "Map: ";
        p.getInventory().setItemStack(0, item(Material.BOOK, editorName,
                "\u00a77Right-click: open the setup menu",
                "\u00a77" + mapLabel + "\u00a7f" + mapName));
        p.getInventory().setItemStack(1, item(Material.BLAZE_ROD, "\u00a7eSetup Wand",
                "\u00a77Left-click a block: set the armed point there",
                "\u00a77Right-click: open the setup menu"));
        p.getInventory().setItemStack(7, item(Material.PAPER, "\u00a7aSave and leave",
                "\u00a77Every change is already saved.",
                "\u00a77Right-click to return to the lobby."));
        p.getInventory().setItemStack(8, item(Material.COMPASS, "\u00a7cExit editor",
                "\u00a77Right-click to leave; nothing is lost."));
    }

    private InstanceContainer lobbyWorldFor(String mapName) {
        HubHooks hk = hooks();
        String n = mapName == null ? "" : mapName.toLowerCase(Locale.ROOT);
        String fam;
        if (n.contains("bedwars")) fam = Lobby.BEDWARS;
        else if (n.contains("skywars")) fam = Lobby.SKYWARS;
        else if (n.contains("duels")) fam = Lobby.DUELS;
        else fam = Lobby.MAIN;
        if (hk != null) {
            if (Lobby.MAIN.equals(fam)) return hk.spawn.mainLobby() != null ? hk.spawn.mainLobby() : hk.spawn.familyLobby(fam);
            InstanceContainer f = hk.spawn.familyLobby(fam);
            if (f != null) return f;
        }
        return Lobby.MAIN.equals(fam) ? Lobby.instance() : Lobby.instanceFor(fam);
    }

    private Pos hubSpawn(InstanceContainer w) {
        HubHooks hk = hooks();
        if (hk != null && hk.spawn != null) {
            Pos p = hk.spawn.spawn(w);
            if (p != null) return p;
        }
        String fam = Lobby.familyOf(w);
        return fam == null ? Lobby.spawn() : Lobby.spawnFor(fam);
    }

    /** Leave the editor by player (public entry point for commands and tests). */
    public boolean leave(Player p) {
        Session s = sessions.get(p.getUuid());
        if (s == null) return false;
        close(s, true);
        return true;
    }

    /** Leave the editor and drop the private world. */
    public void close(Session s, boolean teleportOut) {
        if (s == null) return;
        s.queue.clear();
        s.queueTeam = null;
        sessions.remove(s.player);
        menuActions.entrySet().removeIf(e -> menuOwners.getOrDefault(e.getKey(), null) != null
                && menuOwners.getOrDefault(e.getKey(), null).equals(s.player));
        menuOwners.entrySet().removeIf(e -> s.player.equals(e.getValue()));
        Player p = online(s.player);
        if (p != null) {
            p.getInventory().clear();
            p.setFlying(false);
            p.setAllowFlying(false);
            p.setGameMode(GameMode.SURVIVAL);
            if (teleportOut) {
                Lobby.send(p);
                // main leaves the editor in survival, after the lobby send (which applies adventure + hotbar)
                p.setGameMode(GameMode.SURVIVAL);
            }
            p.sendMessage(Component.text("\u00a77Left the editor for " + s.map + "."));
        }
        if (s.privateWorld && s.instance != null) {
            try { MinecraftServer.getInstanceManager().unregisterInstance(s.instance); } catch (Throwable ignored) { }
        }
    }

    private static Player online(UUID id) {
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUuid().equals(id)) return p;
        return null;
    }

    // ------------------------------------------------------------------ menu

    private boolean isLobbyEditor(Session s) {
        if (s.dir == null) return true;
        MapInfo t = catalog.resolveAny(s.map);
        if (t != null && t.tags() != null && t.tags().contains("lobby")) return true;
        String n = s.map == null ? "" : s.map.toLowerCase(Locale.ROOT);
        return n.contains(" lobby") || n.startsWith("lobby");
    }

    /** Build the editor menu for a player; opening the book again is the escape hatch from a wizard. */
    public Inventory menu(Player p, Session s, int page, String team) {
        s.queue.clear();
        s.queueTeam = null;
        return buildMenu(s, p.getUuid(), page, team);
    }

    public Inventory buildMenu(Session s, UUID owner, int page, String team) {
        boolean teamChanged = team != null && !team.equals(s.team);
        if (teamChanged) { s.queue.clear(); s.queueTeam = null; }
        s.page = page;
        if (team != null) s.team = team;
        MapInfo t = catalog.resolveAny(s.map);
        Inventory inv = new Inventory(InventoryType.CHEST_3_ROW, LEGACY.deserialize(TITLE + s.map));
        Map<Integer, String> act = new LinkedHashMap<Integer, String>();
        menuActions.put(inv, act);
        menuOwners.put(inv, owner);

        if (page == 0 && s.dir == null) {
            inv.setItemStack(11, item(Material.BEACON, "\u00a76\u00a7lLobby setup",
                    "\u00a77Spawn and every NPC pad in this hub."));
            act.put(11, "page:20");
            inv.setItemStack(13, item(Material.COMPASS, "\u00a7fWalk every pad",
                    "\u00a77Asks for the spawn, then each NPC."));
            act.put(13, "fastlobby");
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
            return inv;
        }
        if (page == 0 && isLobbyEditor(s)) {
            inv.setItemStack(11, item(Material.BEACON, "\u00a76\u00a7lLobby setup",
                    "\u00a77Spawn and every NPC pad in this hub.",
                    "\u00a77Click, then left-click a block with the wand."));
            act.put(11, "page:20");
            inv.setItemStack(13, item(Material.BEACON, "\u00a76\u00a7lArena setup",
                    "\u00a77Walks every NPC pad, then the spawn."));
            act.put(13, "fastlobby");
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
            return inv;
        }
        if (page == 0) {
            String fam = familyOf(s);
            if (fam.equals("DUELS")) {
                inv.setItemStack(10, item(Material.IRON_SWORD, "\u00a7fSpawn pads",
                        "\u00a77The two pads a duel starts on.",
                        "\u00a77DuelsMap derives mid and spectator",
                        "\u00a77from these."));
                act.put(10, "page:12");
            } else if (fam.equals("SKYWARS")) {
                inv.setItemStack(10, item(Material.FEATHER, "\u00a7fIslands",
                        "\u00a77Cages and chests per island.",
                        "\u00a77SkyWars refuses a map with no cage."));
                act.put(10, "page:13");
            } else {
                inv.setItemStack(10, item(Material.WHITE_WOOL, "\u00a7fTeams",
                        "\u00a77Spawn, bed, generator, shop and upgrades",
                        "\u00a77for each of the eight teams."));
                act.put(10, "page:1");
            }
            inv.setItemStack(12, item(Material.DIAMOND, "\u00a7bGenerators",
                    "\u00a77Diamond and emerald generators."));
            act.put(12, "page:9");
            inv.setItemStack(14, item(Material.BEACON, "\u00a76Lobby, spectator and mid",
                    "\u00a77Waiting lobby, spectator spawn, mid point."));
            act.put(14, "page:10");
            inv.setItemStack(16, item(Material.BARRIER, "\u00a7eBuild limit and bounds",
                    "\u00a77Build height and the play box."));
            act.put(16, "page:11");
            inv.setItemStack(20, item(Material.BEACON, "\u00a76\u00a7lArena setup",
                    "\u00a77Walks every team, then the shared points",
                    "\u00a77(diamonds, emeralds, waiting lobby, mid,",
                    "\u00a77spectator), then asks for the two",
                    "\u00a77build heights.",
                    "",
                    "\u00a77Only asks for what is still missing.",
                    "\u00a7eClick to start"));
            act.put(20, "fastall");
            inv.setItemStack(22, item(Material.COMPASS, "\u00a7cLeave the editor",
                    "\u00a77Every change is already saved."));
            act.put(22, "exit");
            inv.setItemStack(24, item(Material.NAME_TAG, "\u00a7bHolograms: "
                    + (s.holograms ? "on" : "off"),
                    "\u00a77Floating labels at every point already set.",
                    "\u00a7eClick to toggle"));
            act.put(24, "holograms");
        } else if (page == 1) {
            int slot = 10;
            for (int i = 0; i < TEAM_COLORS.length; i++) {
                String color = TEAM_COLORS[i];
                inv.setItemStack(slot, item(TEAM_WOOL[i], "\u00a7f\u00a7l" + capitalise(color),
                        "\u00a77spawn \u00a7f" + coord(t, "team." + color + ".spawn", 0),
                        "\u00a77bed   \u00a7f" + coord(t, "team." + color + ".bed", 0),
                        "\u00a77gen   \u00a7f" + coord(t, "team." + color + ".generator", 0),
                        "",
                        "\u00a7eClick to edit this team"));
                act.put(slot, "team:" + color);
                slot += i == 3 ? 2 : 1;
            }
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        } else if (page == 2) {
            String c = s.team;
            inv.setItemStack(4, item(woolOf(c), "\u00a7f\u00a7l" + capitalise(c) + " team",
                    "\u00a77Click a point, then left-click the block with the wand."));
            point(inv, act, 10, Material.COMPASS, "Spawn", "team." + c + ".spawn", t, false);
            point(inv, act, 11, Material.RED_BED, "Bed (click the bed block)", "team." + c + ".bed", t, true);
            point(inv, act, 12, Material.FURNACE, "Iron and gold generator", "team." + c + ".generator", t, false);
            point(inv, act, 13, Material.EMERALD, "Shop NPC / villager", "team." + c + ".shop", t, false);
            point(inv, act, 14, Material.DIAMOND, "Upgrades NPC / villager", "team." + c + ".upgrades", t, false);
            point(inv, act, 15, Material.GOLD_BLOCK, "Base corner 1", "team." + c + ".base", t, false);
            point(inv, act, 16, Material.GOLD_BLOCK, "Base corner 2", "team." + c + ".base", t, true);
            inv.setItemStack(20, item(Material.NETHER_STAR, "\u00a7eFast setup",
                    "\u00a77Walk spawn, bed, shop, upgrades, generator,",
                    "\u00a77then the base box is derived automatically.",
                    "\u00a7eClick to start the wizard"));
            act.put(20, "fastsetup");
            inv.setItemStack(22, item(Material.ARROW, "\u00a77Back"));
            act.put(22, "page:1");
            inv.setItemStack(26, item(Material.COMPASS, "\u00a7cLeave the editor"));
            act.put(26, "exit");
        } else if (page == 9) {
            List<double[]> dia = t == null ? List.of() : t.pointsOf("gen.diamond");
            List<double[]> em = t == null ? List.of() : t.pointsOf("gen.emerald");
            inv.setItemStack(4, item(Material.DIAMOND, "\u00a7bDiamond generators",
                    "\u00a77Click one to arm it, shift-click to delete it."));
            int slot = 9;
            for (int i = 0; i < dia.size() && slot < 17; i++, slot++) {
                inv.setItemStack(slot, item(Material.DIAMOND, "\u00a7bDiamond " + (i + 1),
                        "\u00a77" + at(dia.get(i)),
                        "\u00a7eClick: arm", "\u00a74Shift-click: delete"));
                act.put(slot, "arm:" + i + ":gen.diamond");
            }
            inv.setItemStack(18, item(Material.EMERALD, "\u00a7aEmerald generators",
                    "\u00a77Click one to arm it, shift-click to delete it."));
            slot = 19;
            for (int i = 0; i < em.size() && slot < 26; i++, slot++) {
                inv.setItemStack(slot, item(Material.EMERALD, "\u00a7aEmerald " + (i + 1),
                        "\u00a77" + at(em.get(i)),
                        "\u00a7eClick: arm", "\u00a74Shift-click: delete"));
                act.put(slot, "arm:" + i + ":gen.emerald");
            }
            inv.setItemStack(0, item(Material.DIAMOND, "\u00a7bAdd diamond generator",
                    "\u00a77Arms a new one: left-click the block with the wand."));
            act.put(0, "new:gen.diamond");
            inv.setItemStack(1, item(Material.EMERALD, "\u00a7aAdd emerald generator",
                    "\u00a77Arms a new one: left-click the block with the wand."));
            act.put(1, "new:gen.emerald");
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        } else if (page == 10) {
            point(inv, act, 10, Material.BEACON, "Waiting lobby (pre-game spawn)", "waiting.lobby", t, false);
            point(inv, act, 12, Material.COMPASS, "Spectator spawn", "spectator", t, false);
            point(inv, act, 14, Material.ENDER_EYE, "Mid point", "mid", t, false);
            inv.setItemStack(16, item(Material.BEDROCK, "\u00a7eBuild limit: \u00a7f"
                    + (t == null ? "?" : t.buildLimit()),
                    "\u00a77Click to set it to your current Y."));
            act.put(16, "limit");
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        } else if (page == 11) {
            point(inv, act, 10, Material.TERRACOTTA, "Bounds corner 1", "bounds.min", t, false);
            point(inv, act, 12, Material.TERRACOTTA, "Bounds corner 2", "bounds.max", t, false);
            inv.setItemStack(14, item(Material.PAPER, "\u00a77Bounds: \u00a7f"
                    + (t == null ? "?" : at(t.boundsMin()) + " -> " + at(t.boundsMax()))));
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        } else if (page == 12) {
            point(inv, act, 10, Material.IRON_SWORD, "Spawn pad A (north end)", "duel.spawn.a", t, false);
            point(inv, act, 12, Material.IRON_SWORD, "Spawn pad B (south end)", "duel.spawn.b", t, false);
            inv.setItemStack(14, item(Material.PAPER, "\u00a77Pads: \u00a7f"
                    + coord(t, "duel.spawn.a", 0) + "\u00a77 / \u00a7f" + coord(t, "duel.spawn.b", 0),
                    "\u00a77Mid and spectator are derived, not asked for."));
            inv.setItemStack(16, item(Material.BEACON, "\u00a76\u00a7lArena setup",
                    "\u00a77Walks both pads, then mid and spectator,",
                    "\u00a77then asks for the build heights."));
            act.put(16, "fastall");
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        } else if (page == 13) {
            int islands = 0;
            if (t != null) while (!t.pointsOf("island." + islands + ".cage").isEmpty() && islands < 24) islands++;
            int want = Math.max(islands, 12);
            int slot = 9;
            for (int i = 0; i < want && slot < 26; i++) {
                boolean has = t != null && !t.pointsOf("island." + i + ".cage").isEmpty();
                inv.setItemStack(slot, item(has ? Material.CHEST : Material.GRAY_STAINED_GLASS_PANE,
                        (has ? "\u00a7f" : "\u00a78") + "Island " + (i + 1),
                        "\u00a77cage \u00a7f" + coord(t, "island." + i + ".cage", 0),
                        "\u00a7eClick to arm the cage"));
                act.put(slot, "arm:island." + i + ".cage");
                slot++;
            }
            inv.setItemStack(4, item(Material.FEATHER, "\u00a7fIsland cages",
                    "\u00a77A map with no cage cannot start a game.",
                    "\u00a77Chests are read from the world on import."));
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        } else if (page == 20) {
            if (s.dir == null) {
                Map<String, Pos> pads = hubNpcPositions(s);
                Pos sp = s.instance == null ? null : hubSpawn(s.instance);
                inv.setItemStack(10, item(Material.BEACON, "\u00a7fLobby spawn",
                        "\u00a77at \u00a7f" + hubAt(sp),
                        "\u00a7eClick to arm, then left-click a block"));
                act.put(10, "arm:spawn");
                int slot0 = 11;
                for (Map.Entry<String, Pos> e : pads.entrySet()) {
                    if (slot0 > 25) break;
                    boolean has = e.getValue() != null;
                    inv.setItemStack(slot0, item(has ? Material.EMERALD : Material.GRAY_STAINED_GLASS_PANE,
                            (has ? "\u00a7a" : "\u00a77") + e.getKey(),
                            "\u00a77at \u00a7f" + (has ? hubAt(e.getValue()) : "not set"),
                            "\u00a7eClick to arm, then left-click a block"));
                    act.put(slot0, "arm:npc." + e.getKey());
                    slot0++;
                }
                inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
                act.put(26, "page:0");
                return inv;
            }
            point(inv, act, 10, Material.BEACON, "Lobby spawn", "spawn", t, false);
            String[] npcKeys = {"bedwars", "skywars", "duels",
                    "bedwars_eight_one", "bedwars_eight_two", "bedwars_four_three", "bedwars_four_four",
                    "solo_normal", "solo_insane", "teams_normal", "teams_insane",
                    "duels_classic", "duels_sumo", "duels_boxing", "duels_nodebuff"};
            int slot = 11;
            for (String k : npcKeys) {
                if (slot > 25) break;
                String key = "npc." + k;
                boolean has = t != null && t.point(key) != null;
                inv.setItemStack(slot, item(has ? Material.EMERALD : Material.GRAY_STAINED_GLASS_PANE,
                        (has ? "\u00a7a" : "\u00a77") + k,
                        "\u00a77at \u00a7f" + coord(t, key, 0),
                        "\u00a7eClick to arm, then left-click a block"));
                act.put(slot, "arm:" + key);
                slot++;
            }
            inv.setItemStack(26, item(Material.ARROW, "\u00a77Back"));
            act.put(26, "page:0");
        }
        return inv;
    }

    private static void point(Inventory inv, Map<Integer, String> act, int slot, Material m, String label,
                              String key, MapInfo t, boolean second) {
        String now = second ? coord(t, key, 1) : coord(t, key, 0);
        inv.setItemStack(slot, item(m, "\u00a7e" + label,
                "\u00a77Now: \u00a7f" + now,
                "",
                "\u00a7fClick: arm, then left-click a block",
                "\u00a7fShift-click: set to where I stand"));
        act.put(slot, (second ? "arm2:" : "arm:") + key);
    }

    private static String coord(MapInfo t, String key, int index) {
        if (t == null) return "unset";
        List<double[]> pts = t.pointsOf(key);
        if (pts == null || pts.size() <= index) return "unset";
        return at(pts.get(index));
    }

    private static String at(double[] p) {
        if (p == null) return "unset";
        return ((int) Math.floor(p[0])) + ", " + ((int) Math.floor(p[1])) + ", " + ((int) Math.floor(p[2]));
    }

    private static String at(BlockVec b) {
        return b == null ? "?" : b.blockX() + ", " + b.blockY() + ", " + b.blockZ();
    }

    // ------------------------------------------------------------------ click handling

    /** Route an editor menu click. Returns true if the inventory was one of ours. */
    public boolean isMenu(Inventory inv) { return menuActions.containsKey(inv); }

    public void click(Player p, Inventory inv, int slot, boolean shift) {
        Map<Integer, String> act = menuActions.get(inv);
        if (act == null) return;
        UUID owner = menuOwners.get(inv);
        if (owner != null && !owner.equals(p.getUuid())) return;
        Session s = sessions.get(p.getUuid());
        if (s == null) return;
        String a = act.get(slot);
        if (a == null) return;

        if (a.equals("exit")) { p.closeInventory(); close(s, true); return; }
        if (a.equals("fastall")) { startArenaWizard(p, s); return; }
        if (a.equals("fastlobby")) {
            s.queue.clear();
            s.queue.add("spawn");
            for (String k : hubNpcPositions(s).keySet()) s.queue.add("npc." + k);
            if (s.queue.size() == 1) {
                for (String k : new String[]{"bedwars", "skywars", "duels",
                        "bedwars_eight_one", "bedwars_eight_two", "bedwars_four_three", "bedwars_four_four",
                        "solo_normal", "solo_insane", "teams_normal", "teams_insane",
                        "duels_classic", "duels_sumo", "duels_boxing", "duels_nodebuff"}) {
                    s.queue.add("npc." + k);
                }
            }
            s.queueTeam = null;
            p.closeInventory();
            p.sendMessage(Component.text("\u00a76Lobby setup: \u00a7f" + s.queue.size()
                    + " points queued. Left-click a block for each; right-click the wand to skip one."));
            return;
        }
        if (a.equals("fastsetup")) {
            String c = s.team;
            s.queue.clear();
            s.queue.add("team." + c + ".spawn");
            s.queue.add("team." + c + ".bed");
            s.queue.add("team." + c + ".shop");
            s.queue.add("team." + c + ".upgrades");
            s.queue.add("team." + c + ".generator");
            s.queueTeam = c;
            s.armed = null;
            s.armedBed = false;
            s.armedIndex = -1;
            p.closeInventory();
            p.sendMessage(Component.text("\u00a7bFast setup for " + capitalise(c)
                    + ": left-click the SPAWN block with the wand (1/5)"));
            return;
        }
        if (a.equals("holograms")) {
            s.holograms = !s.holograms;
            p.openInventory(buildMenu(s, p.getUuid(), s.page, null));
            return;
        }
        if (a.startsWith("page:")) {
            p.openInventory(buildMenu(s, p.getUuid(), parseInt(a.substring(5), 0), null));
            return;
        }
        if (a.startsWith("team:")) {
            p.openInventory(buildMenu(s, p.getUuid(), 2, a.substring(5)));
            return;
        }
        if (a.equals("limit")) {
            int y = (int) Math.floor(p.getPosition().y());
            write(s, "build-limit", String.valueOf(y));
            p.sendMessage(Component.text("\u00a7aBuild limit set to y=" + y + "."));
            p.openInventory(buildMenu(s, p.getUuid(), 10, null));
            return;
        }
        if (a.startsWith("new:")) {
            String key = a.substring(4);
            s.armed = key;
            s.armedBed = false;
            s.armedIndex = -2;
            p.closeInventory();
            p.sendMessage(Component.text("\u00a7eArmed a new " + key + " - left-click the block with the wand."));
            return;
        }
        if (a.startsWith("arm:") || a.startsWith("arm2:")) {
            boolean second = a.startsWith("arm2:");
            String key = a.substring(second ? 5 : 4);
            if (key.contains(":gen.") && shift) {
                int idx = parseInt(key.substring(0, key.indexOf(':')), 0);
                String gen = key.substring(key.indexOf(':') + 1);
                MapEditor.removePoint(s.dir, gen, idx);
                catalog.reload();
                p.sendMessage(Component.text("\u00a7aRemoved " + gen + " " + (idx + 1) + "."));
                p.openInventory(buildMenu(s, p.getUuid(), 9, null));
                return;
            }
            if (key.contains(":gen.")) {
                int idx = parseInt(key.substring(0, key.indexOf(':')), 0);
                String gen = key.substring(key.indexOf(':') + 1);
                s.armed = gen;
                s.armedBed = false;
                s.armedIndex = idx;
            } else {
                s.armed = key;
                s.armedBed = second || key.endsWith(".bed");
                s.armedIndex = -1;
            }
            if (shift) {
                MapEditor.Point at = picker(p);
                boolean ok = write(s, s.armed, s.armedBed, at, null, null);
                p.sendMessage(Component.text(ok
                        ? "\u00a7aSet " + s.armed + " to " + (int) Math.floor(at.x()) + ","
                        + (int) Math.floor(at.y()) + "," + (int) Math.floor(at.z()) + "."
                        : "\u00a7cCould not write map.yml."));
                s.armed = null;
                p.closeInventory();
                return;
            }
            p.closeInventory();
            p.sendMessage(Component.text("\u00a7eArmed \u00a7f" + s.armed
                    + "\u00a7e - left-click the block with the wand (or shift-click the item to use where you stand)."));
        }
    }

    // ------------------------------------------------------------------ events

    public void install(GlobalEventHandler events) {
        EventNode<Event> node = EventNode.all("lattice:mapeditor").setPriority(-100);
        events.addChild(node);
        node.addListener(PlayerUseItemEvent.class, this::onUseItem);
        node.addListener(PlayerBlockInteractEvent.class, this::onBlockInteract);
        node.addListener(PlayerStartDiggingEvent.class, this::onStartDigging);
        node.addListener(PlayerBlockBreakEvent.class, this::onBlockBreak);
        node.addListener(InventoryPreClickEvent.class, this::onInventoryPreClick);
        node.addListener(PlayerChatEvent.class, this::onChat);
        node.addListener(PlayerDisconnectEvent.class, event -> {
            Session s = sessions.get(event.getPlayer().getUuid());
            if (s != null) close(s, false);
        });
    }

    private static boolean editorItem(ItemStack stack) {
        if (stack == null || stack.isAir()) return false;
        Material m = stack.material();
        return m == Material.BOOK || m == Material.BLAZE_ROD || m == Material.PAPER || m == Material.COMPASS;
    }

    private void onUseItem(PlayerUseItemEvent event) {
        Player p = event.getPlayer();
        Session s = sessions.get(p.getUuid());
        if (s == null || p.getInstance() != s.instance) return;
        ItemStack hand = event.getItemStack();
        if (!editorItem(hand)) return;
        event.setCancelled(true);
        useEditorItem(p, s, hand.material());
    }

    private void onBlockInteract(PlayerBlockInteractEvent event) {
        Player p = event.getPlayer();
        Session s = sessions.get(p.getUuid());
        if (s == null || p.getInstance() != s.instance) return;
        ItemStack hand = p.getInventory().getItemStack(p.getHeldSlot());
        if (!editorItem(hand)) return;
        event.setCancelled(true);
        useEditorItem(p, s, hand.material());
    }

    private void useEditorItem(Player p, Session s, Material m) {
        if (m == Material.COMPASS || m == Material.PAPER) { close(s, true); return; }
        if (m == Material.BOOK || m == Material.BLAZE_ROD) {
            p.openInventory(buildMenu(s, p.getUuid(), 0, null));
        }
    }

    private void onStartDigging(PlayerStartDiggingEvent event) {
        Player p = event.getPlayer();
        Session s = sessions.get(p.getUuid());
        if (s == null || p.getInstance() != s.instance) return;
        ItemStack hand = p.getInventory().getItemStack(p.getHeldSlot());
        boolean wand = hand != null && !hand.isAir() && hand.material() == Material.BLAZE_ROD;
        event.setCancelled(true);
        if (!wand) return;
        BlockVec pos = event.getBlockPosition();
        Block block = event.getBlock();
        if (p.isSneaking()) pickPair(p, s, pos);
        else {
            if (s.pickFrom != null) { s.pickFrom = null; s.pickKey = null; }
            apply(p, s, pos, block);
        }
    }

    private void onBlockBreak(PlayerBlockBreakEvent event) {
        Player p = event.getPlayer();
        Session s = sessions.get(p.getUuid());
        if (s == null || p.getInstance() != s.instance) return;
        ItemStack hand = p.getInventory().getItemStack(p.getHeldSlot());
        boolean wand = hand != null && !hand.isAir() && hand.material() == Material.BLAZE_ROD;
        event.setCancelled(true);
        if (!wand) return;
        if (p.isSneaking()) pickPair(p, s, event.getBlockPosition());
        else apply(p, s, event.getBlockPosition(), event.getBlock());
    }

    private void onInventoryPreClick(InventoryPreClickEvent event) {
        Player p = event.getPlayer();
        if (p == null) return;
        AbstractMenuCheck:
        if (event.getInventory() instanceof Inventory clicked && isMenu(clicked)) {
            event.setCancelled(true);
            int slot = event.getSlot();
            boolean shift = event.getClick() instanceof net.minestom.server.inventory.click.Click.LeftShift
                    || event.getClick() instanceof net.minestom.server.inventory.click.Click.RightShift;
            MinecraftServer.getSchedulerManager().buildTask(() -> {
                if (p.isRemoved()) return;
                if (p.getOpenInventory() == clicked) click(p, clicked, slot, shift);
            }).delay(TaskSchedule.tick(1)).schedule();
            return;
        }
        if (p.getOpenInventory() instanceof Inventory open && isMenu(open)) event.setCancelled(true);
    }

    private void onChat(PlayerChatEvent event) {
        Player p = event.getPlayer();
        Session s = sessions.get(p.getUuid());
        if (s == null || !s.awaitHeights) return;
        event.setCancelled(true);
        String msg = event.getRawMessage() == null ? "" : event.getRawMessage().trim();
        if (msg.equalsIgnoreCase("cancel")) {
            s.awaitHeights = false;
            p.sendMessage(Component.text("\u00a77Arena setup cancelled."));
            return;
        }
        Integer min = null, max = null;
        if (msg.equalsIgnoreCase("auto")) {
            int[] got = autoHeights();
            min = got[0]; max = got[1];
        } else {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(-?\\d+)\\s+(-?\\d+)$").matcher(msg);
            if (!m.matches()) {
                p.sendMessage(Component.text("\u00a7cType two numbers (minimum then maximum), or 'auto', or 'cancel'."));
                return;
            }
            min = Integer.parseInt(m.group(1));
            max = Integer.parseInt(m.group(2));
        }
        if (max <= min) {
            p.sendMessage(Component.text("\u00a7cThe maximum must be above the minimum."));
            return;
        }
        s.awaitHeights = false;
        boolean a = MapEditor.setScalar(s.dir, "build-floor", String.valueOf(min));
        boolean b = MapEditor.setScalar(s.dir, "build-limit", String.valueOf(max));
        if (a && b) {
            catalog.reload();
            p.sendMessage(Component.text("\u00a7aArena setup complete: build floor " + min
                    + ", ceiling " + max + "."));
        } else {
            p.sendMessage(Component.text("\u00a7cCould not write the heights into map.yml."));
        }
    }

    /** Suggested heights from the map's own points: lowest base and highest team point with headroom. */
    public int[] autoHeights() {
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        for (MapInfo m : catalog.all()) {
            for (Map.Entry<String, List<double[]>> e : m.allPoints().entrySet()) {
                String k = e.getKey();
                if (!(k.startsWith("team.") || k.equals("mid") || k.equals("waiting.lobby"))) continue;
                for (double[] v : e.getValue()) {
                    lowest = Math.min(lowest, (int) Math.floor(v[1]));
                    highest = Math.max(highest, (int) Math.floor(v[1]));
                }
            }
        }
        if (lowest == Integer.MAX_VALUE) return new int[]{0, 255};
        return new int[]{Math.max(0, lowest - 8), Math.min(255, highest + 40)};
    }

    // ------------------------------------------------------------------ writing

    /** Where a left-clicked block puts a point: the centre of the column, one block up (main's picker). */
    public static MapEditor.Point picker(BlockVec block) {
        if (block == null) return null;
        return new MapEditor.Point(block.blockX() + 0.5, block.blockY() + 1, block.blockZ() + 0.5, 0f);
    }

    /** Where a standing player puts a point: their feet position and head yaw (main's setpoi source). */
    public static MapEditor.Point picker(Player player) {
        Pos pos = player.getPosition();
        return new MapEditor.Point(pos.x(), pos.y(), pos.z(), pos.yaw());
    }

    private boolean pickPair(Player p, Session s, BlockVec block) {
        if (block == null) return false;
        String key = s.armed != null ? s.armed : (s.queue.isEmpty() ? null : s.queue.get(0));
        if (key == null) {
            p.sendMessage(Component.text("\u00a7cNothing armed - open the book and pick a point first."));
            return false;
        }
        if (s.pickFrom == null || s.pickKey == null || !s.pickKey.equals(key)) {
            s.pickFrom = block;
            s.pickKey = key;
            p.sendMessage(Component.text("\u00a7b\u00a7lTwo-block pick \u00a77for \u00a7f" + key
                    + "\u00a77: first block \u00a7f" + at(block) + "\u00a77. Shift-click the other end."));
            return false;
        }
        BlockVec a = s.pickFrom;
        s.pickFrom = null;
        s.pickKey = null;
        if (!p.getInstance().equals(s.instance)) return false;
        int dx = Math.abs(a.blockX() - block.blockX());
        int dy = Math.abs(a.blockY() - block.blockY());
        int dz = Math.abs(a.blockZ() - block.blockZ());
        if (dx > 24 || dy > 24 || dz > 24) {
            p.sendMessage(Component.text("\u00a7cThose blocks are " + Math.max(dx, Math.max(dy, dz))
                    + " apart - too far to be one feature. Start the pair again."));
            return false;
        }
        if (s.dir == null) {
            MapEditor.Point centre = new MapEditor.Point(
                    (a.blockX() + block.blockX()) / 2.0 + 0.5,
                    (a.blockY() + block.blockY()) / 2.0 + 0.5,
                    (a.blockZ() + block.blockZ()) / 2.0 + 0.5, 0f);
            boolean ok = write(s, key, false, centre, null, null);
            p.sendMessage(Component.text(ok
                    ? "\u00a7aSet " + key + " to the centre of " + at(a) + " and " + at(block)
                    : "\u00a7cCould not write " + key + " into map.yml."));
            return ok;
        }
        if (s.armedBed || key.endsWith(".bed")) {
            Block state = s.instance.getBlock(a);
            int data = MapEditor.legacyBedData(state.getProperty("facing"), "head".equals(state.getProperty("part")));
            boolean ok = MapEditor.setBed(s.dir, key, a.blockX(), a.blockY(), a.blockZ(), data);
            if (ok) catalog.reload();
            p.sendMessage(Component.text(ok
                    ? "\u00a7aSet " + key + " to " + a.blockX() + "," + a.blockY() + "," + a.blockZ() + " on " + s.map + "\u00a78 (map.yml written)"
                    : "\u00a7cCould not write " + key + " into map.yml."));
            return ok;
        }
        double cx = (a.blockX() + block.blockX()) / 2.0 + 0.5;
        double cy = (a.blockY() + block.blockY()) / 2.0 + 0.5;
        double cz = (a.blockZ() + block.blockZ()) / 2.0 + 0.5;
        boolean ok = MapEditor.writePoint(s.dir, key, cx, cy, cz, 0f, false, s.armedIndex);
        if (ok) {
            catalog.reload();
            p.sendMessage(Component.text("\u00a7aSet \u00a7f" + key + "\u00a7a to the centre of \u00a7f"
                    + at(a) + "\u00a7a and \u00a7f" + at(block) + "\u00a7a -> \u00a7f"
                    + (Math.round(cx * 10) / 10.0) + ", " + (Math.round(cy * 10) / 10.0) + ", "
                    + (Math.round(cz * 10) / 10.0)));
            boolean queued = !s.queue.isEmpty();
            s.armed = null; s.armedBed = false; s.armedIndex = -1;
            if (queued) advanceQueue(p, s);
        } else {
            p.sendMessage(Component.text("\u00a7cCould not write " + key + " into map.yml."));
        }
        return ok;
    }

    /** The wand landed: write the armed point at that block. */
    private boolean apply(Player p, Session s, BlockVec block, Block state) {
        boolean queued = !s.queue.isEmpty();
        if (queued) {
            s.armed = s.queue.get(0);
            s.armedBed = s.armed.endsWith(".bed");
            s.armedIndex = -1;
        }
        String key = s.armed;
        if (key == null) return false;
        boolean ok = write(s, key, s.armedBed, null, block, state);
        p.sendMessage(Component.text(ok
                ? "\u00a7aSet " + key + " to " + block.blockX() + "," + block.blockY() + "," + block.blockZ()
                + " on " + s.map + "\u00a78 (map.yml written)"
                : "\u00a7cCould not write " + key + " into map.yml."));
        s.armed = null; s.armedBed = false; s.armedIndex = -1;
        if (ok && queued) advanceQueue(p, s);
        return ok;
    }

    private void advanceQueue(Player p, Session s) {
        s.queue.remove(0);
        if (s.arenaWizard) {
            s.arenaStep++;
            advanceTeam(p, s, s.arenaTeams);
        } else if (!s.queue.isEmpty()) {
            String next = s.queue.get(0);
            if (isLobbyEditor(s)) {
                p.sendMessage(Component.text("\u00a7bLobby setup: left-click the block for \u00a7f"
                        + stepName(next) + "\u00a7b (" + s.queue.size() + " left)"));
            } else {
                int step = 6 - s.queue.size();
                p.sendMessage(Component.text("\u00a7bFast setup for " + capitalise(s.queueTeam == null ? s.team : s.queueTeam)
                        + ": left-click the " + stepName(next) + " block with the wand (" + step + "/5)"));
            }
        } else {
            finishFastSetup(p, s);
        }
    }

    private boolean write(Session s, String key, String value) {
        if (s.dir == null) return false;
        boolean ok = MapEditor.setScalar(s.dir, key, value);
        if (ok) catalog.reload();
        return ok;
    }

    private boolean write(Session s, String key, boolean bed, MapEditor.Point at, BlockVec block, Block state) {
        if (s.dir == null) {
            MapEditor.Point hubAt = at != null ? at : picker(block);
            return writeHubPoint(s, key, hubAt);
        }
        boolean ok;
        if (key.startsWith("bounds.")) {
            if (block == null) return false;
            ok = MapEditor.setBounds(s.dir, block.blockX(), block.blockY(), block.blockZ(), key.equals("bounds.max"));
        } else if (block != null && bed) {
            Block b = state != null ? state : s.instance.getBlock(block);
            String name = b.name() == null ? "" : b.name();
            if (name.endsWith("bed")) {
                int data = MapEditor.legacyBedData(b.getProperty("facing"), "head".equals(b.getProperty("part")));
                ok = MapEditor.setBed(s.dir, key, block.blockX(), block.blockY(), block.blockZ(), data);
            } else {
                MapEditor.Point loc = picker(block);
                ok = MapEditor.writePoint(s.dir, key, loc.x(), loc.y(), loc.z(), loc.yaw(), true, s.armedIndex);
            }
        } else if (block != null) {
            MapEditor.Point loc = picker(block);
            ok = MapEditor.writePoint(s.dir, key, loc.x(), loc.y(), loc.z(), loc.yaw(), bed, s.armedIndex);
        } else {
            ok = MapEditor.writePoint(s.dir, key, at.x(), at.y(), at.z(), at.yaw(), bed, s.armedIndex);
        }
        if (ok) catalog.reload();
        return ok;
    }

    // ------------------------------------------------------------------ hub points

    private Map<String, Pos> hubNpcPositions(Session s) {
        Map<String, Pos> out = new LinkedHashMap<String, Pos>();
        if (s.instance == null) return out;
        HubHooks hk = hooks();
        if (hk != null && hk.npcs != null) {
            Map<String, Pos> got = hk.npcs.positions(s.instance);
            if (got != null) out.putAll(got);
            return out;
        }
        String fam = Lobby.familyOf(s.instance);
        LobbyNpcs npcs = fam == null ? null : Lobby.npcsFor(fam);
        if (npcs != null) out.putAll(npcs.positions());
        return out;
    }

    private static String hubAt(Pos l) {
        if (l == null) return "not set";
        return ((int) Math.floor(l.x())) + "," + ((int) Math.floor(l.y())) + ","
                + ((int) Math.floor(l.z())) + " yaw " + Math.round(l.yaw());
    }

    private boolean writeHubPoint(Session s, String key, MapEditor.Point at) {
        if (at == null || s.instance == null) return false;
        Pos pos = new Pos(at.x(), at.y(), at.z(), at.yaw(), 0f);
        HubHooks hk = hooks();
        if (hk == null) {
            // fallback through the live lobby systems when the core hooks have not been installed (tests)
            if (key.equals("spawn")) {
                String fam = Lobby.familyOf(s.instance);
                return Lobby.persistSpawn(fam == null ? Lobby.MAIN : fam, pos);
            }
            if (key.startsWith("npc.")) {
                String id = key.substring(4);
                String fam = Lobby.familyOf(s.instance);
                LobbyNpcs npcs = fam == null ? null : Lobby.npcsFor(fam);
                return npcs != null && npcs.move(id, pos);
            }
            return false;
        }
        if (key.equals("spawn")) {
            hk.spawn.setSpawn(s.instance, pos);
            return true;
        }
        if (key.startsWith("npc.")) {
            return hk.npcs.move(key.substring(4), pos, s.instance);
        }
        return false;
    }

    // ------------------------------------------------------------------ wizard

    private void startArenaWizard(Player p, Session s) {
        p.closeInventory();
        String fam = familyOf(s);
        List<String> teams = fam.equals("DUELS") ? new ArrayList<String>() : teamsOf(s);
        if (teams.isEmpty() && !fam.equals("DUELS")) {
            p.sendMessage(Component.text("\u00a7cThis map declares no teams - set teams: [..] in map.yml first."));
            return;
        }
        s.arenaWizard = true;
        s.arenaTeamIdx = 0;
        s.arenaStep = 0;
        s.arenaTeams = teams;
        s.arenaTail.clear();
        s.awaitHeights = false;
        MapInfo t = catalog.resolve(s.map);
        s.arenaTail.addAll(missingShared(t));
        advanceTeam(p, s, s.arenaTeams);
    }

    private void advanceTeam(Player p, Session s, List<String> teams) {
        String[] steps = {"spawn", "bed", "shop", "upgrades", "generator"};
        MapInfo t = catalog.resolve(s.map);
        while (s.arenaTeamIdx < teams.size()) {
            String c = teams.get(s.arenaTeamIdx);
            while (s.arenaStep < steps.length) {
                String key = "team." + c + "." + steps[s.arenaStep];
                if (t != null && !t.pointsOf(key).isEmpty()) { s.arenaStep++; continue; }
                s.queue.clear();
                s.queueTeam = c;
                s.armed = key;
                s.armedBed = steps[s.arenaStep].equals("bed");
                s.armedIndex = -1;
                s.queue.add(key);
                if (p != null) {
                    p.sendMessage(Component.text("\u00a7b\u00a7lArena setup \u00a77team " + (s.arenaTeamIdx + 1)
                            + "/" + teams.size() + " " + capitalise(c) + " - step " + (s.arenaStep + 1)
                            + "/" + steps.length + ": \u00a7f" + stepName(key)));
                    p.sendMessage(Component.text("\u00a77Left-click that block with the wand."));
                }
                return;
            }
            s.arenaStep = 0;
            s.arenaTeamIdx++;
        }
        s.queueTeam = null;
        if (!s.arenaTail.isEmpty()) {
            String key = s.arenaTail.remove(0);
            s.queue.clear();
            s.queue.add(key);
            s.armed = key;
            s.armedBed = false;
            s.armedIndex = repeatable(key) ? -2 : -1;
            if (p != null) p.sendMessage(Component.text("\u00a7b\u00a7lArena setup \u00a77shared: \u00a7f"
                    + stepName(key) + "\u00a78" + (repeatable(key) ? " (" + s.arenaTail.size() + " to go)" : "")));
            return;
        }
        s.arenaWizard = false;
        s.awaitHeights = true;
        s.armed = null;
        if (p != null) {
            p.sendMessage(Component.text("\u00a7b\u00a7lArena setup \u00a77last step: heights"));
            p.sendMessage(Component.text("\u00a7fType the minimum and maximum build heights, e.g. \u00a7a60 120"));
            p.sendMessage(Component.text("\u00a78Or type \u00a7760 120\u00a78 or \u00a7aauto\u00a78 to take them from the map's points."));
        }
    }

    private static List<String> missingShared(MapInfo t) {
        List<String> out = new ArrayList<String>();
        String fam = t == null ? "BEDWARS" : t.family().toUpperCase(Locale.ROOT);
        if (fam.equals("BEDWARS") || fam.isEmpty()) {
            int dia = t == null ? 0 : t.pointsOf("gen.diamond").size();
            int em = t == null ? 0 : t.pointsOf("gen.emerald").size();
            for (int i = dia; i < 4; i++) out.add("gen.diamond");
            for (int i = em; i < 4; i++) out.add("gen.emerald");
        }
        if (fam.equals("DUELS")) {
            for (String k : new String[]{"duel.spawn.a", "duel.spawn.b"})
                if (t == null || t.pointsOf(k).isEmpty()) out.add(k);
        }
        for (String k : new String[]{"waiting.lobby", "mid", "spectator"})
            if (t == null || t.pointsOf(k).isEmpty()) out.add(k);
        return out;
    }

    private static boolean repeatable(String key) {
        return key.equals("gen.diamond") || key.equals("gen.emerald");
    }

    private List<String> teamsOf(Session s) {
        int count = 8;
        MapInfo t = catalog.resolveAny(s.map);
        if (t != null && t.teams() != null && !t.teams().isEmpty()) {
            int best = Integer.MAX_VALUE;
            for (Integer c : t.teams()) if (c != null && c > 0) best = Math.min(best, c);
            if (best != Integer.MAX_VALUE) count = best;
        }
        List<String> out = new ArrayList<String>();
        for (String c : TEAM_COLORS) {
            if (out.size() >= count) break;
            out.add(c);
        }
        return out;
    }

    private void finishFastSetup(Player p, Session s) {
        if (isLobbyEditor(s)) {
            if (s.dir == null) {
                Map<String, Pos> pads = hubNpcPositions(s);
                int set = 0;
                for (Pos l : pads.values()) if (l != null) set++;
                p.sendMessage(Component.text("\u00a7aLobby setup done for \u00a7f" + s.map
                        + "\u00a7a: spawn and " + set + "/" + pads.size()
                        + " NPC pads set. Everything is saved and survives a restart."));
                return;
            }
            MapInfo lt = catalog.resolve(s.map);
            int have = 0, want = 0;
            for (String k : new String[]{"spawn", "npc.bedwars", "npc.skywars", "npc.duels"}) {
                want++;
                if (lt != null && lt.point(k) != null) have++;
            }
            p.sendMessage(Component.text("\u00a7aLobby setup done: " + have + "/" + want
                    + " core points set. This hub now uses its own spawn and NPC pads instead of the built-in ones."));
            return;
        }
        String c = s.queueTeam == null ? s.team : s.queueTeam;
        MapInfo t = catalog.resolve(s.map);
        List<double[]> pts = new ArrayList<double[]>();
        addPoint(pts, t, "team." + c + ".spawn");
        addPoint(pts, t, "team." + c + ".bed");
        addPoint(pts, t, "team." + c + ".shop");
        addPoint(pts, t, "team." + c + ".upgrades");
        addPoint(pts, t, "team." + c + ".generator");
        double[] spawn = t == null ? null : t.point("team." + c + ".spawn");
        if (spawn == null || pts.isEmpty()) {
            p.sendMessage(Component.text("\u00a7cFast setup for " + capitalise(c)
                    + " could not read the points back from map.yml."));
            s.queueTeam = null;
            return;
        }
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (double[] v : pts) {
            minX = Math.min(minX, v[0]); maxX = Math.max(maxX, v[0]);
            minZ = Math.min(minZ, v[2]); maxZ = Math.max(maxZ, v[2]);
        }
        minX -= 6; maxX += 6; minZ -= 6; maxZ += 6;
        int y = (int) Math.floor(spawn[1]);
        boolean ok = MapEditor.setPair(s.dir, "team." + c + ".base",
                new MapEditor.Point(minX, y - 10, minZ, 0f),
                new MapEditor.Point(maxX, y + 20, maxZ, 0f));
        if (ok) {
            catalog.reload();
            p.sendMessage(Component.text("\u00a7bFast setup for " + capitalise(c)
                    + " complete: spawn, bed, shop, upgrades, generator, base ("
                    + Math.round(minX) + ", " + Math.round(minZ) + ".." + Math.round(maxX) + ", "
                    + Math.round(maxZ) + ")"));
        } else {
            p.sendMessage(Component.text("\u00a7cFast setup for " + capitalise(c)
                    + " could not write the base box into map.yml."));
        }
        if (!s.arenaWizard) s.queueTeam = null;
    }

    private static void addPoint(List<double[]> out, MapInfo t, String key) {
        if (t == null) return;
        List<double[]> pts = t.pointsOf(key);
        if (pts != null && !pts.isEmpty()) out.add(pts.get(0));
    }

    private static String stepName(String key) {
        if (key.endsWith(".spawn")) return "SPAWN";
        if (key.endsWith(".bed")) return "BED";
        if (key.endsWith(".shop")) return "SHOP";
        if (key.endsWith(".upgrades")) return "UPGRADES";
        if (key.endsWith(".generator")) return "GENERATOR";
        if (key.equals("spawn")) return "LOBBY SPAWN";
        if (key.startsWith("npc.")) return "NPC for " + key.substring(4);
        return key.toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ plan / dry run / selftest

    public String wizardPlan(String mapName) {
        MapInfo t = catalog.resolveAny(mapName);
        if (t == null) return "No map " + mapName;
        Session s = new Session(new UUID(0, 0), t.name(), catalog.folderOf(t), null, false);
        s.arenaWizard = true;
        s.arenaTeams = teamsOf(s);
        StringBuilder sb = new StringBuilder("wizard for " + t.name() + ": teams=" + s.arenaTeams);
        int points = s.arenaTeams.size() * 5;
        int diaWanted = 4, emWanted = 4;
        int diaHave = t.pointsOf("gen.diamond").size();
        int emHave = t.pointsOf("gen.emerald").size();
        int tail = Math.max(0, diaWanted - diaHave) + Math.max(0, emWanted - emHave);
        for (String k : new String[]{"waiting.lobby", "mid", "spectator"})
            if (t.pointsOf(k).isEmpty()) tail++;
        sb.append(" teamPoints=").append(points);
        sb.append(" diamonds=").append(Math.max(0, diaWanted - diaHave)).append("/").append(diaWanted);
        sb.append(" emeralds=").append(Math.max(0, emWanted - emHave)).append("/").append(emWanted);
        sb.append(" tailTotal=").append(tail);
        sb.append(" heights=typed");
        sb.append(" totalSteps=").append(points + tail + 1);
        return sb.toString();
    }

    public String wizardDryRun(String mapName, int steps) {
        MapInfo t = catalog.resolveAny(mapName);
        if (t == null) return "No map " + mapName;
        Session s = new Session(new UUID(0, 0), t.name(), catalog.folderOf(t), null, false);
        s.arenaWizard = true;
        s.arenaTeams = teamsOf(s);
        s.arenaTail.addAll(missingShared(t));
        advanceTeam(null, s, s.arenaTeams);
        StringBuilder seq = new StringBuilder();
        for (int i = 0; i < steps; i++) {
            String key = s.armed;
            if (key == null) break;
            seq.append(key).append(i + 1 < steps ? " -> " : "");
            if (s.arenaWizard) {
                s.arenaStep++;
                advanceTeam(null, s, s.arenaTeams);
            } else if (!s.arenaTail.isEmpty()) {
                String k = s.arenaTail.remove(0);
                s.queue.clear();
                s.queue.add(k);
                s.armed = k;
                s.armedBed = false;
                s.armedIndex = repeatable(k) ? -2 : -1;
            } else {
                s.armed = null;
            }
        }
        return "dryrun " + t.name() + " steps=" + steps + " seq=" + seq
                + " endsAtStep=" + s.arenaTeamIdx + "/" + s.arenaTeams.size()
                + " tailLeft=" + s.arenaTail.size() + " awaitHeights=" + s.awaitHeights;
    }

    /** Headless check of every menu page and the action wiring, matching main's selftest line. */
    public String selftest(String mapName) {
        MapInfo t = catalog.resolveAny(mapName);
        if (t == null) {
            if (!isGeneratedHub(mapName)) return "No map " + mapName;
            InstanceContainer hw = lobbyWorldFor(mapName);
            Session hs = new Session(new UUID(0, 0), mapName, null, hw, false);
            StringBuilder sb = new StringBuilder("Lobby editor pages for " + mapName + ": ");
            for (int page : new int[]{0, 20}) {
                Inventory inv = buildMenu(hs, hs.player, page, null);
                int filled = 0;
                for (int i = 0; i < inv.getSize(); i++) if (!inv.getItemStack(i).isAir()) filled++;
                sb.append("p").append(page).append("=").append(filled).append("/").append(inv.getSize()).append(' ');
            }
            return sb.toString();
        }
        Session s = new Session(new UUID(0, 0), t.name(), catalog.folderOf(t), null, false);
        StringBuilder sb = new StringBuilder("Map editor pages for " + t.name() + ": ");
        try {
            for (int page : new int[]{0, 1, 2, 9, 10, 11, 12, 13, 20}) {
                if (page == 2) s.team = "red";
                Inventory inv = buildMenu(s, s.player, page, page == 2 ? "red" : null);
                int filled = 0;
                for (int i = 0; i < inv.getSize(); i++) if (!inv.getItemStack(i).isAir()) filled++;
                sb.append("p").append(page).append("=").append(filled).append("/").append(inv.getSize()).append(' ');
            }
        } catch (Throwable e) {
            return "Selftest failed: " + e;
        }
        Inventory inv2 = buildMenu(s, s.player, 2, "red");
        Map<Integer, String> page2 = menuActions.get(inv2);
        int orphanActions = 0, deadItems = 0;
        if (page2 != null) {
            for (Map.Entry<Integer, String> e : page2.entrySet()) {
                int slot = e.getKey();
                if (slot < inv2.getSize() && inv2.getItemStack(slot).isAir()) {
                    orphanActions++;
                    sb.append("NO-ITEM@").append(slot).append("(").append(e.getValue()).append(") ");
                }
            }
            for (int i = 0; i < inv2.getSize(); i++) {
                if (i == 4) continue;
                if (!inv2.getItemStack(i).isAir() && !page2.containsKey(i)) {
                    deadItems++;
                    sb.append("DEAD@").append(i).append("(").append(inv2.getItemStack(i).material().name()).append(") ");
                }
            }
        }
        sb.append("actions=").append(page2 == null ? 0 : page2.size());
        sb.append(" orphanActions=").append(orphanActions);
        sb.append(" deadItems=").append(deadItems);
        Inventory overview = buildMenu(s, s.player, 0, null);
        Map<Integer, String> page0 = menuActions.get(overview);
        int fastallAt = slotOf(page0, "fastall");
        sb.append(" fastallAt=").append(fastallAt);
        sb.append(" fastallItem=").append(fastallAt >= 0 && fastallAt < overview.getSize()
                && !overview.getItemStack(fastallAt).isAir()
                ? overview.getItemStack(fastallAt).material().name() : "NONE");
        menuActions.remove(overview);
        menuOwners.remove(overview);
        return sb.toString();
    }

    private static int slotOf(Map<Integer, String> page, String action) {
        if (page == null) return -1;
        for (Map.Entry<Integer, String> e : page.entrySet())
            if (action.equals(e.getValue())) return e.getKey();
        return -1;
    }

    // ------------------------------------------------------------------ helpers

    private String familyOf(Session s) {
        MapInfo t = catalog.resolveAny(s.map);
        if (t != null && t.family() != null) return t.family().toUpperCase(Locale.ROOT);
        String dir = s.dir == null ? "" : s.dir.toAbsolutePath().toString().toLowerCase(Locale.ROOT);
        if (dir.contains("/duels/")) return "DUELS";
        if (dir.contains("/skywars/")) return "SKYWARS";
        return "BEDWARS";
    }

    private static String capitalise(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }

    private static Material woolOf(String color) {
        for (int i = 0; i < TEAM_COLORS.length; i++) if (TEAM_COLORS[i].equalsIgnoreCase(color)) return TEAM_WOOL[i];
        return Material.WHITE_WOOL;
    }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack s = ItemStack.of(m).withCustomName(LEGACY.deserialize(name));
        if (lore.length > 0) {
            Component[] ls = new Component[lore.length];
            for (int i = 0; i < lore.length; i++) ls[i] = LEGACY.deserialize(lore[i]);
            s = s.withLore(ls);
        }
        return s;
    }
}
