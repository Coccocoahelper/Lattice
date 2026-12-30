package net.h2020.minestom;

import net.h2020.minestom.ai.api.H2020;
import net.h2020.minestom.ai.api.game.BedwarsShopItem;
import net.h2020.minestom.ai.api.game.BedwarsView;
import net.h2020.minestom.ai.api.game.Game;
import net.h2020.minestom.ai.api.game.GameFamily;
import net.h2020.minestom.ai.api.game.GameManager;
import net.h2020.minestom.ai.api.game.GameMode;
import net.h2020.minestom.ai.api.game.GameState;
import net.h2020.minestom.ai.api.game.GameTeam;
import net.h2020.minestom.ai.api.game.SkywarsView;
import net.h2020.minestom.ai.api.game.TeamColor;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.Material;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.block.Chest;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.inventory.ItemStack;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.Instance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Adapters exposing the Minestom game objects (BedwarsGame, SkywarsGame, DuelsGame, PracticeGame) as the AI's Game views. */
public final class AiGames {

    private AiGames() {}

    private static final class Manager implements GameManager {
        private final Games games;
        Manager(Games games) { this.games = games; }

        @Override public Game gameOf(Player player) {
            if (player == null || player.raw() == null) return null;
            Object g = games.gameAt(player.raw().getInstance());
            return AiGames.adapt(g);
        }

        @Override public Collection<Game> games() {
            List<Game> out = new ArrayList<>();
            for (Object g : games.all()) {
                Game adapter = AiGames.adapt(g);
                if (adapter != null) out.add(adapter);
            }
            return out;
        }

        @Override public void sendToLobby(Player player, GameFamily family) { }
        @Override public void finished(Game game) { }
    }

    private static Games gamesRef;
    private static final Map<Object, Game> ADAPTERS = new java.util.WeakHashMap<Object, Game>();

    /** The adapter holds its game, so a weak key alone never lets go of it. */
    static void forget(Object game) { synchronized (ADAPTERS) { ADAPTERS.remove(game); } }

    public static void install(Games games) {
        gamesRef = games;
        H2020.register(GameManager.class, new Manager(games));
    }

    /** One stable AI view per running game, so event dispatch and GameBrain.game() are the same object. */
    private static synchronized Game adapt(Object raw) {
        if (raw == null) return null;
        Game cached = ADAPTERS.get(raw);
        if (cached != null) return cached;
        Game g = null;
        if (raw instanceof BedwarsGame bw) g = new BedwarsAdapter(bw);
        else if (raw instanceof SkywarsGame sw) g = new SkywarsAdapter(sw);
        else if (raw instanceof DuelsGame dg) g = new DuelsAdapter(dg);
        else if (raw instanceof PracticeGame pg) g = new PracticeAdapter(pg);
        if (g != null) ADAPTERS.put(raw, g);
        return g;
    }

    /** Translate a shared API Game (from GameEvents) into the bot AI's game view. */
    public static Game forShared(net.h2020.api.game.Game apiGame) {
        if (apiGame == null) return null;
        if (apiGame instanceof BedwarsEventGame bwv) return adapt(bwv.game());
        if (gamesRef != null) {
            Object raw = gamesRef.byId(apiGame.id());
            if (raw == null && apiGame.world() != null) raw = gamesRef.gameAt(apiGame.world());
            if (raw != null) return adapt(raw);
        }
        return null;
    }

    private static Location loc(Arena arena, double[] p) {
        if (p == null) return null;
        float yaw = p.length > 3 ? (float) p[3] : 0f;
        return new Location(World.of(arena.instance()), p[0], p[1], p[2], yaw, 0f);
    }

    private static List<Location> locs(Arena arena, List<double[]> pts) {
        List<Location> out = new ArrayList<>();
        for (double[] p : pts) out.add(loc(arena, p));
        return out;
    }

    private static List<Player> players(Instance instance) {
        List<Player> out = new ArrayList<>();
        if (instance == null) return out;
        for (net.minestom.server.entity.Player p : instance.getPlayers()) {
            Player w = Player.of(p);
            if (w != null) out.add(w);
        }
        return out;
    }

    private static Player online(UUID id) {
        net.minestom.server.entity.Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        return p == null ? null : Player.of(p);
    }

    private static TeamColor color(String name) {
        try { return TeamColor.valueOf(name.toUpperCase(Locale.ROOT)); }
        catch (Exception e) { return TeamColor.WHITE; }
    }

