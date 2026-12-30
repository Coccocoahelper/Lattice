package net.h2020.replay;

import net.h2020.api.H2020;
import net.h2020.api.core.LegacyIds;
import net.h2020.api.core.Messages;
import net.h2020.api.core.ReplayState;
import net.h2020.api.core.ScoreboardService;
import net.h2020.api.game.ReplayService;
import net.h2020.api.gui.ItemBuilder;
import net.h2020.api.gui.Menu;
import net.h2020.api.npc.PacketNpc;
import net.h2020.minestom.Arena;
import net.h2020.minestom.GameModes;
import net.h2020.minestom.LatticeContext;
import net.h2020.minestom.MapCatalog;
import net.h2020.minestom.MapInfo;
import net.h2020.minestom.PracticeGame;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.minestom.server.MinecraftServer;
import net.minestom.server.ServerFlag;
import net.minestom.server.collision.Aerodynamics;
import net.minestom.server.color.TeamColor;
import net.minestom.server.command.CommandSender;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.event.player.PlayerEntityInteractEvent;
import net.minestom.server.event.player.PlayerHandAnimationEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.play.BlockBreakAnimationPacket;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.particle.Particle;
import net.minestom.server.timer.TaskSchedule;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Plays a recorded game back on Minestom: a fresh copy of the recorded map, one player-shaped puppet per recorded
 * player (a fake Minestom Player via {@link PacketNpc}), moving at the recording's times, with blocks, items,
 * projectiles, chat and the sidebar replayed against the same clock.
 *
 * <p>The Bukkit viewer used raw 1.8 packets for puppets, crack overlays and action bars. On Minestom the puppet is a
 * real entity with a dead connection that carries its own tab-list profile, and the action bar is Adventure.
 */
public final class ReplayViewer {
    private static final Logger LOG = Logger.getLogger("Lattice");
    private static final Map<UUID, Session> SESSIONS = new HashMap<UUID, Session>();
    private static final Set<Instance> REPLAY_WORLDS = ConcurrentHashMap.newKeySet();
    private static final Set<Instance> OWNED_WORLDS = ConcurrentHashMap.newKeySet();
    private static MapCatalog CATALOG;
    private static Path SLIME_ROOT;
    private static Instance LOBBY;
    private static Pos LOBBY_SPAWN;

    private ReplayViewer() {}

    private static final class Puppet {
        String name, team;
        PacketNpc npc;
        boolean visible;
        int[] worn = new int[]{-1, -1, -1, -1, -1};
        int sneakState = -1;
        boolean invisible;
        String label;
    }

    private static final class Session {
        Player viewer;
        String gameId;
        String mapName, typeName;
        Instance world;
        boolean ownsWorld;
        List<long[]> times = new ArrayList<long[]>();
        List<Map<String, double[]>> frames = new ArrayList<Map<String, double[]>>();
        List<Object[]> events = new ArrayList<Object[]>();
        List<Puppet> puppets = new ArrayList<Puppet>();
        int idx = -1;
        double speed = 1.0;
        boolean paused;
        long pausedFor;
        long startedAt;
        /** When this session was last ticked, for {@link #holdWhileLate}. */
        long tickedAt;
        long lastT;
        Instance cameFromInstance;
        Pos cameFrom;
        double lift;
        List<long[]> blocks = new ArrayList<long[]>();
        int blockIdx;
        boolean forceEquipment;
        int stateIdx;
        long appliedT = -1;
        Map<String, Block> originals = new HashMap<String, Block>();
        int blockErrors;
        long ticks;
        int eventIdx;
        long appliedEventT = -1;
        List<Object[]> chat = new ArrayList<Object[]>();
        int chatIdx;
        long shownChatUpTo = -1;
        boolean forceTick;
        Map<Integer, Entity> live = new HashMap<Integer, Entity>();
        int nextLive = 1;
        Map<String, long[]> breaking = new HashMap<String, long[]>();
        List<Entity> npcs = new ArrayList<Entity>();
        long blocksApplied;
        String follow;
        ItemStack[] savedInv;
        GameMode savedMode;
        boolean savedFlight;
        byte savedHeld;
        String boardTitle = "";
        List<String> boardLines = new ArrayList<String>();
    }

    public static void install(LatticeContext ctx) {
        CATALOG = ctx.catalog();
        SLIME_ROOT = ctx.slimeRoot();
        LOBBY = ctx.lobby();
        LOBBY_SPAWN = ctx.lobbySpawn();

        ctx.events().addListener(PlayerUseItemEvent.class, ReplayViewer::onUseItem);
        ctx.events().addListener(PlayerHandAnimationEvent.class, ReplayViewer::onSwing);

        MinecraftServer.getSchedulerManager().buildTask(ReplayViewer::tick)
                .repeat(TaskSchedule.tick(1)).schedule();

        H2020.register(ReplayService.class, new ReplayService() {
            @Override public void openBrowser(Player who) { ReplayViewer.openBrowser(who); }
            @Override public void serverLine(Instance w, String text) { Recorder.serverLine(w, text); }
            @Override public void chatLine(Instance w, String speaker, String text, String kind) {
                Recorder.chat(w, speaker, text, kind);
            }
        });
        H2020.register(ScoreboardService.class, new ReplayScoreboard());
    }

    private static boolean isControl(Material mt) {
        return mt == Material.COMPASS || mt == Material.CLOCK || mt == Material.PAPER
                || mt == Material.SLIME_BALL || mt == Material.BARRIER;
    }

    private static void onUseItem(PlayerUseItemEvent e) {
        Player p = e.getPlayer();
        if (p == null || e.getHand() != PlayerHand.MAIN) return;
        Session ses = SESSIONS.get(p.getUuid());
        if (ses == null) return;
        ItemStack it = e.getItemStack();
        if (it == null) return;
        Material mt = it.material();
        if (!isControl(mt)) return;
        e.setCancelled(true);
        try {
            handle(p, ses, mt, p.getHeldSlot());
        } catch (Throwable t) {
            send(p, Messages.get("replay.replayviewer.replay-control-failed", "p1", t));
            LOG.warning("[replay] control " + mt + " failed: " + t);
        }
    }

    private static void onSwing(PlayerHandAnimationEvent e) {
        Player p = e.getPlayer();
        if (p == null) return;
        Session ses = SESSIONS.get(p.getUuid());
        if (ses == null) return;
        ItemStack held = p.getInventory().getItemStack(p.getHeldSlot());
        if (held == null || held.material() != Material.COMPASS) return;
        e.setCancelled(true);
        ses.follow = null;
        send(p, Messages.get("replay.replayviewer.free-camera"));
    }

    private static void handle(Player p, Session ses, Material mt, int slot) {
        if (mt == Material.COMPASS) {
            openPlayers(p, ses);
        } else if (mt == Material.CLOCK) {
            double[] speeds = {0.25, 0.5, 1, 2, 4, 8};
            int cur = 0;
            for (int i = 0; i < speeds.length; i++) if (Math.abs(speeds[i] - ses.speed) < 1e-6) cur = i;
            long at = position(ses);
            ses.speed = speeds[(cur + 1) % speeds.length];
            setPosition(ses, at);
            giveControls(p, ses);
            send(p, Messages.get("replay.replayviewer.speed-x", "p1", ses.speed));
        } else if (mt == Material.PAPER) {
            seek(ses, Math.max(0, position(ses) + (slot == 3 ? -10_000 : 10_000)));
            send(p, Messages.get("replay.replayviewer.at-s-of-s",
                    "p1", position(ses) / 1000,
                    "p2", (ses.times.get(ses.times.size() - 1)[0] / 1000)));
        } else if (mt == Material.SLIME_BALL) {
            ses.paused = !ses.paused;
            if (ses.paused) ses.pausedFor = System.currentTimeMillis();
            else ses.startedAt += System.currentTimeMillis() - ses.pausedFor;
            send(p, "\u00a77" + (ses.paused ? Messages.raw("replay.paused") : Messages.raw("replay.resumed")));
        } else if (mt == Material.BARRIER) {
            stop(p);
            send(p, Messages.get("replay.replayviewer.replay-stopped"));
        }
    }