    private static final class ModeImpl implements GameMode {
        private final String id, name;
        private final GameFamily family;
        private final int teamSize, teams;
        ModeImpl(String id, String name, GameFamily family, int teamSize, int teams) {
            this.id = id; this.name = name; this.family = family; this.teamSize = teamSize; this.teams = teams;
        }
        @Override public String id() { return id; }
        @Override public GameFamily family() { return family; }
        @Override public String displayName() { return name; }
        @Override public int teamSize() { return teamSize; }
        @Override public int teams() { return teams; }
        @Override public int maxPlayers() { return teamSize * teams; }
    }

    private static GameState state(BedwarsGame.State s) {
        switch (s) { case COUNTDOWN: return GameState.STARTING; case PLAYING: return GameState.PLAYING;
            case ENDING: return GameState.ENDING; default: return GameState.WAITING; }
    }
    private static GameState state(SkywarsGame.State s) {
        switch (s) { case COUNTDOWN: return GameState.STARTING; case PLAYING: return GameState.PLAYING;
            case ENDING: return GameState.ENDING; default: return GameState.WAITING; }
    }
    private static GameState state(DuelsGame.State s) {
        switch (s) { case COUNTDOWN: return GameState.STARTING; case PLAYING: return GameState.PLAYING;
            case ENDING: return GameState.ENDING; default: return GameState.WAITING; }
    }
    private static GameState state(PracticeGame.State s) {
        switch (s) { case PLAYING: return GameState.PLAYING; case ENDING: return GameState.ENDING; default: return GameState.WAITING; }
    }

    // ------------------------------------------------------------------------------------------- Bed Wars

    static final class BedwarsAdapter implements BedwarsView {
        private final BedwarsGame g;
        private final Arena arena;
        BedwarsAdapter(BedwarsGame g) { this.g = g; this.arena = g.arena(); }

        private String team(TeamColor c) { return c.name().toLowerCase(Locale.ROOT); }

        @Override public String id() { return "bw-" + arena.map().name(); }
        @Override public GameMode type() {
            int n = Math.max(1, g.teams().size());
            GameModes.Mode mode = g.modeId() == null ? null : GameModes.byId(g.modeId());
            int size = mode != null ? Math.max(1, mode.teamSize()) : n >= 8 ? 1 : 2;
            return new ModeImpl("bedwars", "Bed Wars", GameFamily.BEDWARS, size, n);
        }
        @Override public GameState state() { return AiGames.state(g.state()); }
        @Override public World world() { return World.of(arena.instance()); }
        @Override public String mapName() { return arena.map().name(); }
        @Override public List<Player> players() { return AiGames.players(arena.instance()); }
        @Override public List<Player> alivePlayers() {
            List<Player> out = new ArrayList<>();
            for (Player p : players()) if (!g.isOut(p.getUniqueId()) && p.getGameMode() != net.h2020.minestom.ai.compat.GameMode.SPECTATOR) out.add(p);
            return out;
        }
        @Override public List<? extends GameTeam> teams() {
            List<GameTeam> out = new ArrayList<>();
            for (String t : g.teams().keySet()) out.add(new BwTeam(t));
            return out;
        }
        @Override public GameTeam teamOf(Player p) {
            if (p == null) return null;
            String t = g.teamOf(p.getUniqueId());
            return t == null ? null : new BwTeam(t);
        }
        @Override public boolean isSpectator(Player p) {
            return p == null || g.teamOf(p.getUniqueId()) == null || g.isOut(p.getUniqueId())
                    || p.getGameMode() == net.h2020.minestom.ai.compat.GameMode.SPECTATOR;
        }
        @Override public boolean addPlayer(Player p) { return p != null && g.join(p.raw()) != null; }
        @Override public void removePlayer(Player p) { if (p != null) g.leave(p.getUniqueId()); }
        @Override public int secondsUntilStart() { return g.countdown() > 0 ? g.countdown() / 20 : -1; }
        @Override public Location spectatorSpawn() {
            Location l = loc(arena, arena.map().point("spectator"));
            return l != null ? l : loc(arena, new double[]{arena.defaultSpawn().x(), arena.defaultSpawn().y(), arena.defaultSpawn().z(), 0});
        }
        @Override public void shutdown() { g.stop(); }