    public static boolean running(UUID viewer) { return SESSIONS.containsKey(viewer); }

    // ------------------------------------------------------------------------------------------------ commands

    /** What everybody may do for themselves; the rest, and starting a replay for somebody else, is for operators. */
    private static final java.util.Set<String> OPEN = java.util.Set.of(
            "list", "menu", "gui", "browse", "find", "start", "pause", "resume", "seek", "stop");

    public static void command(CommandSender s, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "list";
        if (!net.h2020.minestom.ManagementCommands.isOperator(s) && (!OPEN.contains(sub) || a.length > 4)) {
            send(s, "\u00a7cYou do not have permission to use this command.");
            return;
        }
        if (sub.equals("chatdump")) {
            if (a.length < 3) { send(s, "\u00a7cchatdump <gameId>"); return; }
            chatDump(s, a[2]);
            return;
        }
        if (sub.equals("menudump")) {
            Player who = a.length > 2 ? findPlayer(a[2]) : null;
            if (who == null) { send(s, "\u00a7cmenudump <player> [family] [page]"); return; }
            String fam = a.length > 3 ? a[3].toLowerCase(Locale.ROOT) : "all";
            int page = 1;
            if (a.length > 4) { try { page = Math.max(1, Integer.parseInt(a[4])); } catch (NumberFormatException ignored) { } }
            for (String line : ReplayMenu.describe(who, page - 1, fam, false)) send(s, "\u00a77" + line);
            return;
        }
        if (sub.equals("menu") || sub.equals("gui") || sub.equals("browse")) {
            if (s instanceof Player p) ReplayMenu.open(p);
            else Messages.send(s, "replay.replayviewer.replays-are-watched-in");
            return;
        }
        if (sub.equals("list")) {
            if (a.length <= 2 && s instanceof Player p) { ReplayMenu.open(p); return; }
            list(s, a.length > 2 ? a[2] : null);
            return;
        }
        if (sub.equals("find")) { list(s, a.length > 2 ? a[2] : null); return; }
        if (sub.equals("verify")) {
            if (a.length < 3) { Messages.send(s, "replay.replayviewer.h2020-replay-verify-gameid"); return; }
            for (String line : verifyReport(a[2])) send(s, line);
            if (a.length > 3) {
                Player v = findPlayer(a[3]);
                if (v == null) { send(s, Messages.get("replay.replayviewer.no-player", "p1", a[3])); return; }
                start(v, a[2], 4.0);
                Session ses = SESSIONS.get(v.getUuid());
                if (ses != null && a.length > 4 && a[4].equalsIgnoreCase("menu")) {
                    openPlayers(v, ses);
                    send(s, Messages.get("replay.replayviewer.player-menu-opened-for", "p1", v.getUsername()));
                }
                send(s, Messages.get("replay.replayviewer.session-started-for", "p1", v.getUsername()));
            }
            return;
        }
        if (!(s instanceof Player)) {
            boolean targeted = a.length > 4 && findPlayer(a[4]) != null;
            boolean boardOnly = a.length > 1 && a[1].equalsIgnoreCase("board");
            if (!targeted && !boardOnly) { Messages.send(s, "replay.replayviewer.replays-are-watched-in"); return; }
        }
        Player p = s instanceof Player pl ? pl : (a.length > 4 ? findPlayer(a[4]) : null);
        if (p == null && sub.equals("board")) p = a.length > 2 ? findPlayer(a[2]) : null;
        if (p == null) { send(s, Messages.get("replay.replayviewer.name-a-player-h2020", "p1", sub)); return; }
        if (sub.equals("stop")) { stop(p); return; }
        if (sub.equals("pause") || sub.equals("resume")) {
            Session ses = SESSIONS.get(p.getUuid());
            if (ses == null) { Messages.send(p, "replay.replayviewer.you-are-not-watching"); return; }
            if (sub.equals("pause") && !ses.paused) { ses.paused = true; ses.pausedFor = System.currentTimeMillis(); }
            if (sub.equals("resume") && ses.paused) {
                ses.paused = false;
                ses.startedAt += System.currentTimeMillis() - ses.pausedFor;
            }
            send(p, Messages.get("replay.state-line", "state",
                    ses.paused ? Messages.raw("replay.paused-lower") : Messages.raw("replay.resumed-lower")));
            return;
        }
        if (sub.equals("seek")) {
            Session ses = SESSIONS.get(p.getUuid());
            if (ses == null) { Messages.send(p, "replay.replayviewer.you-are-not-watching"); return; }
            double secs = a.length > 2 ? parse(a[2], 0) : 0;
            seek(ses, (long) (secs * 1000));
            send(p, Messages.get("replay.replayviewer.replay-at-s", "p1", (int) secs));
            return;
        }
        if (sub.equals("board")) {
            Player who = a.length > 2 ? findPlayer(a[2]) : p;
            if (who == null) { Messages.send(s, "replay.replayviewer.no-such-player"); return; }
            Session ses = SESSIONS.get(who.getUuid());
            if (ses == null || ses.boardLines.isEmpty()) {
                send(s, Messages.get("replay.replayviewer.no-sidebar-for", "p1", who.getUsername()));
                return;
            }
            send(s, Messages.get("replay.replayviewer.sidebar-of", "p1", who.getUsername(), "p2", ses.boardTitle));
            for (String e : ses.boardLines) send(s, Messages.get("replay.scoreboard-entry", "entry", e, "score", 0));
            return;
        }
        if (sub.equals("start")) {
            if (a.length < 3) { Messages.send(p, "replay.replayviewer.h2020-replay-start-gameid"); return; }
            double speed = a.length > 3 ? Math.max(0.25, Math.min(8, parse(a[3], 1))) : 1.0;
            Player who = a.length > 4 ? findPlayer(a[4]) : p;
            if (who == null) { send(p, Messages.get("replay.replayviewer.no-such-player", "p1", a[4])); return; }
            start(who, a[2], speed);
            return;
        }
        Messages.send(p, "replay.replayviewer.h2020-replay-list-start");
    }