        @Override public boolean bedAlive(TeamColor team) { return g.hasBed(team(team)); }
        @Override public boolean isPlaced(Location at) {
            return at != null && g.isPlaced(at.getBlockX(), at.getBlockY(), at.getBlockZ());
        }
        @Override public Location bedLocation(TeamColor team) {
            Pos p = g.bedPos(team(team));
            if (p == null) return loc(arena, arena.map().point("team." + team(team) + ".bed"));
            return new Location(World.of(arena.instance()), p.x(), p.y(), p.z());
        }
        @Override public Location teamSpawn(TeamColor team) {
            double[] p = arena.map().point("team." + team(team) + ".spawn");
            if (p == null) p = arena.map().point("team." + team(team) + ".bed");
            return loc(arena, p);
        }
        @Override public Location teamGenerator(TeamColor team) { return loc(arena, arena.map().point("team." + team(team) + ".generator")); }
        @Override public Location shopNpc(TeamColor team) { return loc(arena, arena.map().point("team." + team(team) + ".shop")); }
        @Override public Location upgradesNpc(TeamColor team) { return loc(arena, arena.map().point("team." + team(team) + ".upgrades")); }
        @Override public List<Location> diamondGenerators() { return locs(arena, arena.map().pointsOf("gen.diamond")); }
        @Override public List<Location> emeraldGenerators() { return locs(arena, arena.map().pointsOf("gen.emerald")); }
        @Override public Location mid() {
            Location m = loc(arena, arena.map().point("mid"));
            if (m != null) return m;
            List<Location> e = emeraldGenerators();
            if (!e.isEmpty()) return e.get(0).clone();
            return teamSpawn(TeamColor.RED);
        }
        @Override public boolean isRespawning(Player p) { return p != null && g.respawning(p.getUniqueId()); }
        @Override public boolean purchase(Player p, BedwarsShopItem item) {
            if (p == null || item == null || g.state() != BedwarsGame.State.PLAYING) return false;
            ShopItem si;
            try { si = ShopItem.valueOf(item.name()); } catch (Exception e) { return false; }
            return Shop.purchase(g, p.getUniqueId(), p.raw().getInventory(), si) == null;
        }
        @Override public boolean canAfford(Player p, BedwarsShopItem item) {
            if (p == null || item == null || g.state() != BedwarsGame.State.PLAYING) return false;
            ShopItem si;
            try { si = ShopItem.valueOf(item.name()); } catch (Exception e) { return false; }
            return Shop.count(p.raw().getInventory(), si.currency.material) >= si.cost;
        }
        @Override public boolean purchaseUpgrade(Player p, String upgradeId) {
            if (p == null || upgradeId == null || g.state() != BedwarsGame.State.PLAYING) return false;
            String t = g.teamOf(p.getUniqueId());
            if (t == null) return false;
            Traps trap = Traps.byId(upgradeId);
            if (trap != null) return g.queueTrap(t, trap);
            Upgrades u = Upgrades.byId(upgradeId);
            if (u != null) return g.buyUpgrade(t, u) > 0;
            return false;
        }
        @Override public int upgradeLevel(TeamColor team, String upgradeId) {
            Upgrades u = Upgrades.byId(upgradeId);
            return u == null ? 0 : g.upgradeLevel(team(team), u);
        }
        @Override public String nextEventName() { return g.nextEventName(); }
        @Override public int nextEventSeconds() { return g.nextEventSeconds(); }

        private final class BwTeam implements GameTeam {
            private final String name;
            BwTeam(String name) { this.name = name; }
            @Override public TeamColor color() { return AiGames.color(name); }
            @Override public List<Player> members() {
                List<Player> out = new ArrayList<>();
                List<UUID> ids = g.teams().get(name);
                if (ids != null) for (UUID id : ids) { Player p = online(id); if (p != null) out.add(p); }
                return out;
            }
            @Override public boolean alive() {
                if (g.eliminated(name)) return false;
                if (g.hasBed(name)) return true;
                for (Player p : members()) if (!p.isDead() && !g.isOut(p.getUniqueId())) return true;
                return false;
            }
        }
    }

    // ------------------------------------------------------------------------------------------- SkyWars

    static final class SkywarsAdapter implements SkywarsView {
        private final SkywarsGame g;
        private final Arena arena;
        private final List<Location> centers = new ArrayList<>();
        SkywarsAdapter(SkywarsGame g) {
            this.g = g; this.arena = g.arena();
            int n = 0;
            while (true) {
                String boundsKey = "island." + n + ".bounds";
                String cageKey = "island." + n + ".cage";
                boolean hasBounds = !arena.map().pointsOf(boundsKey).isEmpty();
                boolean hasCage = arena.map().point(cageKey) != null;
                if (!hasBounds && !hasCage) break;
                Location c = null;
                if (hasBounds) {
                    List<double[]> corners = arena.map().pointsOf(boundsKey);
                    if (corners.size() >= 2) {
                        double[] a = corners.get(0), b = corners.get(1);
                        c = new Location(World.of(arena.instance()), (a[0] + b[0]) / 2.0,
                                Math.max(a[1], b[1]) + 1, (a[2] + b[2]) / 2.0);
                    }
                }
                if (c == null && hasCage) {
                    double[] p = arena.map().point(cageKey);
                    if (p != null && Math.abs(p[0]) <= 30000 && Math.abs(p[2]) <= 30000)
                        c = new Location(World.of(arena.instance()), p[0], p[1], p[2], p.length > 3 ? (float) p[3] : 0, 0);
                }
                if (c != null) centers.add(c);
                n++;
            }
        }

        @Override public String id() { return "sw-" + arena.map().name(); }
        @Override public GameMode type() { return new ModeImpl("skywars", "SkyWars", GameFamily.SKYWARS, 1, Math.max(1, centers.size())); }
        @Override public GameState state() { return AiGames.state(g.state()); }
        @Override public World world() { return World.of(arena.instance()); }
        @Override public String mapName() { return arena.map().name(); }
        @Override public List<Player> players() { return AiGames.players(arena.instance()); }
        @Override public List<Player> alivePlayers() {
            List<Player> out = new ArrayList<>();
            for (UUID id : g.alive()) { Player p = online(id); if (p != null) out.add(p); }
            return out;
        }
        @Override public List<? extends GameTeam> teams() { return Collections.emptyList(); }
        @Override public GameTeam teamOf(Player p) { return null; }
        @Override public boolean isSpectator(Player p) {
            return p == null || !g.alive().contains(p.getUniqueId()) || p.getGameMode() == net.h2020.minestom.ai.compat.GameMode.SPECTATOR;
        }
        @Override public boolean addPlayer(Player p) { return p != null && g.join(p.getUniqueId()) >= 0; }
        @Override public void removePlayer(Player p) { if (p != null) g.leave(p.getUniqueId()); }
        @Override public int secondsUntilStart() { return g.countdown() > 0 ? g.countdown() / 20 : -1; }
        @Override public Location spectatorSpawn() {
            return centers.isEmpty() ? loc(arena, new double[]{arena.defaultSpawn().x(), arena.defaultSpawn().y(), arena.defaultSpawn().z()})
                    : centers.get(0).clone();
        }
        @Override public void shutdown() { g.stop(); }

        @Override public int islandOf(Player p) {
            if (p == null) return -1;
            Location at = p.getLocation();
            int best = -1; double bd = Double.MAX_VALUE;
            for (int i = 0; i < centers.size(); i++) {
                double d = centers.get(i).distanceSquared(at);
                if (d < bd) { bd = d; best = i; }
            }
            return best;
        }
        @Override public int islandCount() { return centers.size(); }
        @Override public Location cage(int island) {
            double[] p = arena.map().point("island." + island + ".cage");
            if (p != null && Math.abs(p[0]) <= 30000 && Math.abs(p[2]) <= 30000) return loc(arena, p);
            return island < centers.size() ? centers.get(island).clone() : null;
        }
        @Override public List<Location> islandChests(int island) { return locs(arena, arena.map().pointsOf("island." + island + ".chests")); }
        @Override public List<Location> midChests() { return locs(arena, arena.map().pointsOf("mid.chests")); }
        @Override public Location mid() {
            Location m = loc(arena, arena.map().point("mid"));
            if (m != null) return m;
            if (centers.isEmpty()) return loc(arena, new double[]{arena.defaultSpawn().x(), arena.defaultSpawn().y(), arena.defaultSpawn().z()});
            double x = 0, y = 0, z = 0;
            for (Location c : centers) { x += c.getX(); y += c.getY(); z += c.getZ(); }
            return new Location(World.of(arena.instance()), x / centers.size(), y / centers.size(), z / centers.size());
        }
        @Override public Location islandCenter(int island) { return island < centers.size() ? centers.get(island).clone() : null; }
        @Override public boolean cagesOpen() { return g.state() == SkywarsGame.State.PLAYING || g.state() == SkywarsGame.State.ENDING; }
        @Override public int refillSeconds() {
            int seconds = g.playingTicks() / 20;
            if (seconds < 180) return 180 - seconds;
            if (seconds < 360) return 360 - seconds;
            return -1;
        }
        @Override public boolean chestLooted(Chest chest) {
            return chest != null && g.chestLooted(chest.getX(), chest.getY(), chest.getZ());
        }
    }