    /** Parsed report lines for a recording, also used by the command and selftest. */
    public static List<String> verifyReport(String gameId) {
        List<String> out = new ArrayList<String>();
        File f = new File(Recorder.dir(), gameId + ".jsonl");
        if (!f.isFile()) {
            out.add("\u00a7cNo recording called " + gameId + ".");
            return out;
        }
        String map = null;
        String mode = null;
        int frames = 0, rows = 0, blockEvents = 0;
        long last = 0;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(f));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("{\"h\":")) {
                    map = field(line, "map");
                    mode = field(line, "type");
                    continue;
                }
                if (line.startsWith("{\"end\":")) continue;
                if (line.contains("\"b\":[")) blockEvents++;
                if (!line.contains("\"p\":[")) continue;
                frames++;
                last = (long) num(line, "t", last);
                if (rows == 0) rows = Math.max(1, line.substring(line.indexOf("\"p\":[") + 5)
                        .split(java.util.regex.Pattern.quote("],[")).length);
            }
        } catch (Throwable e) {
            out.add("\u00a7cUnreadable: " + e);
            return out;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        out.add(Messages.get("replay.replayviewer.replay-map-frames-players",
                "p1", gameId, "p2", map, "p3", frames, "p4", rows, "p5", blockEvents, "p6", (last / 1000)));
        out.add("mode=" + mode);
        return out;
    }

    private static void list(CommandSender s, String filter) {
        File dir = Recorder.dir();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null || files.length == 0) { Messages.send(s, "replay.replayviewer.no-recordings-yet"); return; }
        List<File> list = new ArrayList<File>();
        for (File f : files) if (f.getName().endsWith(".jsonl")) list.add(f);
        list.sort(new Comparator<File>() {
            @Override public int compare(File x, File y) { return Long.compare(y.lastModified(), x.lastModified()); }
        });
        int total = list.size();
        String want = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        List<String[]> rows = new ArrayList<String[]>();
        for (File f : list) {
            String id = f.getName().replace(".jsonl", "");
            String mode = "?";
            String mapName = null;
            int players = 0;
            try {
                BufferedReader r = new BufferedReader(new FileReader(f));
                try {
                    String head = r.readLine();
                    mode = modeName(field(head, "type"));
                    mapName = field(head, "map");
                    String line = r.readLine();
                    for (int i = 0; line != null && i < 2000 && players == 0; i++) {
                        int k = line.indexOf("\"p\":[");
                        if (k >= 0) players = countRoster(line.substring(k));
                        if (players == 0) line = r.readLine();
                    }
                } finally { r.close(); }
            } catch (Throwable ignored) { }
            String where = (mapName == null || mapName.isEmpty()) ? "" : " on " + mapName;
            String hay = (id + " " + mode + " " + familyOf(mode)).toLowerCase(Locale.ROOT);
            if (!want.isEmpty() && !hay.contains(want)) continue;
            rows.add(new String[]{id, mode + where, players <= 0 ? "?" : String.valueOf(players),
                    humanSize(f.length()), ago(f.lastModified())});
        }
        if (rows.isEmpty()) {
            send(s, "\u00a7cNo replays match \"" + filter + "\" (" + total + " recorded).");
            send(s, "\u00a77Try: \u00a7f/replay list bedwars\u00a77, skywars, duels, practice - or part of a game id.");
            return;
        }
        send(s, Messages.get("replay.replayviewer.recorded-games",
                "p1", want.isEmpty() ? rows.size() : rows.size() + "/" + total));
        if (!want.isEmpty()) send(s, "\u00a77filter: \u00a7f" + want);
        int shown = 0;
        for (String[] row : rows) {
            if (shown++ >= 20) { send(s, "\u00a77... " + (rows.size() - 20) + " more"); break; }
            send(s, "\u00a77 " + "\u00a7f" + row[0] + "\u00a77 - " + row[1]
                    + "\u00a78 (" + row[2] + " players, " + row[3] + ", " + row[4] + ")");
        }
        Messages.send(s, "replay.replayviewer.watch-one-with-h2020");
    }

    private static int countRoster(String from) {
        int i = from.indexOf('[');
        if (i < 0) return 0;
        int depth = 0, n = 0;
        for (int j = i; j < from.length(); j++) {
            char c = from.charAt(j);
            if (c == '[') { depth++; if (depth == 2) n++; }
            else if (c == ']') { depth--; if (depth == 0) break; }
        }
        return n;
    }

    private static void applyChat(Session ses, long t, Player p) {
        if (ses.chat.isEmpty()) return;
        if (t < ses.shownChatUpTo) {
            ses.chatIdx = 0;
            while (ses.chatIdx < ses.chat.size() && (Long) ses.chat.get(ses.chatIdx)[0] < t) ses.chatIdx++;
        }
        ses.shownChatUpTo = t;
        while (ses.chatIdx < ses.chat.size() && (Long) ses.chat.get(ses.chatIdx)[0] <= t) {
            Object[] row = ses.chat.get(ses.chatIdx++);
            String speaker = (String) row[1];
            String text = (String) row[2];
            String kind = (String) row[3];
            try {
                if ("server".equals(kind)) send(p, text);
                else if ("shout".equals(kind)) send(p, "\u00a7b[SHOUT] \u00a7f" + speaker + "\u00a77: " + text);
                else send(p, "\u00a7f" + speaker + "\u00a77: \u00a7f" + text);
            } catch (Throwable ignored) { }
        }
    }

    /** The JSON strings of one array field. */
    private static List<String> strings(String line, String key) {
        int start = line.indexOf(key);
        if (start < 0) return List.of();
        start += key.length();
        List<String> parts = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        boolean inStr = false;
        for (int i = start; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && inStr && i + 1 < line.length()) {
                char n = line.charAt(++i);
                cur.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n == 't' ? '\t' : n);
                continue;
            }
            if (c == '"') {
                if (inStr) { parts.add(cur.toString()); cur.setLength(0); }
                inStr = !inStr;
                continue;
            }
            if (!inStr) { if (c == ']') break; continue; }
            cur.append(c);
        }
        return parts;
    }

    private static Object[] parseChat(String line, long t) {
        List<String> parts = strings(line, "\"c\":[");
        if (parts.isEmpty()) return null;
        String speaker = parts.get(0);
        String text = parts.size() > 1 ? parts.get(1) : "";
        String kind = parts.size() > 2 ? parts.get(2) : "chat";
        return new Object[]{t, speaker, text, kind};
    }

    private static String familyOf(String mode) {
        String m = mode == null ? "" : mode.toLowerCase(Locale.ROOT);
        if (m.contains("bed")) return "bedwars";
        if (m.contains("sky")) return "skywars";
        if (m.contains("duel")) return "duels";
        if (m.contains("practice") || m.contains("prac")) return "practice";
        return m;
    }

    private static String humanSize(long bytes) {
        if (bytes >= 1024 * 1024) return String.format("%.1f MB", bytes / 1048576.0);
        if (bytes >= 1024) return (bytes / 1024) + " KB";
        return bytes + " B";
    }

    private static String ago(long millis) {
        long d = System.currentTimeMillis() - millis;
        if (d < 60_000L) return Math.max(1, d / 1000) + "s ago";
        if (d < 3_600_000L) return (d / 60_000L) + "m ago";
        if (d < 86_400_000L) return (d / 3_600_000L) + "h ago";
        return (d / 86_400_000L) + "d ago";
    }

    // ------------------------------------------------------------------------------------------------ playback

    private static void start(Player p, String gameId, double speed) {
        File f = new File(Recorder.dir(), gameId + ".jsonl");
        // the id is typed by players: a name in that folder, never a path
        if (!new File(gameId).getName().equals(gameId) || !f.isFile()) { send(p, Messages.get("replay.replayviewer.no-recording-called", "p1", gameId)); return; }
        stop(p);
        String mapName = null;
        String modeId = null;
        List<long[]> times = new ArrayList<long[]>();
        List<Map<String, double[]>> frames = new ArrayList<Map<String, double[]>>();
        List<Object[]> events = new ArrayList<Object[]>();
        List<Object[]> npcList = new ArrayList<Object[]>();
        List<Object[]> chatList = new ArrayList<Object[]>();
        List<long[]> blocks = new ArrayList<long[]>();
        Map<String, String> names = new LinkedHashMap<String, String>();
        Map<String, List<String>> skins = new HashMap<String, List<String>>();
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(f));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("{\"h\":")) {
                    mapName = field(line, "map");
                    modeId = field(line, "type");
                    String npcPart = between(line, "\"npcs\":[", "]");
                    if (npcPart != null && npcPart.contains("[")) {
                        for (String row : npcPart.split(java.util.regex.Pattern.quote("],["))) {
                            String[] c = row.replace("[", "").replace("]", "").split(",");
                            if (c.length < 4) continue;
                            Object[] ev = new Object[]{0L, "npc", c[0].replace("\"", ""),
                                    parse(c[1], 0), parse(c[2], 0), parse(c[3], 0),
                                    c.length > 5 ? c[5].replace("\"", "") : "",
                                    c.length > 4 ? parse(c[4], 0) : 0.0};
                            npcList.add(ev);
                        }
                    }
                    continue;
                }
                if (line.startsWith("{\"end\":")) continue;
                if (line.startsWith("{\"s\":[")) {
                    List<String> skin = strings(line, "\"s\":[");
                    if (skin.size() == 3) skins.put(skin.get(0), skin);
                    continue;
                }
                if (line.contains("\"c\":[")) {
                    long ct = (long) num(line, "t", 0);
                    Object[] row = parseChat(line, ct);
                    if (row != null) chatList.add(row);
                    continue;
                }
                if (line.contains("\"e\":[")) {
                    long et = (long) num(line, "t", 0);
                    String body = between(line, "\"e\":[", "]");
                    if (body == null) continue;
                    String[] c = body.split(",");
                    if (c.length < 1) continue;
                    Object[] ev = new Object[]{et, c[0].replace("\"", ""), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, ""};
                    for (int k = 1; k < c.length && k <= 6; k++) {
                        String v = c[k].replace("\"", "");
                        ev[k + 1] = parse(v, 0);
                    }
                    if (c.length > 7) ev[8] = c[7].replace("\"", "");
                    events.add(ev);
                    continue;
                }
                if (line.contains("\"b\":[")) {
                    long bt = (long) num(line, "t", 0);
                    int bi = line.indexOf("\"b\":[") + 5;
                    int be = line.indexOf(']', bi);
                    if (be < 0) continue;
                    String[] bc = line.substring(bi, be).split(",");
                    if (bc.length < 6) continue;
                    long[] ev = new long[8];
                    ev[0] = bt;
                    for (int k = 0; k < 6; k++) ev[1 + k] = (long) parse(bc[k], 0);
                    blocks.add(ev);
                    continue;
                }
                int pIdx = line.indexOf("\"p\":[");
                if (pIdx < 0) continue;
                long t = (long) num(line, "t", 0);
                String body = line.substring(pIdx + 5);
                if (body.endsWith("]}")) body = body.substring(0, body.length() - 1);
                String[] rows = body.contains("],[") ? body.split(java.util.regex.Pattern.quote("],[")) : new String[]{body};
                Map<String, double[]> fr = new HashMap<String, double[]>();
                for (String rowRaw : rows) {
                    String row = rowRaw.replace("[", "").replace("]", "");
                    String[] c = row.split(",");
                    if (c.length < 10) continue;
                    String nm = c[0].replace("\"", "");
                    if (names.getOrDefault(nm, "-").equals("-")) names.put(nm, c[1].replace("\"", ""));
                    double[] v = new double[13];
                    v[0] = parse(c[2], 0); v[1] = parse(c[3], 0); v[2] = parse(c[4], 0);
                    v[3] = parse(c[5], 0); v[4] = parse(c[6], 0); v[5] = parse(c[7], 20);
                    v[6] = parse(c[8], 0); v[7] = parse(c[9], 0);
                    for (int k = 0; k < 5; k++) v[8 + k] = c.length > 10 + k ? parse(c[10 + k], -1) : -1;
                    v[12] = c.length > 14 ? parse(c[14], 0) : 0;
                    fr.put(nm, v);
                }
                times.add(new long[]{t});
                frames.add(fr);
            }
        } catch (Throwable e) {
            send(p, Messages.get("replay.replayviewer.could-not-read-that", "p1", e));
            return;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        if (frames.isEmpty()) { Messages.send(p, "replay.replayviewer.that-recording-is-empty"); return; }

        Instance world = hostWorld(mapName, modeId);
        if (world == null) {
            send(p, Messages.get("replay.replayviewer.no-map-called-to", "p1", mapName));
            return;
        }
        double lift = 0;

        Session ses = new Session();
        ses.viewer = p;
        ses.gameId = gameId;
        ses.world = world;
        REPLAY_WORLDS.add(world);
        OWNED_WORLDS.add(world);
        ses.ownsWorld = true;
        ses.times = times;
        ses.frames = frames;
        ses.blocks = blocks;
        ses.events = events;
        ses.chat = chatList;
        ses.npcs.addAll(spawnNpcs(world, npcList));
        if (!npcList.isEmpty()) LOG.info("[replay] " + gameId + ": " + ses.npcs.size()
                + " static NPCs spawned of " + npcList.size() + " recorded");
        events.sort(new Comparator<Object[]>() {
            @Override public int compare(Object[] a, Object[] b) { return Long.compare((Long) a[0], (Long) b[0]); }
        });
        blocks.sort(new Comparator<long[]>() {
            @Override public int compare(long[] a, long[] b) { return Long.compare(a[0], b[0]); }
        });
        ses.speed = speed;
        for (Map.Entry<String, String> e2 : names.entrySet()) {
            String nm = e2.getKey();
            double[] first = null;
            for (Map<String, double[]> fr : frames) { first = fr.get(nm); if (first != null) break; }
            double[] v = first == null ? new double[]{0, 80, 0, 0, 0, 20, 0, 0} : first;
            Puppet pu = new Puppet();
            pu.name = nm;
            pu.team = e2.getValue();
            try {
                List<String> skin = skins.get(nm);
                pu.npc = new PacketNpc(world, nm, new Pos(v[0], v[1] + lift, v[2], (float) v[3], (float) v[4]),
                        skin == null ? null : skin.get(1), skin == null || skin.get(2).isEmpty() ? null : skin.get(2));
            } catch (Throwable t) {
                LOG.warning("[replay] puppet " + nm + " failed: " + t);
                continue;
            }
            ses.puppets.add(pu);
        }
        ses.lift = lift;
        ses.startedAt = ses.tickedAt = System.currentTimeMillis();
        try {
            BufferedReader hr = new BufferedReader(new FileReader(f));
            try {
                String head = hr.readLine();
                ses.mapName = field(head, "map");
                ses.typeName = modeName(field(head, "type"));
            } finally { hr.close(); }
        } catch (Throwable ignored) { }

        double[] first = null;
        for (Map<String, double[]> fr : frames) { if (!fr.isEmpty()) { first = fr.values().iterator().next(); break; } }
        double sx = first == null ? 0.5 : first[0], sz = first == null ? 0.5 : first[2], sy = first == null ? 90 : first[1];
        // out of a running game properly, not with its items into the lobby afterwards
        if (net.h2020.minestom.Lobby.gameOf(p) != null) net.h2020.minestom.Lobby.enterGame(p);
        ses.cameFromInstance = p.getInstance();
        ses.cameFrom = p.getPosition();
        ses.savedInv = copyInventory(p);
        ses.savedMode = p.getGameMode();
        ses.savedFlight = p.isAllowFlying();
        ses.savedHeld = p.getHeldSlot();
        p.setInstance(world, new Pos(sx, sy + 12, sz + 7, 0f, 55f)).join();
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlying(true);
        p.setFlying(true);
        giveControls(p, ses);
        replayBoard(p, ses);
        SESSIONS.put(p.getUuid(), ses);
        ReplayState.watching(p.getUuid(), true);

        send(p, Messages.get("replay.replayviewer.replaying-on-at-x", "p1", gameId, "p2", mapName,
                "p3", speed, "p4", ses.puppets.size(), "p5", (times.get(times.size() - 1)[0] / 1000)));
    }

    /** A fresh instance for the recorded map, or a generated practice arena for a drill recording. */
    private static Instance hostWorld(String mapName, String modeId) {
        if (modeId != null && modeId.startsWith("practice")) {
            GameModes.Mode mode = GameModes.byId(modeId);
            if (mode != null) {
                PracticeGame pg = new PracticeGame(mode);
                LOG.info("[replay] built a practice arena for " + modeId);
                return pg.instance();
            }
        }
        if (mapName == null || CATALOG == null) return null;
        MapInfo map = CATALOG.resolve(mapName);
        if (map == null && modeId != null && modeId.startsWith("practice")) {
            GameModes.Mode mode = GameModes.byId(modeId);
            if (mode != null) return new PracticeGame(mode).instance();
        }
        if (map == null) return null;
        try {
            InstanceContainer inst = MinecraftServer.getInstanceManager().createInstanceContainer();
            new Arena(map, inst, SLIME_ROOT);
            return inst;
        } catch (Throwable t) {
            LOG.warning("[replay] could not build world for " + mapName + ": " + t);
            return null;
        }
    }

    private static void publishHost(String gameId, boolean host) {
        if (gameId != null) ReplayState.setHost(gameId, host);
    }

    private static void replayBoard(Player p, Session ses) {
        ReplayStats.inc("replay.board");
        try {
            ScoreboardService sb = H2020.find(ScoreboardService.class);
            if (sb == null) return;
            long duration = ses.times.isEmpty() ? 0 : ses.times.get(ses.times.size() - 1)[0];
            long now = Math.max(0, Math.min(duration, position(ses)));
            List<String> lines = new ArrayList<String>();
            lines.add("\u00a77Game \u00a7f" + ses.gameId);
            lines.add("\u00a77Map \u00a7f" + (ses.mapName == null ? "?" : ses.mapName));
            lines.add("\u00a77Mode \u00a7f" + (ses.typeName == null ? "?" : ses.typeName));
            lines.add("");
            lines.add("\u00a77Time \u00a7f" + clock(now) + " \u00a77/ " + clock(duration));
            lines.add("\u00a77Speed \u00a7f" + ses.speed + "x");
            lines.add("\u00a77State " + (ses.paused ? "\u00a7cPaused" : "\u00a7aPlaying"));
            if (ses.follow != null) lines.add("\u00a77Following \u00a7f" + ses.follow);
            lines.add("");
            lines.add("\u00a78clock \u00a77speed   \u00a78paper \u00a77±10s");
            lines.add("\u00a78compass \u00a77players   \u00a78barrier \u00a77stop");
            ses.boardTitle = "\u00a7b\u00a7lREPLAY";
            ses.boardLines = lines;
            sb.setSidebar(p, ses.boardTitle, lines);
        } catch (Throwable ignored) { }
    }

    public static boolean isWatching(Player p) {
        return p != null && SESSIONS.containsKey(p.getUuid());
    }

    private static boolean lastStopClean = true;

    /** True when the last stop() reverted every block it changed (selftest check). */
    public static boolean lastStopClean() { return lastStopClean; }

    private static void stop(Player p) {
        Session ses = SESSIONS.remove(p.getUuid());
        ReplayState.watching(p.getUuid(), false);
        if (ses == null) return;
        boolean here = p.getInstance() == ses.world;
        clearScene(ses);
        try { if (here) giveInventoryBack(p, ses); } catch (Throwable ignored) { }
        try {
            ScoreboardService sb = H2020.find(ScoreboardService.class);
            if (sb != null) sb.clearSidebar(p);
        } catch (Throwable ignored) { }
        try {
            // whoever has gone somewhere else already stays there
            if (!here) LOG.fine("[replay] " + ses.gameId + ": the viewer has left");
            else if (LOBBY != null && LOBBY_SPAWN != null) net.h2020.minestom.Lobby.send(p);
            else if (ses.cameFromInstance != null && ses.cameFrom != null) p.setInstance(ses.cameFromInstance, ses.cameFrom).join();
        } catch (Throwable ignored) { }
        dropWorld(ses);
    }

    private static void clearScene(Session ses) {
        for (Puppet pu : ses.puppets) {
            try { pu.npc.hide(ses.viewer); pu.npc.remove(); } catch (Throwable ignored) { }
        }
        clearLive(ses);
        try { revertBlocks(ses); } catch (Throwable ignored) { }
        lastStopClean = ses.originals.isEmpty();
        for (Entity e : ses.npcs) { try { e.remove(); } catch (Throwable ignored) { } }
        ses.npcs.clear();
    }

    private static void dropWorld(Session ses) {
        if (ses.world != null) {
            REPLAY_WORLDS.remove(ses.world);
            if (ses.ownsWorld) {
                if (!ses.world.getPlayers().isEmpty()) {
                    // still on the way out: a world with somebody in it cannot be removed
                    REPLAY_WORLDS.add(ses.world);
                    MinecraftServer.getSchedulerManager().buildTask(() -> dropWorld(ses))
                            .delay(net.minestom.server.timer.TaskSchedule.tick(10)).schedule();
                    return;
                }
                ses.ownsWorld = false;
                OWNED_WORLDS.remove(ses.world);
                try { MinecraftServer.getInstanceManager().unregisterInstance(ses.world); } catch (Throwable ignored) { }
            }
        }
    }

    public static void stopViewer(Player p) { stop(p); }

    private static void actionBar(Player p, String legacy) {
        try { p.sendActionBar(Messages.component(legacy)); } catch (Throwable ignored) { }
    }

    private static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static void giveControls(Player p, Session ses) {
        p.getInventory().clear();
        p.getInventory().setItemStack(0, new ItemBuilder(Material.COMPASS)
                .name("\u00a7bReplay players")
                .lore("\u00a77Right click: pick a player to follow",
                        "\u00a77Left click: free camera")
                .build());
        p.getInventory().setItemStack(1, new ItemBuilder(Material.CLOCK)
                .name("\u00a7eSpeed: " + speedName(ses))
                .lore("\u00a77Right click to cycle 0.25x - 8x")
                .build());
        p.getInventory().setItemStack(3, new ItemBuilder(Material.PAPER)
                .name("\u00a76Back 10s")
                .lore("\u00a77Right click: jump back ten seconds")
                .build());
        p.getInventory().setItemStack(5, new ItemBuilder(Material.PAPER)
                .name("\u00a76Forward 10s")
                .lore("\u00a77Right click: jump forward ten seconds")
                .build());
        p.getInventory().setItemStack(4, new ItemBuilder(Material.SLIME_BALL)
                .name("\u00a7aPause / resume")
                .build());
        p.getInventory().setItemStack(8, new ItemBuilder(Material.BARRIER)
                .name("\u00a7cStop replay")
                .build());
    }

    private static String speedName(Session ses) { return ses.speed + "x"; }

    private static ItemStack[] copyInventory(Player p) {
        int size = p.getInventory().getSize();
        ItemStack[] out = new ItemStack[size];
        for (int i = 0; i < size; i++) out[i] = p.getInventory().getItemStack(i);
        return out;
    }

    private static void giveInventoryBack(Player p, Session ses) {
        p.getInventory().clear();
        if (ses.savedInv != null) {
            int n = Math.min(ses.savedInv.length, p.getInventory().getSize());
            for (int i = 0; i < n; i++) if (ses.savedInv[i] != null) p.getInventory().setItemStack(i, ses.savedInv[i]);
        }
        p.setGameMode(ses.savedMode == null ? GameMode.SURVIVAL : ses.savedMode);
        p.setAllowFlying(ses.savedFlight);
        if (!ses.savedFlight) p.setFlying(false);
        p.setHeldItemSlot(ses.savedHeld);
    }

    private static void chatDump(CommandSender s, String gameId) {
        File f = new File(Recorder.dir(), gameId + ".jsonl");
        if (!f.isFile()) { send(s, "\u00a7cNo recording called " + gameId); return; }
        int n = 0;
        try {
            BufferedReader r = new BufferedReader(new FileReader(f));
            String line;
            List<Object[]> rows = new ArrayList<Object[]>();
            while ((line = r.readLine()) != null) {
                if (!line.contains("\"c\":[")) continue;
                Object[] row = parseChat(line, (long) num(line, "t", 0));
                if (row != null) rows.add(row);
            }
            r.close();
            send(s, "\u00a76" + gameId + "\u00a77: " + rows.size() + " chat line(s)");
            for (Object[] row : rows) {
                long t = (Long) row[0];
                String who = (String) row[1];
                String text = (String) row[2];
                String kind = (String) row[3];
                send(s, "\u00a78  " + clock(t) + " \u00a77[" + kind + "] "
                        + (who.isEmpty() ? "" : "\u00a7f" + who + ": ") + "\u00a77" + text);
                if (++n >= 40) { send(s, "\u00a78  ..."); break; }
            }
            if (rows.isEmpty()) send(s, "\u00a77  (this recording predates chat capture)");
        } catch (Throwable t) {
            send(s, "\u00a7ccould not read it: " + t);
        }
    }

    private static void openPlayers(Player p, Session ses) {
        Menu menu = new Menu("\u00a78Replay players", 6);
        int slot = 0;
        for (final Puppet pu : ses.puppets) {
            if (slot >= 53) break;
            menu.set(slot++, head(pu.name, teamColor(pu.team) + pu.name,
                    "\u00a77Team " + pu.team, "", "\u00a7eClick to follow"), (Player who, boolean right) -> {
                Session s2 = SESSIONS.get(who.getUuid());
                if (s2 != null) s2.follow = pu.name;
                who.closeInventory();
                send(who, Messages.get("replay.replayviewer.following", "p1", pu.name));
            });
        }
        menu.set(53, new ItemBuilder(Material.ARROW).name("\u00a77Free camera").build(),
                (Player who, boolean right) -> {
            Session s2 = SESSIONS.get(who.getUuid());
            if (s2 != null) s2.follow = null;
            who.closeInventory();
        });
        menu.open(p);
    }

    private static ItemStack head(String owner, String name, String... lore) {
        return new ItemBuilder(Material.PLAYER_HEAD).name(name).lore(lore).build();
    }

    public static void openBrowser(Player p) { ReplayMenu.open(p); }

    private static TeamColor nameColor(String team) {
        return switch (team == null ? "" : team.toUpperCase(Locale.ROOT)) {
            case "RED" -> TeamColor.RED;
            case "BLUE" -> TeamColor.BLUE;
            case "GREEN" -> TeamColor.GREEN;
            case "YELLOW" -> TeamColor.YELLOW;
            case "AQUA" -> TeamColor.AQUA;
            case "PINK" -> TeamColor.LIGHT_PURPLE;
            case "GRAY" -> TeamColor.DARK_GRAY;
            default -> TeamColor.WHITE;
        };
    }

    private static String teamColor(String team) {
        if (team == null) return "\u00a7f";
        try {
            return switch (team.toUpperCase(Locale.ROOT)) {
                case "RED" -> "\u00a7c";
                case "BLUE" -> "\u00a79";
                case "GREEN" -> "\u00a7a";
                case "YELLOW" -> "\u00a7e";
                case "AQUA" -> "\u00a7b";
                case "PINK" -> "\u00a7d";
                case "GRAY" -> "\u00a78";
                default -> "\u00a7f";
            };
        } catch (Throwable t) { return "\u00a7f"; }
    }

    private static void ensureLoaded(Instance w, int x, int z) {
        if (w instanceof InstanceContainer ic) {
            try { ic.loadChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16)).join(); } catch (Throwable ignored) { }
        }
    }

    private static void revertBlocks(Session ses) {
        Instance w = ses.world;
        if (w == null) return;
        for (Map.Entry<String, Block> e : ses.originals.entrySet()) {
            String[] p = e.getKey().split(",");
            try {
                int x = Integer.parseInt(p[0]), y = Integer.parseInt(p[1]), z = Integer.parseInt(p[2]);
                ensureLoaded(w, x, z);
                w.setBlock(x, y, z, e.getValue());
            } catch (Throwable ignored) { }
        }
        ses.originals.clear();
        ses.blockIdx = 0;
        ses.appliedT = -1;
    }

    private static void applyBlocks(Session ses, long t, Player p) {
        if (ses.blocks.isEmpty()) return;
        if (t < ses.appliedT) revertBlocks(ses);
        Instance w = ses.world;
        while (ses.blockIdx < ses.blocks.size() && ses.blocks.get(ses.blockIdx)[0] <= t) {
            long[] ev = ses.blocks.get(ses.blockIdx++);
            int x = (int) ev[1], y = (int) ev[2], z = (int) ev[3];
            int id = (int) ev[4], data = (int) ev[5], old = (int) ev[6];
            String key = x + "," + y + "," + z;
            try {
                ensureLoaded(w, x, z);
                if (!ses.originals.containsKey(key)) ses.originals.put(key, w.getBlock(x, y, z));
                Block target = id == 0 ? Block.AIR : LegacyIds.blockFromLegacy(id, data);
                w.setBlock(x, y, z, target);
                if (id == 0 && ses.breaking.remove(key) != null) crack(p, key, -1);
                // silent: what a seek passes all at once, and blocks taken away without a player breaking them
                if (t - ev[0] < 1000 && (id != 0 || old != 0))
                    playSound(p, blockSound(id == 0 ? old : id, id != 0), x + 0.5, y + 0.5, z + 0.5, 0.7f, 1f);
                ses.blocksApplied++;
            } catch (Throwable err) {
                ses.blockErrors++;
            }
        }
        ses.appliedT = t;
    }

    private static String blockSound(int id, boolean place) {
        if (id == 35 || id == 159) return place ? "minecraft:block.wool.place" : "minecraft:block.wool.break";
        if (id == 20 || id == 95 || id == 102) return place ? "minecraft:block.glass.place" : "minecraft:block.glass.break";
        if (id == 24 || id == 98) return "minecraft:block.stone.step";
        if (id == 5 || id == 17 || id == 25) return "minecraft:block.wood.step";
        return place ? "minecraft:block.stone.place" : "minecraft:block.stone.break";
    }

    private static void playSound(Player p, String key, double x, double y, double z, float volume, float pitch) {
        if (p == null) return;
        try {
            p.playSound(Sound.sound(Key.key(key), Sound.Source.MASTER, volume, pitch), x, y, z);
        } catch (Throwable ignored) { }
    }

    private static void applyEvents(Session ses, long t, Player p) {
        if (t < ses.appliedEventT) clearLive(ses);
        while (ses.eventIdx < ses.events.size() && (Long) ses.events.get(ses.eventIdx)[0] <= t) {
            Object[] ev = ses.events.get(ses.eventIdx++);
            String kind = (String) ev[1];
            double x = (Double) ev[2], y = (Double) ev[3], z = (Double) ev[4];
            double a = (Double) ev[5], b = (Double) ev[6], c = (Double) ev[7];
            Pos at = new Pos(x, y, z);
            try {
                if (kind.equals("p")) {
                    String typeName = ((String) ev[8]).toLowerCase(Locale.ROOT);
                    EntityType type = EntityType.fromKey("minecraft:" + typeName);
                    if (type == null) type = EntityType.ARROW;
                    Entity e = new Entity(type);
                    e.setAerodynamics(new Aerodynamics(type == EntityType.FIREBALL ? 0
                            : type == EntityType.ARROW ? 0.05 : 0.03, 0.99, 0.99));
                    e.setInstance(ses.world, at).join();
                    e.setVelocity(new Vec(a, b, c).mul(ServerFlag.SERVER_TICKS_PER_SECOND));
                    e.scheduleRemove(Duration.ofSeconds(5));
                    ses.live.put(ses.nextLive++, e);
                    playSound(p, type == EntityType.ENDER_PEARL ? "minecraft:entity.enderman.teleport"
                            : "minecraft:entity.arrow.shoot", x, y, z, 1f, 1f);
                } else if (kind.equals("ph")) {
                    removeNearest(ses, at, 4.0, true);
                    p.sendPacket(new ParticlePacket(Particle.CRIT, at, new Vec(0.2, 0.2, 0.2), 0f, 6));
                } else if (kind.equals("i")) {
                    ItemStack item = LegacyIds.itemFromPacked(((int) a) * 100 + (int) b, 0);
                    ItemEntity ie = new ItemEntity(item);
                    ie.setPickable(false);
                    ie.setInstance(ses.world, at).join();
                    ie.setVelocity(new Vec(0, 0.1, 0));
                    ses.live.put(ses.nextLive++, ie);
                } else if (kind.equals("ir")) {
                    removeNearest(ses, at, 2.5, false);
                } else if (kind.equals("br")) {
                    long ticks = (long) Math.max(4, a);
                    ses.breaking.put((int) x + "," + (int) y + "," + (int) z, new long[]{t, t + ticks * 50, -1});
                } else if (kind.equals("x")) {
                    p.sendPacket(new ParticlePacket(Particle.EXPLOSION, at, Vec.ZERO, 0f, 1));
                    playSound(p, "minecraft:entity.generic.explode", x, y, z, 1.2f, 1f);
                }
            } catch (Throwable ignored) { }
        }
        for (java.util.Iterator<Map.Entry<String, long[]>> it = ses.breaking.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, long[]> e = it.next();
            long[] span = e.getValue();
            if (t > span[1]) {
                crack(p, e.getKey(), -1);
                it.remove();
                continue;
            }
            long stage = Math.min(9, Math.max(0, (t - span[0]) * 10 / Math.max(1, span[1] - span[0])));
            if (stage != span[2]) crack(p, e.getKey(), (int) stage);
            span[2] = stage;
        }
        ses.appliedEventT = t;
    }

    /** The crack overlay on a block, 0 to 9; -1 takes it off. */
    private static void crack(Player p, String key, int stage) {
        String[] at = key.split(",");
        p.sendPacket(new BlockBreakAnimationPacket(1_000_000_000 + (key.hashCode() & 0xFFFFFF), new BlockVec(
                Integer.parseInt(at[0]), Integer.parseInt(at[1]), Integer.parseInt(at[2])), (byte) stage));
    }

    private static void removeNearest(Session ses, Pos at, double radius, boolean projectile) {
        Integer bestKey = null;
        double best = radius * radius;
        for (Map.Entry<Integer, Entity> e : ses.live.entrySet()) {
            Entity en = e.getValue();
            if (en.isRemoved()) continue;
            boolean isItem = en instanceof ItemEntity;
            if (projectile == isItem) continue;
            double d = en.getPosition().distanceSquared(at);
            if (d < best) { best = d; bestKey = e.getKey(); }
        }
        if (bestKey == null) return;
        Entity en = ses.live.remove(bestKey);
        try { if (en != null) en.remove(); } catch (Throwable ignored) { }
    }

    private static void clearLive(Session ses) {
        for (Entity e : ses.live.values()) { try { e.remove(); } catch (Throwable ignored) { } }
        ses.live.clear();
        ses.eventIdx = 0;
        ses.appliedEventT = -1;
        for (String key : ses.breaking.keySet()) crack(ses.viewer, key, -1);
        ses.breaking.clear();
    }

    /** Where the playback clock stands, in recording time. */
    private static long position(Session ses) {
        return (long) (((ses.paused ? ses.pausedFor : System.currentTimeMillis()) - ses.startedAt) * ses.speed);
    }

    /** A server that stalls, as it does while the world loads, holds the clock: nothing recorded goes by unseen. */
    private static void holdWhileLate(Session ses) {
        long now = System.currentTimeMillis(), late = now - ses.tickedAt - 50;
        ses.tickedAt = now;
        if (late > 100 && !ses.paused) ses.startedAt += late;
    }

    private static void setPosition(Session ses, long t) {
        ses.startedAt = (ses.paused ? ses.pausedFor : System.currentTimeMillis()) - (long) (t / ses.speed);
    }

    private static void seek(Session ses, long t) {
        long duration = ses.times.get(ses.times.size() - 1)[0];
        long target = Math.max(0, Math.min(duration, t));
        setPosition(ses, target);
        ses.idx = -1;
        clearLive(ses);
        int lo = 0, hi = ses.events.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (((Long) ses.events.get(mid)[0]) < target) lo = mid + 1;
            else hi = mid;
        }
        ses.eventIdx = lo;
        ses.stateIdx = 0;
        reseedState(ses, target);
        if (ses.paused) ses.forceTick = true;
    }

    private static void reseedState(Session ses, long target) {
        int upto = indexAt(ses, target);
        for (Puppet pu : ses.puppets) Arrays.fill(pu.worn, Integer.MIN_VALUE);
        Map<String, Puppet> byName = new HashMap<String, Puppet>();
        for (Puppet pu : ses.puppets) byName.put(pu.name, pu);
        for (int i = 0; i < upto && i < ses.frames.size(); i++) {
            Map<String, double[]> fr = ses.frames.get(i);
            for (Map.Entry<String, double[]> e : fr.entrySet()) {
                Puppet pu = byName.get(e.getKey());
                if (pu == null) continue;
                double[] v = e.getValue();
                if (v.length < 13) continue;
                int[] eq = {(int) v[7], (int) v[11], (int) v[10], (int) v[9], (int) v[8]};
                for (int slot = 0; slot < 5; slot++) if (eq[slot] >= 0) pu.worn[slot] = eq[slot];
            }
        }
        ses.forceEquipment = true;
    }

    private static int indexAt(Session ses, long t) {
        for (int i = 0; i < ses.times.size(); i++) if (ses.times.get(i)[0] >= t) return i;
        return ses.times.size() - 1;
    }

    /** One tick of the playback clock; scheduled every server tick and callable directly by the selftest. */
    public static void tickForTest() { tick(); }

    private static synchronized void tick() {
        if (SESSIONS.isEmpty()) return;
        for (Map.Entry<UUID, Session> e : new ArrayList<Map.Entry<UUID, Session>>(SESSIONS.entrySet())) {
            Session ses = e.getValue();
            Player p = ses.viewer;
            if (p == null || p.isRemoved()) p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(e.getKey());
            if (p == null || p.isRemoved()) {
                SESSIONS.remove(e.getKey());
                ReplayState.watching(e.getKey(), false);
                clearScene(ses);
                dropWorld(ses);
                continue;
            }
            ses.viewer = p;
            if (p.getInstance() != ses.world) { stop(p); continue; }
            holdWhileLate(ses);
            if (ses.paused && !ses.forceTick) continue;
            long t = position(ses);
            if (t > ses.times.get(ses.times.size() - 1)[0] && ses.idx >= ses.frames.size() - 1) {
                LOG.info("[replay] " + ses.gameId + " finished: " + ses.blocksApplied + " blocks, "
                        + ses.blockErrors + " errors");
                send(p, Messages.get("replay.finished", "blocks", ses.blocksApplied,
                        "failed", ses.blockErrors > 0
                                ? Messages.get("replay.finished-failed", "failed", ses.blockErrors) : ""));
                stop(p);
                continue;
            }
            if (ses.follow != null) {
                for (Puppet pu : ses.puppets) {
                    if (!pu.name.equals(ses.follow)) continue;
                    double[] cur = null;
                    for (int back = ses.idx; back >= 0; back--) {
                        cur = ses.frames.get(back).get(pu.name);
                        if (cur != null) break;
                    }
                    if (cur != null) {
                        p.teleport(new Pos(cur[0], cur[1] + ses.lift + 3.2, cur[2], (float) cur[3], 35f));
                        if (!p.isAllowFlying()) p.setAllowFlying(true);
                        if (!p.isFlying()) p.setFlying(true);
                    }
                    break;
                }
            }
            applyBlocks(ses, t, p);
            applyEvents(ses, t, p);
            applyChat(ses, t, p);
            if (ses.ticks++ % 5 == 0) {
                long total = ses.times.get(ses.times.size() - 1)[0];
                actionBar(p, "\u00a77" + clock(Math.min(t, total)) + "\u00a78 / "
                        + "\u00a77" + clock(total) + "\u00a78  "
                        + "\u00a7e" + ses.speed + "x"
                        + (ses.paused ? "\u00a7c  paused" : "")
                        + (ses.follow != null ? "\u00a7b  " + ses.follow : ""));
            }
            int idx = indexAt(ses, t);
            // a late tick is followed by a quick one: that one shows the next frame, instead of the late one leaving it out
            if (ses.speed <= 1 && ses.idx >= 0 && idx > ses.idx && idx - ses.idx <= 6) idx = ses.idx + 1;
            if (idx == ses.idx) continue;
            int from = ses.idx < 0 ? idx : Math.min(idx, ses.idx + 1);
            ses.idx = idx;
            Map<String, double[]> frame = ses.frames.get(idx);
            for (Puppet pu : ses.puppets) {
                double[] v = frame.get(pu.name);
                boolean dead = v == null || v[5] <= 0;      // dead, out of the game, or gone from it
                if (dead && pu.visible) { pu.npc.hide(p); pu.visible = false; continue; }
                if (!dead && !pu.visible) {
                    pu.npc.show(p);
                    pu.visible = true;
                    pu.worn = new int[]{-1, -1, -1, -1, -1};
                    pu.sneakState = -1;
                    pu.invisible = false;
                    pu.label = null;
                    Arrays.fill(pu.worn, Integer.MIN_VALUE);
                }
                if (dead) continue;
                pu.npc.moveTo(p, v[0], v[1] + ses.lift, v[2], (float) v[3], (float) v[4]);
                int[] eq = {-1, -1, -1, -1, -1};
                int flags = (int) v[12] & 8;
                for (int i = from; i <= idx; i++) {     // at speed, frames are skipped: what happened in them is not
                    double[] f = ses.frames.get(i).get(pu.name);
                    if (f == null) continue;
                    for (int slot = 0; slot < 5; slot++) {
                        int packed = (int) f[slot == 0 ? 7 : 12 - slot];
                        if (packed >= 0) eq[slot] = packed;
                    }
                    flags |= (int) f[12] & 7;
                }
                if (ses.forceEquipment) {
                    for (int slot = 0; slot < 5; slot++)
                        if (pu.worn[slot] != Integer.MIN_VALUE) pu.npc.setEquipment(p, slot, pu.worn[slot]);
                }
                for (int slot = 0; slot < 5; slot++) {
                    int packed = eq[slot];
                    if (packed < 0) continue;
                    if (packed == pu.worn[slot] && !ses.forceEquipment) continue;
                    pu.worn[slot] = packed;
                    pu.npc.setEquipment(p, slot, packed);
                }
                boolean invis = (flags & 8) != 0;
                if (invis != pu.invisible) { pu.invisible = invis; pu.npc.setInvisible(p, invis); }
                int sneak = (int) v[6];
                if (sneak != pu.sneakState) {
                    pu.sneakState = sneak;
                    pu.npc.setSneaking(p, sneak != 0);
                }
                if ((flags & 2) != 0) {
                    pu.npc.animate(p, 1);
                    playSound(p, "minecraft:entity.player.hurt", v[0], v[1], v[2], 1f, 1f);
                }
                if ((flags & 4) != 0) playSound(p, "minecraft:entity.generic.eat", v[0], v[1], v[2], 1f, 1f);
                if ((flags & 1) != 0) pu.npc.animate(p, 0);
                int hpNow = (int) Math.max(0, Math.min(20, v[5]));
                String label = (hpNow > 10 ? " \u00a7a" : " \u00a76") + hpNow + "\u00a7c\u2764";
                if (!label.equals(pu.label)) { pu.label = label; pu.npc.setLabel(p, nameColor(pu.team), label); }
            }
            ses.forceTick = false;
            ses.forceEquipment = false;
            if (ses.ticks % 5 == 0) replayBoard(p, ses);
        }
    }

    // ------------------------------------------------------------------------------------------------ parsing

    private static String between(String line, String open, String close) {
        int i = line.indexOf(open);
        if (i < 0) return null;
        int j = i + open.length();
        int end = line.lastIndexOf(close);
        if (end <= j) return null;
        return line.substring(j, end);
    }

    private static void sign(Instance w, Pos at, String text, List<Entity> out) {
        if (text == null || text.isEmpty()) return;
        try {
            Entity stand = new Entity(EntityType.ARMOR_STAND);
            stand.setNoGravity(true);
            stand.setInvisible(true);
            stand.setCustomName(Messages.component(text));
            stand.setCustomNameVisible(true);
            stand.setInstance(w, at).join();
            out.add(stand);
        } catch (Throwable ignored) { }
    }

    /** Static entities recorded in the game world (shops, generators, decorations) come back as real entities. */
    private static List<Entity> spawnNpcs(Instance w, List<Object[]> list) {
        List<Entity> out = new ArrayList<Entity>();
        // recordings made here list the shop's own floating text; Bukkit ones only name the keeper
        boolean signed = false;
        for (Object[] e : list) signed |= "ARMOR_STAND".equals(e[2]) && String.valueOf(e[6]).contains("RIGHT CLICK");
        for (Object[] e : list) {
            try {
                String kindName = (String) e[2];
                String labelField = e.length > 6 && e[6] != null ? (String) e[6] : "";
                boolean legacyShop = "VILLAGER".equals(kindName) && !labelField.isEmpty();
                boolean shop = "SHOP".equals(kindName) || (legacyShop && !labelField.toLowerCase(Locale.ROOT).contains("upgrade"));
                boolean upgrades = "UPGRADES".equals(kindName)
                        || (legacyShop && labelField.toLowerCase(Locale.ROOT).contains("upgrade"));
                EntityType type;
                if (shop || upgrades) type = EntityType.VILLAGER;
                else {
                    type = EntityType.fromKey("minecraft:" + kindName.toLowerCase(Locale.ROOT));
                    if (type == null) type = EntityType.VILLAGER;
                }
                Pos at = new Pos((Double) e[3], (Double) e[4], (Double) e[5], ((Double) e[7]).floatValue(), 0f);
                Entity spawned = new Entity(type);
                spawned.setNoGravity(true);
                spawned.setSilent(true);
                String label = e.length > 6 && e[6] != null ? (String) e[6] : "";
                if (spawned.getEntityType() == EntityType.ARMOR_STAND) spawned.setInvisible(true);
                if (spawned.getEntityMeta() instanceof BlockDisplayMeta display) {
                    Block shown = label.isEmpty() ? null : Block.fromKey(label);
                    if (shown == null) continue;
                    display.setBlockState(shown);
                } else if (!label.isEmpty() && !(shop || upgrades)) {
                    spawned.setCustomName(Messages.component(label));
                    spawned.setCustomNameVisible(true);
                }
                spawned.setInstance(w, at).join();
                if ((shop || upgrades) && !signed) {
                    sign(w, at.add(0, 2.55, 0), label, out);
                    sign(w, at.add(0, 2.25, 0), "\u00a7e\u00a7lRIGHT CLICK", out);
                }
                out.add(spawned);
            } catch (Throwable ignored) { }
        }
        return out;
    }

    public static String modeNamePublic(String id) { return modeName(id); }

    public static void startFromMenu(Player p, String gameId) { start(p, gameId, 1.0); }

    private static String modeName(String id) {
        if (id == null) return "?";
        net.h2020.api.game.GameMode mode = net.h2020.api.game.GameModes.byId(id);
        if (mode != null) return net.h2020.api.game.GameModes.display(mode).name;
        switch (id) {
            case "bedwars_eight_one": return "Bed Wars Solo";
            case "bedwars_eight_two": return "Bed Wars Doubles";
            case "bedwars_four_three": return "Bed Wars 3v3v3v3";
            case "bedwars_four_four": return "Bed Wars 4v4v4v4";
            case "bedwars_two_two": return "Bed Wars Doubles (4 teams)";
            case "skywars_solo": return "SkyWars Solo";
            case "skywars_team": return "SkyWars Team";
            default: return id;
        }
    }

    private static String field(String line, String key) {
        if (line == null) return null;
        String k = "\"" + key + "\":\"";
        int i = line.indexOf(k);
        if (i < 0) return null;
        int j = i + k.length();
        int end = line.indexOf('"', j);
        return end < 0 ? null : line.substring(j, end);
    }

    private static double num(String line, String key, double def) {
        String k = "\"" + key + "\":";
        int i = line.indexOf(k);
        if (i < 0) return def;
        int j = i + k.length();
        int end = j;
        while (end < line.length() && "-0123456789.".indexOf(line.charAt(end)) >= 0) end++;
        try { return Double.parseDouble(line.substring(j, end)); } catch (Throwable t) { return def; }
    }

    private static double parse(String v, double def) {
        try { return Double.parseDouble(v.trim()); } catch (Throwable t) { return def; }
    }

    private static Player findPlayer(String name) {
        if (name == null) return null;
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name);
        if (p != null) return p;
        for (Player online : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (online.getUsername().equalsIgnoreCase(name)) return online;
        return null;
    }

    private static void send(CommandSender s, String legacy) {
        if (s != null) s.sendMessage(Messages.component(legacy));
    }

    /** Headless selftest hook: session info for a viewer. */
    public static String sessionInfo(UUID viewer) {
        Session ses = SESSIONS.get(viewer);
        if (ses == null) return "none";
        return "game=" + ses.gameId + " puppets=" + ses.puppets.size() + " blocks=" + ses.blocksApplied
                + " chat=" + ses.chat.size() + " world=" + (ses.world != null);
    }

    /** Headless test hook: where playback stands in recording time, or -1. */
    public static long sessionPosition(UUID viewer) {
        Session ses = SESSIONS.get(viewer);
        return ses == null ? -1 : position(ses);
    }

    public static Instance sessionWorld(UUID viewer) {
        Session ses = SESSIONS.get(viewer);
        return ses == null ? null : ses.world;
    }

    public static int sessionBlocksApplied(UUID viewer) {
        Session ses = SESSIONS.get(viewer);
        return ses == null ? -1 : (int) ses.blocksApplied;
    }
}