    // ------------------------------------------------------------------------------------------- Duels / Practice

    static final class DuelsAdapter implements Game {
        private final DuelsGame g;
        private final Arena arena;
        DuelsAdapter(DuelsGame g) { this.g = g; this.arena = g.arena(); }
        @Override public String id() { return "duels-" + arena.map().name(); }
        @Override public GameMode type() { return new ModeImpl(g.mode().id(), g.mode().display(), GameFamily.DUELS, 1, 2); }
        @Override public GameState state() { return AiGames.state(g.state()); }
        @Override public World world() { return World.of(arena.instance()); }
        @Override public String mapName() { return arena.map().name(); }
        @Override public List<Player> players() {
            List<Player> out = new ArrayList<>();
            for (int i = 0; i < 2; i++) { UUID id = g.slot(i); if (id != null) { Player p = online(id); if (p != null) out.add(p); } }
            return out;
        }
        @Override public List<Player> alivePlayers() {
            List<Player> out = new ArrayList<>();
            for (Player p : players()) if (!p.isDead() && p.getGameMode() != net.h2020.minestom.ai.compat.GameMode.SPECTATOR) out.add(p);
            return out;
        }
        @Override public List<? extends GameTeam> teams() { return Collections.emptyList(); }
        @Override public GameTeam teamOf(Player p) { return null; }
        @Override public boolean isSpectator(Player p) {
            return p == null || g.slotOf(p.getUniqueId()) < 0 || p.getGameMode() == net.h2020.minestom.ai.compat.GameMode.SPECTATOR;
        }
        @Override public boolean addPlayer(Player p) { return p != null && g.join(p.getUniqueId()) >= 0; }
        @Override public void removePlayer(Player p) { if (p != null) g.leave(p.getUniqueId()); }
        @Override public int secondsUntilStart() { return g.countdown() > 0 ? g.countdown() / 20 : -1; }
        @Override public Location spectatorSpawn() {
            Pos a = g.spawnA();
            return new Location(World.of(arena.instance()), a.x(), a.y(), a.z(), a.yaw(), 0f);
        }
        @Override public void shutdown() { g.stop(); }
    }

    static final class PracticeAdapter implements Game {
        private final PracticeGame g;
        PracticeAdapter(PracticeGame g) { this.g = g; }
        @Override public String id() { return g.id(); }
        @Override public GameMode type() { return new ModeImpl(g.id(), g.mode().displayName(), GameFamily.PRACTICE, 1, 1); }
        @Override public GameState state() { return AiGames.state(g.state()); }
        @Override public World world() { return World.of(g.instance()); }
        @Override public String mapName() { return g.id(); }
        @Override public List<Player> players() { return AiGames.players(g.instance()); }
        @Override public List<Player> alivePlayers() {
            List<Player> out = new ArrayList<>();
            for (Player p : players()) if (!p.isDead()) out.add(p);
            return out;
        }
        @Override public List<? extends GameTeam> teams() { return Collections.emptyList(); }
        @Override public GameTeam teamOf(Player p) { return null; }
        @Override public boolean isSpectator(Player p) { return p == null || p.getGameMode() == net.h2020.minestom.ai.compat.GameMode.SPECTATOR; }
        @Override public boolean addPlayer(Player p) { if (p == null) return false; g.join(p.raw()); return true; }
        @Override public void removePlayer(Player p) { if (p != null) g.leave(p.getUniqueId()); }
        @Override public int secondsUntilStart() { return -1; }
        @Override public Location spectatorSpawn() {
            Pos s = g.spawn();
            return new Location(World.of(g.instance()), s.x(), s.y(), s.z(), s.yaw(), 0f);
        }
        @Override public void shutdown() { g.stop(); }
    }
}
