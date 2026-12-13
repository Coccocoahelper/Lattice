package net.h2020.replay;

import net.h2020.api.stats.CombatStats;
import net.h2020.api.H2020;
import net.h2020.api.map.MapService;
import net.h2020.api.map.MapTemplate;
import net.h2020.api.npc.PacketNpc;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plays a recorded game back: a fresh copy of the same map, one player-shaped puppet per recorded player, moving ten
 * times a second exactly where they moved when it happened.
 * <p>
 * {@code /h2020 replay list}, {@code /h2020 replay start <id> [speed]}, {@code pause}, {@code resume}, {@code seek
 * <seconds>}, {@code stop}. The puppet is a packet NPC (no entity in the world, no AI, no tick cost), so a replay is
 * just movement packets - it looks like the match and costs nothing.
 * <p>
 * The world is deliberately never unloaded: WindSpigot can race a world unload against its own world ticker, and a
 * spectator feature is not worth a crash. Cinema worlds are reused per map name.
 */
public final class ReplayViewer implements org.bukkit.event.Listener {
    private static final Map<UUID, Session> SESSIONS = new HashMap<UUID, Session>();
    /** One kept-alive game per map name, purely as a world for replaying that map. */
    private static final Map<String, net.h2020.api.game.Game> HOSTS = new HashMap<String, net.h2020.api.game.Game>();
    private static JavaPlugin plugin;
    private static Task task;

    private ReplayViewer() {}

    /** One recorded player in the replay. */
    private static final class Puppet {
        String name, team;
        PacketNpc npc;
        boolean visible;
        int[] worn = new int[]{-1, -1, -1, -1, -1};
        int sneakState = -1;
        boolean invisible;
        /** True when the recording says this player was dead at the file position. */
        boolean dead;
        String label;
    }

    private static final class Session {
        String gameId;
        String mapName, typeName;
        World world;
        boolean ownsWorld;   // true when the world was spawned for this replay and has to be handed back
        List<long[]> times = new ArrayList<long[]>();
        List<Map<String, double[]>> frames = new ArrayList<Map<String, double[]>>();
        List<Object[]> events = new ArrayList<Object[]>();
        List<Puppet> puppets = new ArrayList<Puppet>();
        int idx;
        double speed = 1.0;
        boolean paused;
        long pausedFor;
        long startedAt;
        long lastT;
        org.bukkit.Location cameFrom;
        double lift;
        List<long[]> blocks = new ArrayList<long[]>();
        // (npc list lives in the parse step, not on the session)
        int blockIdx;
        /** Set after a seek: the next frame must apply every equipment slot, even unchanged ones. */
        boolean forceEquipment;
        /** How far the state fold has consumed the frame list; reset by a seek. */
        int stateIdx;
        long appliedT = -1;
        Map<String, int[]> originals = new HashMap<String, int[]>();   // what the world looked like before we touched it
        int blockErrors;
        long ticks;
        int eventIdx;
        long appliedEventT = -1;
        /** Chat and server lines, in recorded order: {t, speaker, text, kind}. Replayed as the clock passes them. */
        List<Object[]> chat = new ArrayList<Object[]>();
        int chatIdx;
        /** The chat the viewer has already been shown, so a seek does not replay the whole match into their chat. */
        long shownChatUpTo = -1;
        /** A seek happened while paused: apply exactly one frame so the scene matches the new position. */
        boolean forceTick;
        Map<Integer, org.bukkit.entity.Entity> live = new HashMap<Integer, org.bukkit.entity.Entity>();
        int nextLive = 1;
        Map<String, long[]> breaking = new HashMap<String, long[]>();   // "x,y,z" -> {start, end}
        List<org.bukkit.entity.Entity> npcs = new ArrayList<org.bukkit.entity.Entity>();
        long blocksApplied;
        String follow;                       // puppet name the camera tracks (null = free look)
        org.bukkit.inventory.ItemStack[] savedInv;
        org.bukkit.GameMode savedMode;
        boolean savedFlight;
    }

    public static void install(JavaPlugin p) {
        plugin = p;
        task = new Task();
        Bukkit.getScheduler().runTaskTimer(p, task, 20L, 1L);
        Bukkit.getPluginManager().registerEvents(new Controls(), p);
        // the shop keepers in a replay are scenery; this is what stops them opening a menu
        Bukkit.getPluginManager().registerEvents(new ReplayViewer(), p);
        net.h2020.api.H2020.register(net.h2020.api.game.ReplayService.class, new net.h2020.api.game.ReplayService() {
            @Override public void openBrowser(Player who) { ReplayViewer.openBrowser(who); }
            @Override public void serverLine(World w, String text) { Recorder.serverLine(w, text); }
            @Override public void chatLine(World w, String speaker, String text, String kind) {
                Recorder.chat(w, speaker, text, kind);
            }
        });
    }

    /** The replay hotbar: every control is a right click on an item, in adventure mode. */
    public static final class Controls implements org.bukkit.event.Listener {
        @org.bukkit.event.EventHandler
        public void onInteract(org.bukkit.event.player.PlayerInteractEvent e) {
            Player p = e.getPlayer();
            Session ses = SESSIONS.get(p.getUniqueId());
            if (ses == null) return;
            org.bukkit.event.block.Action act = e.getAction();
            // only clicks into the air are replay controls. A click on a block or an entity is somebody opening a chest,
            // a shop, an NPC menu or one of our own menus, and blocking those was never the intent.
            boolean right = act == org.bukkit.event.block.Action.RIGHT_CLICK_AIR;
            boolean left = act == org.bukkit.event.block.Action.LEFT_CLICK_AIR;
            if (!right && !left) return;
            if (e.getClickedBlock() != null && ses.world != null && !e.getClickedBlock().getWorld().equals(ses.world)) return;
            org.bukkit.inventory.ItemStack it = p.getItemInHand();
            if (it == null) return;
            org.bukkit.Material mt = it.getType();
            if (mt != org.bukkit.Material.COMPASS && mt != org.bukkit.Material.WATCH
                    && mt != org.bukkit.Material.PAPER && mt != org.bukkit.Material.SLIME_BALL
                    && mt != org.bukkit.Material.BARRIER) return;      // not a replay control: leave it alone
            int slot = p.getInventory().getHeldItemSlot();
            e.setCancelled(true);
            try { handle(p, ses, it, mt, slot, left); } catch (Throwable t) {
                p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.replay-control-failed","p1",t));
                plugin.getLogger().warning("[replay] control " + mt + " failed: " + t);
            }
        }

        private void handle(Player p, Session ses, org.bukkit.inventory.ItemStack it,
                            org.bukkit.Material mt, int slot, boolean left) {
            switch (mt) {
                case COMPASS:
                    if (left) { ses.follow = null; net.h2020.api.core.Messages.send(p, "replay.replayviewer.free-camera"); }
                    else openPlayers(p, ses);
                    return;
                case WATCH: {
                    double[] speeds = {0.25, 0.5, 1, 2, 4, 8};
                    int cur = 0;
                    for (int i = 0; i < speeds.length; i++) if (Math.abs(speeds[i] - ses.speed) < 1e-6) cur = i;
                    ses.speed = speeds[(cur + 1) % speeds.length];
                    giveControls(p, ses);
                    p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.speed-x","p1",ses.speed));
                    return;
                }
                case PAPER: {
                    long now = System.currentTimeMillis();
                    long cur = (long) ((now - ses.startedAt) * ses.speed);
                    seek(ses, Math.max(0, cur + (slot == 3 ? -10_000 : 10_000)));
                    p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.at-s-of-s","p1",((long) ((System.currentTimeMillis() - ses.startedAt) * ses.speed) / 1000),"p2",(ses.times.get(ses.times.size() - 1)[0] / 1000)));
                    return;
                }
                case SLIME_BALL:
                    ses.paused = !ses.paused;
                    if (ses.paused) ses.pausedFor = System.currentTimeMillis();
                    else ses.startedAt += System.currentTimeMillis() - ses.pausedFor;
                    p.sendMessage(ChatColor.GRAY + (ses.paused ? net.h2020.api.core.Messages.raw("replay.paused") : net.h2020.api.core.Messages.raw("replay.resumed")));
                    return;
                case BARRIER:
                    stop(p);
                    net.h2020.api.core.Messages.send(p, "replay.replayviewer.replay-stopped");
                    return;
                default:
                    return;
            }
        }
    }

    public static boolean running(UUID viewer) { return SESSIONS.containsKey(viewer); }

    // ------------------------------------------------------------------------------------------------ commands

    public static void command(CommandSender s, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase() : "list";
        if (sub.equals("chatdump")) {          // console: prove the chat timeline a replay will show
            if (a.length < 3) { s.sendMessage(ChatColor.RED + "chatdump <gameId>"); return; }
            chatDump(s, a[2]);
            return;
        }
        if (sub.equals("menudump")) {          // console: prove the GUI contents without a client
            Player who = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
            if (who == null) { s.sendMessage(ChatColor.RED + "menudump <player> [family] [page]"); return; }
            String fam = a.length > 3 ? a[3].toLowerCase(java.util.Locale.ROOT) : "all";
            int page = 1;
            if (a.length > 4) { try { page = Math.max(1, Integer.parseInt(a[4])); } catch (NumberFormatException ignored) { } }
            for (String line : ReplayMenu.describe(who, page - 1, fam, false))
                s.sendMessage(ChatColor.GRAY + line);
            return;
        }
        if (sub.equals("menu") || sub.equals("gui") || sub.equals("browse")) {
            if (s instanceof Player) { ReplayMenu.open((Player) s); }
            else net.h2020.api.core.Messages.send(s, "replay.replayviewer.replays-are-watched-in");
            return;
        }
        if (sub.equals("list")) {
            // a player with no filter argument gets the browseable menu, the way Hypixel's /games opens one; the
            // console always gets the text list, because there is no inventory to open
            if (a.length <= 2 && s instanceof Player) { ReplayMenu.open((Player) s); return; }
            list(s, a.length > 2 ? a[2] : null);
            return;
        }
        if (sub.equals("find")) { list(s, a.length > 2 ? a[2] : null); return; }
        if (sub.equals("verify")) {          // console-friendly: parse + build the world, no viewer needed
            if (a.length < 3) { net.h2020.api.core.Messages.send(s, "replay.replayviewer.h2020-replay-verify-gameid"); return; }
            verify(s, a[2]);
            if (a.length > 3) {                       // optional: drive a real session with that player as the viewer
                Player v = Bukkit.getPlayerExact(a[3]);
                if (v == null) { s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.no-player","p1",a[3])); return; }
                start(v, a[2], 4.0);
                Session ses = SESSIONS.get(v.getUniqueId());
                if (ses != null && a.length > 4 && a[4].equalsIgnoreCase("menu")) {
                    openPlayers(v, ses);          // exercise the player picker without a human hand
                    s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.player-menu-opened-for","p1",v.getName()));
                }
                s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.session-started-for","p1",v.getName()));
            }
            return;
        }
        if (!(s instanceof Player)) {
            // the console can drive a session for a named player (testing, or starting one for somebody else)
            boolean targeted = a.length > 4 && Bukkit.getPlayerExact(a[4]) != null;
            boolean boardOnly = a.length > 1 && a[1].equalsIgnoreCase("board");
            if (!targeted && !boardOnly) { net.h2020.api.core.Messages.send(s, "replay.replayviewer.replays-are-watched-in"); return; }
        }
        // from here on the "player" is whoever the command is about: the sender, or the named target for the console
        Player p = s instanceof Player ? (Player) s : (a.length > 4 ? Bukkit.getPlayerExact(a[4]) : null);
        if (p == null && sub.equals("board")) p = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
        if (p == null) { s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.name-a-player-h2020","p1",sub)); return; }
        if (sub.equals("stop")) { stop(p); return; }
        if (sub.equals("pause") || sub.equals("resume")) {
            Session ses = SESSIONS.get(p.getUniqueId());
            if (ses == null) { net.h2020.api.core.Messages.send(p, "replay.replayviewer.you-are-not-watching"); return; }
            if (sub.equals("pause") && !ses.paused) { ses.paused = true; ses.pausedFor = System.currentTimeMillis(); }
            if (sub.equals("resume") && ses.paused) {
                ses.paused = false;
                ses.startedAt += System.currentTimeMillis() - ses.pausedFor;
            }
            p.sendMessage(net.h2020.api.core.Messages.get("replay.state-line", "state", ses.paused ? net.h2020.api.core.Messages.raw("replay.paused-lower") : net.h2020.api.core.Messages.raw("replay.resumed-lower")));
            return;
        }
        if (sub.equals("seek")) {
            Session ses = SESSIONS.get(p.getUniqueId());
            if (ses == null) { net.h2020.api.core.Messages.send(p, "replay.replayviewer.you-are-not-watching"); return; }
            double secs = a.length > 2 ? parse(a[2], 0) : 0;
            seek(ses, (long) (secs * 1000));
            p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.replay-at-s","p1",(int) (secs)));
            return;
        }
        if (sub.equals("board")) {
            Player who = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : p;
            if (who == null) { net.h2020.api.core.Messages.send(s, "replay.replayviewer.no-such-player"); return; }
            org.bukkit.scoreboard.Objective o =
                    who.getScoreboard().getObjective(org.bukkit.scoreboard.DisplaySlot.SIDEBAR);
            if (o == null) { s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.no-sidebar-for","p1",who.getName())); return; }
            s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.sidebar-of","p1",who.getName(),"p2",o.getDisplayName()));
            for (String e : o.getScoreboard().getEntries()) {
                org.bukkit.scoreboard.Score s2 = o.getScore(e);
                if (s2 != null) s.sendMessage(net.h2020.api.core.Messages.get("replay.scoreboard-entry", "entry", e, "score", s2.getScore()));
            }
            return;
        }
        if (sub.equals("start")) {
            if (a.length < 3) { net.h2020.api.core.Messages.send(p, "replay.replayviewer.h2020-replay-start-gameid"); return; }
            double speed = a.length > 3 ? Math.max(0.25, Math.min(8, parse(a[3], 1))) : 1.0;
            Player who = a.length > 4 ? Bukkit.getPlayerExact(a[4]) : p;
            if (who == null) { p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.no-such-player","p1",a[4])); return; }
            start(who, a[2], speed);
            return;
        }
        net.h2020.api.core.Messages.send(p, "replay.replayviewer.h2020-replay-list-start");
    }

    /** Read a recording end to end and build its cinema world, reporting what it contains. */
    private static void verify(CommandSender s, String gameId) {
        File f = new File(Recorder.dir(), gameId + ".jsonl");
        if (!f.isFile()) { s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.no-recording-called","p1",gameId)); return; }
        String map = null;
        String mode = null;                 // the recorded GameMode id: a practice drill has no map to look up
        int frames = 0, rows = 0;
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
                frames++;
                last = (long) num(line, "t", last);
                if (rows == 0) rows = line.split(java.util.regex.Pattern.quote("],[")).length;
            }
        } catch (Throwable e) {
            s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.unreadable","p1",e));
            return;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        int blockEvents = 0;
        BufferedReader r2 = null;
        try {
            r2 = new BufferedReader(new FileReader(f));
            String l2;
            while ((l2 = r2.readLine()) != null) if (l2.contains("\"b\":[")) blockEvents++;
        } catch (Throwable ignored) {
        } finally {
            try { if (r2 != null) r2.close(); } catch (Throwable ignored) { }
        }
        s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.replay-map-frames-players","p1",gameId,"p2",map,"p3",frames,"p4",rows,"p5",blockEvents,"p6",(last / 1000)));
    }

    /**
     * The recorded games, newest first, optionally filtered.
     *
     * <p>The filter is a case-insensitive substring over the file name and the replay's own mode line, and it also
     * takes a few names that map to a family: {@code bedwars}, {@code skywars}, {@code duels}, {@code practice}. The
     * header always says what was filtered, so a short list is never mistaken for an empty one.
     */
    private static void list(CommandSender s, String filter) {
        File dir = Recorder.dir();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null || files.length == 0) { net.h2020.api.core.Messages.send(s, "replay.replayviewer.no-recordings-yet"); return; }
        List<File> list = new ArrayList<File>();
        for (File f : files) if (f.getName().endsWith(".jsonl")) list.add(f);
        list.sort(new java.util.Comparator<File>() {
            @Override public int compare(File x, File y) { return Long.compare(y.lastModified(), x.lastModified()); }
        });
        int total = list.size();
        String want = filter == null ? "" : filter.trim().toLowerCase(java.util.Locale.ROOT);
        List<String[]> rows = new ArrayList<String[]>();       // {id, mode, players, size, when}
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
                    // the player count is not in the header: the first frame that carries a roster is the answer
                    String line = r.readLine();
                    for (int i = 0; line != null && i < 2000 && players == 0; i++) {
                        int k = line.indexOf("\"p\":[");
                        if (k >= 0) players = countRoster(line.substring(k));
                        if (players == 0) line = r.readLine();
                    }
                } finally { r.close(); }
            } catch (Throwable ignored) { }
            String where = (mapName == null || mapName.isEmpty()) ? "" : " on " + mapName;
            String hay = (id + " " + mode + " " + familyOf(mode)).toLowerCase(java.util.Locale.ROOT);
            if (!want.isEmpty() && !hay.contains(want)) continue;
            rows.add(new String[]{id, mode + where, players <= 0 ? "?" : String.valueOf(players),
                    humanSize(f.length()), ago(f.lastModified())});
        }
        if (rows.isEmpty()) {
            s.sendMessage(ChatColor.RED + "No replays match \"" + filter + "\" (" + total + " recorded).");
            s.sendMessage(ChatColor.GRAY + "Try: " + ChatColor.WHITE + "/replay list bedwars"
                    + ChatColor.GRAY + ", skywars, duels, practice - or part of a game id.");
            return;
        }
        s.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.recorded-games",
                "p1", want.isEmpty() ? rows.size() : rows.size() + "/" + total));
        if (!want.isEmpty()) s.sendMessage(ChatColor.GRAY + "filter: " + ChatColor.WHITE + want);
        int shown = 0;
        for (String[] row : rows) {
            if (shown++ >= 20) { s.sendMessage(ChatColor.GRAY + "... " + (rows.size() - 20) + " more"); break; }
            s.sendMessage(ChatColor.GRAY + " " + ChatColor.WHITE + row[0] + ChatColor.GRAY + " - " + row[1]
                    + ChatColor.DARK_GRAY + " (" + row[2] + " players, " + row[3] + ", " + row[4] + ")");
        }
        net.h2020.api.core.Messages.send(s, "replay.replayviewer.watch-one-with-h2020");
    }

    /** How many names a frame's roster holds: count the top-level strings in the first player entry list. */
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

    /**
     * Show the chat as the clock reaches it. Real chat text rather than a summary: a replay is meant to answer "what
     * happened in that game", and the banter, the callouts and the death messages are most of the answer.
     *
     * <p>A seek moves the cursor forward without dumping the backlog into the viewer's chat - the lines they skipped
     * past are skipped, because a wall of forty old messages is not a replay control.
     */
    private static void applyChat(Session ses, long t, Player p) {
        if (ses.chat.isEmpty()) return;
        if (t < ses.shownChatUpTo) {                 // seeked backwards: start again from the first line after t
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
                if ("server".equals(kind)) {
                    p.sendMessage(text);
                } else if ("shout".equals(kind)) {
                    p.sendMessage(ChatColor.AQUA + "[SHOUT] " + ChatColor.WHITE + speaker + ChatColor.GRAY + ": " + text);
                } else {
                    p.sendMessage(ChatColor.WHITE + speaker + ChatColor.GRAY + ": " + ChatColor.WHITE + text);
                }
            } catch (Throwable ignored) { }
        }
    }

    /**
     * Read a {@code "c"} line: {t, [speaker, text, kind]}. Split on quotes rather than commas - a chat message is
     * exactly the string that contains commas, so the event channel's split(",") would tear it apart.
     */
    private static Object[] parseChat(String line, long t) {
        int start = line.indexOf("\"c\":[");
        if (start < 0) return null;
        start += 5;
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
        if (parts.isEmpty()) return null;
        String speaker = parts.get(0);
        String text = parts.size() > 1 ? parts.get(1) : "";
        String kind = parts.size() > 2 ? parts.get(2) : "chat";
        return new Object[]{t, speaker, text, kind};
    }

    /** bedwars / skywars / duels / practice, from a mode name, so a family filter works. */
    private static String familyOf(String mode) {
        String m = mode == null ? "" : mode.toLowerCase(java.util.Locale.ROOT);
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

    /** "3m ago", "2h ago", "5d ago" - enough to tell a fresh recording from a stale one. */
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
        if (!f.isFile()) { p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.no-recording-called","p1",gameId)); return; }
        stop(p);
        String mapName = null;
        String modeId = null;         // practice drills have no map: the arena is generated from the mode
        List<long[]> times = new ArrayList<long[]>();
        List<Map<String, double[]>> frames = new ArrayList<Map<String, double[]>>();
        List<Object[]> events = new ArrayList<Object[]>();
        List<Object[]> npcList = new ArrayList<Object[]>();
        List<Object[]> chatList = new ArrayList<Object[]>();
        List<long[]> blocks = new ArrayList<long[]>();
        Map<String, String> names = new LinkedHashMap<String, String>();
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
                                    c.length > 5 ? c[5].replace("\"", "") : ""};
                            npcList.add(ev);
                        }
                    }
                    continue;
                }
                if (line.startsWith("{\"end\":")) continue;
                if (line.contains("\"e\":[")) {
                    long et = (long) num(line, "t", 0);
                    String body = between(line, "\"e\":[", "]");
                    if (body == null) continue;
                    String[] c = body.split(",");
                    if (c.length < 1) continue;
                    Object[] ev = new Object[]{et, c[0].replace("\"", ""), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, ""};
                    for (int k = 1; k < c.length && k <= 7; k++) {
                        String v = c[k].replace("\"", "");
                        ev[k + 1] = parse(v, 0);
                    }
                    if (c.length > 8) ev[8] = c[8].replace("\"", "");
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
                    blocks.add(ev);                 // {t,x,y,z,newId,data,oldId,0}
                    continue;
                }
                long t = (long) num(line, "t", 0);
                String body = line.substring(line.indexOf("\"p\":[") + 5);
                if (body.endsWith("]}")) body = body.substring(0, body.length() - 1);
                String[] rows = body.contains("],[") ? body.split(java.util.regex.Pattern.quote("],[")) : new String[]{body};
                Map<String, double[]> fr = new java.util.HashMap<String, double[]>();
                for (int i = 0; i < rows.length; i++) {
                    String row = rows[i].replace("[", "").replace("]", "");
                    String[] c = row.split(",");
                    if (c.length < 10) continue;
                    String nm = c[0].replace("\"", "");
                    if (!names.containsKey(nm)) names.put(nm, c[1].replace("\"", ""));
                    double[] v = new double[13];
                    v[0] = parse(c[2], 0); v[1] = parse(c[3], 0); v[2] = parse(c[4], 0);
                    v[3] = parse(c[5], 0); v[4] = parse(c[6], 0); v[5] = parse(c[7], 20);
                    v[6] = parse(c[8], 0); v[7] = parse(c[9], 0);
                    // held, helmet, chest, legs, boots (recordings from before equipment existed have none)
                    for (int k = 0; k < 5; k++) v[8 + k] = c.length > 10 + k ? parse(c[10 + k], -1) : -1;
                    v[12] = c.length > 14 ? parse(c[14], 0) : 0;      // swing | hurt | eat
                    fr.put(nm, v);
                }
                times.add(new long[]{t});
                frames.add(fr);
            }
        } catch (Throwable e) {
            p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.could-not-read-that","p1",e));
            return;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
        if (frames.isEmpty()) { net.h2020.api.core.Messages.send(p, "replay.replayviewer.that-recording-is-empty"); return; }

        // The replay needs the map's world, and only a game-owned world is safe: an instance world created outside a
        // game is ticked by WindSpigot with a chunk provider that was never attached, which crashes the server. So the
        // replay borrows a live game on that map, or creates a host game (never filled, never started) and keeps it.
        World world = hostWorld(mapName, modeId);
        if (world == null) {
            p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.no-map-called-to","p1",mapName));
            return;
        }
        double lift = 0;

        Session ses = new Session();
        ses.gameId = gameId;
        ses.world = world;
        REPLAY_WORLDS.add(world.getUID());
        ses.ownsWorld = net.h2020.api.map.SlimeWorlds.available()
                && world.getName().startsWith("instances/swm_");
        ses.times = times;
        ses.frames = frames;
        ses.blocks = blocks;
        ses.events = events;
        ses.chat = chatList;             // the parse collected it; without this the list was built and thrown away
        ses.npcs.addAll(spawnNpcs(world, npcList));
        if (!npcList.isEmpty()) plugin.getLogger().info("[replay] " + gameId + ": " + ses.npcs.size()
                + " static NPCs spawned of " + npcList.size() + " recorded");
        events.sort(new java.util.Comparator<Object[]>() {
            @Override public int compare(Object[] a, Object[] b) { return Long.compare((Long) a[0], (Long) b[0]); }
        });
        blocks.sort(new java.util.Comparator<long[]>() {
            @Override public int compare(long[] a, long[] b) { return Long.compare(a[0], b[0]); }
        });
        ses.speed = speed;
        for (Map.Entry<String, String> e2 : names.entrySet()) {
            String nm = e2.getKey();
            double[] first = null;
            for (Map<String, double[]> fr : frames) { first = fr.get(nm); if (first != null) break; }
            double[] v = first == null ? new double[]{0, 80, 0, 0, 0, 20, 0, 0} : first;
            v = new double[]{v[0], v[1] + lift, v[2], v[3], v[4], v[5], v[6], v[7]};
            Puppet pu = new Puppet();
            pu.name = nm;
            pu.team = e2.getValue();
            try {
                pu.npc = new PacketNpc(nm, new Location(world, v[0], v[1], v[2]), null, null);
            } catch (Throwable t) {
                plugin.getLogger().warning("[replay] puppet " + nm + " failed: " + t);
                continue;
            }
            ses.puppets.add(pu);
        }
        ses.lift = lift;
        ses.startedAt = System.currentTimeMillis();
        // what the replay sidebar shows: which game, which map, which mode
        try {
            java.io.BufferedReader hr = new java.io.BufferedReader(new java.io.FileReader(f));
            try {
                String head = hr.readLine();
                ses.mapName = field(head, "map");
                ses.typeName = modeName(field(head, "type"));
            } finally { hr.close(); }
        } catch (Throwable ignored) { }
        SESSIONS.put(p.getUniqueId(), ses);
        net.h2020.api.core.ReplayState.watching(p.getUniqueId(), true);

        // stand behind the first puppet's start, looking at where the action is
        double[] first = null;
        for (Map<String, double[]> fr : frames) { if (!fr.isEmpty()) { first = fr.values().iterator().next(); break; } }
        double sx = first == null ? 0.5 : first[0], sz = first == null ? 0.5 : first[2], sy = first == null ? 90 : first[1];
        p.teleport(new Location(world, sx, sy + 12, sz + 7, 0f, 55f));
        ses.cameFrom = p.getLocation().clone();
        ses.savedInv = p.getInventory().getContents();
        ses.savedMode = p.getGameMode();
        ses.savedFlight = p.getAllowFlight();
        p.setGameMode(org.bukkit.GameMode.ADVENTURE);      // watch, walk around, break nothing
        p.setAllowFlight(true);
        p.setFlying(true);
        giveControls(p, ses);
        for (Puppet pu : ses.puppets) { pu.npc.show(p); pu.visible = true; }
        replayBoard(p, ses);

        p.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.replaying-on-at-x","p1",gameId,"p2",mapName,"p3",speed,"p4",ses.puppets.size(),"p5",(times.get(times.size() - 1)[0] / 1000)));
    }

    private static int indexOfPuppet(double[][] frame, String[] order, String name) {
        for (int i = 0; i < order.length; i++) if (order[i].equals(name)) return i;
        return 0;
    }


    /** A game-owned world for this map: a live game if one is running, otherwise a kept-alive host game. */
    private static World hostWorld(String mapName, String modeId) {
        // A practice drill has no map at all: its arena is generated, so ask for one before any map lookup. Doing the
        // lookup first meant a drill whose "map" is just a label - "Bridging (diagonal)" - fell through the slime and
        // template paths and was refused as having no map, which is how a diagonal bridging recording looked like it
        // did not exist.
        if (modeId != null && modeId.startsWith("practice")) {
            World drill = net.h2020.api.practice.PracticeArenas.spawn(modeId);
            if (drill != null) {
                plugin.getLogger().info("[replay] built a practice arena for " + modeId);
                return drill;
            }
        }
        if (mapName == null) return null;
        // a slime copy is a private world: nobody's game is running in it, so the replay cannot overlap live blocks
        World own = net.h2020.api.map.SlimeWorlds.spawn(mapName, "replay");
        if (own != null) return own;
        net.h2020.api.game.GameManager gm = H2020.find(net.h2020.api.game.GameManager.class);
        if (gm == null) return null;
        for (net.h2020.api.game.Game g : gm.games()) {
            if (g.mapName() != null && g.mapName().equalsIgnoreCase(mapName) && g.world() != null) return g.world();
        }
        net.h2020.api.game.Game host = HOSTS.get(mapName);
        if (host != null && host.world() != null && gm.games().contains(host)) return host.world();
        try {
            net.h2020.api.map.MapService ms = H2020.find(net.h2020.api.map.MapService.class);
            net.h2020.api.map.MapTemplate t = ms == null ? null : ms.byName(mapName);
            if (t == null) {
                // a drill has no map: its arena is generated, so ask the practice module for a fresh one
                if (modeId != null && modeId.startsWith("practice")) {
                    World drill = net.h2020.api.practice.PracticeArenas.spawn(modeId);
                    if (drill != null) {
                        plugin.getLogger().info("[replay] built a practice arena for " + modeId);
                        return drill;
                    }
                }
                return null;
            }
            net.h2020.api.game.GameType type = net.h2020.api.game.GameType.BEDWARS_4V4V4V4;
            net.h2020.api.game.Game g = gm.create(type, t);
            if (g == null) return null;
            HOSTS.put(mapName, g);
            publishHost(g, true);
            plugin.getLogger().info("[replay] host game " + g.id() + " on " + mapName + " for playback");
            return g.world();
        } catch (Throwable e) {
            plugin.getLogger().warning("[replay] no host world for " + mapName + ": " + e);
            return null;
        }
    }

    /** The queue filler must never fill a replay host with bots. */
    public static boolean isHost(net.h2020.api.game.Game g) {
        if (g == null) return false;
        for (net.h2020.api.game.Game h : HOSTS.values()) if (h == g) return net.h2020.api.core.ReplayState.isHost(g.id());
        return false;
    }

    /** Tell the rest of the network that this game world is a replay (or no longer one). */
    private static void publishHost(net.h2020.api.game.Game g, boolean host) {
        if (g != null) net.h2020.api.core.ReplayState.setHost(g.id(), host);
    }

    /**
     * The replay's own sidebar: clock, length, speed and state. Deliberately separate from the game and lobby boards so
     * a watcher can read the playback at a glance instead of guessing from the action bar.
     */
    private static void replayBoard(Player p, Session ses) {
        net.h2020.api.stats.CombatStats.inc("replay.board");
        try {
            net.h2020.api.core.ScoreboardService sb =
                    net.h2020.api.H2020.find(net.h2020.api.core.ScoreboardService.class);
            if (sb == null) return;
            long duration = ses.times.isEmpty() ? 0 : ses.times.get(ses.times.size() - 1)[0];
            long now = ses.paused ? (long) ((ses.pausedFor - ses.startedAt) * ses.speed)
                    : (long) ((System.currentTimeMillis() - ses.startedAt) * ses.speed);
            now = Math.max(0, Math.min(duration, now));
            java.util.List<String> lines = new java.util.ArrayList<String>();
            lines.add("§7Game §f" + ses.gameId);
            lines.add("§7Map §f" + (ses.mapName == null ? "?" : ses.mapName));
            lines.add("§7Mode §f" + (ses.typeName == null ? "?" : ses.typeName));
            lines.add("");
            lines.add("§7Time §f" + clock(now) + " §7/ " + clock(duration));
            lines.add("§7Speed §f" + ses.speed + "x");
            lines.add("§7State " + (ses.paused ? "§cPaused" : "§aPlaying"));
            if (ses.follow != null) lines.add("§7Following §f" + ses.follow);
            lines.add("");
            lines.add("§8space §7pause   §8paper §7±10s");
            lines.add("§8slime §7players   §8barrier §7stop");
            sb.setSidebar(p, "§b§lREPLAY", lines);
        } catch (Throwable ignored) { }
    }

    /** Is this player watching a replay right now? Game listeners use it to stop policing their inventory. */
    public static boolean isWatching(Player p) {
        return p != null && SESSIONS.containsKey(p.getUniqueId());
    }

    private static void stop(Player p) {
        Session ses = SESSIONS.remove(p.getUniqueId());
        net.h2020.api.core.ReplayState.watching(p.getUniqueId(), false);
        if (ses == null) return;
        for (Puppet pu : ses.puppets) { try { pu.npc.hide(p); } catch (Throwable ignored) { } }
        try { revertBlocks(ses); } catch (Throwable ignored) { }        // leave the map exactly as we found it
        for (org.bukkit.entity.Entity e : ses.npcs) { try { e.remove(); } catch (Throwable ignored) { } }
        ses.npcs.clear();
        try { giveInventoryBack(p, ses); } catch (Throwable ignored) { }
        try {
            net.h2020.api.core.ScoreboardService sb = net.h2020.api.H2020.find(net.h2020.api.core.ScoreboardService.class);
            if (sb != null) sb.clearSidebar(p);
        } catch (Throwable ignored) { }
        try {
            // a finished replay returns the player to the lobby: the world it was started from can be a game instance
            // that has since been torn down, and the lobby is where a watcher wants to be afterwards anyway
            net.h2020.api.game.GameManager gm = net.h2020.api.H2020.find(net.h2020.api.game.GameManager.class);
            if (gm != null) gm.sendToLobby(p, null);
            else if (ses.cameFrom != null && ses.cameFrom.getWorld() != null) p.teleport(ses.cameFrom);
        } catch (Throwable ignored) { }
        if (ses.world != null) REPLAY_WORLDS.remove(ses.world.getUID());
        if (ses.ownsWorld) {
            ses.ownsWorld = false;
            try { net.h2020.api.map.SlimeWorlds.release(ses.world); } catch (Throwable ignored) { }
        }
    }

    /** One packet: the replay clock, in the action bar like a video player. */
    private static void actionBar(Player p, String text) {
        try {
            net.minecraft.server.v1_8_R3.IChatBaseComponent c =
                    net.minecraft.server.v1_8_R3.IChatBaseComponent.ChatSerializer.a("{\"text\":\"" + text + "\"}");
            net.h2020.api.packet.Packets.send(p, new net.minecraft.server.v1_8_R3.PacketPlayOutChat(c, (byte) 2));
        } catch (Throwable ignored) { }
    }

    private static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** The replay hotbar: speed, jump back/forward, pause, players, stop. */
    private static void giveControls(Player p, Session ses) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        p.getInventory().setItem(0, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.COMPASS)
                .name(ChatColor.AQUA + "Replay players")
                .lore(ChatColor.GRAY + "Right click: pick a player to follow",
                        ChatColor.GRAY + "Left click: free camera")
                .build());
        p.getInventory().setItem(1, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.WATCH)
                .name(ChatColor.YELLOW + "Speed: " + speedName(ses))
                .lore(ChatColor.GRAY + "Right click to cycle 0.25x - 8x")
                .build());
        p.getInventory().setItem(3, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.PAPER)
                .name(ChatColor.GOLD + "Back 10s")
                .lore(ChatColor.GRAY + "Right click: jump back ten seconds")
                .build());
        p.getInventory().setItem(5, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.PAPER)
                .name(ChatColor.GOLD + "Forward 10s")
                .lore(ChatColor.GRAY + "Right click: jump forward ten seconds")
                .build());
        p.getInventory().setItem(4, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.SLIME_BALL)
                .name(ChatColor.GREEN + "Pause / resume")
                .build());
        p.getInventory().setItem(8, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.BARRIER)
                .name(ChatColor.RED + "Stop replay")
                .build());
        p.updateInventory();
    }

    private static String speedName(Session ses) { return ses.speed + "x"; }

    private static void giveInventoryBack(Player p, Session ses) {
        p.getInventory().clear();
        if (ses.savedInv != null) p.getInventory().setContents(ses.savedInv);
        p.setGameMode(ses.savedMode == null ? org.bukkit.GameMode.SURVIVAL : ses.savedMode);
        p.setAllowFlight(ses.savedFlight);
        if (!ses.savedFlight) p.setFlying(false);
        p.updateInventory();
    }

    /**
     * Print the chat a recording holds, in order, with its timestamps. This is the headless proof that the lines are
     * parsed and ordered correctly: a replay plays these at exactly these moments, so a wrong order here is a wrong
     * order in the replay.
     */
    private static void chatDump(CommandSender s, String gameId) {
        File f = new File(Recorder.dir(), gameId + ".jsonl");
        if (!f.isFile()) { s.sendMessage(ChatColor.RED + "No recording called " + gameId); return; }
        int n = 0;
        try {
            BufferedReader r = new BufferedReader(new FileReader(f));
            String line;
            java.util.List<Object[]> rows = new ArrayList<Object[]>();
            while ((line = r.readLine()) != null) {
                if (!line.contains("\"c\":[")) continue;
                Object[] row = parseChat(line, (long) num(line, "t", 0));
                if (row != null) rows.add(row);
            }
            r.close();
            s.sendMessage(ChatColor.GOLD + gameId + ChatColor.GRAY + ": " + rows.size() + " chat line(s)");
            for (Object[] row : rows) {
                long t = (Long) row[0];
                String who = (String) row[1];
                String text = (String) row[2];
                String kind = (String) row[3];
                s.sendMessage(ChatColor.DARK_GRAY + "  " + clock(t) + " " + ChatColor.GRAY + "["
                        + kind + "] " + (who.isEmpty() ? "" : ChatColor.WHITE + who + ": ") + ChatColor.GRAY + text);
                if (++n >= 40) { s.sendMessage(ChatColor.DARK_GRAY + "  ..."); break; }
            }
            if (rows.isEmpty()) s.sendMessage(ChatColor.GRAY + "  (this recording predates chat capture)");
        } catch (Throwable t) {
            s.sendMessage(ChatColor.RED + "could not read it: " + t);
        }
    }

    /** The player picker: one head per recorded player, click to follow them. */
    private static void openPlayers(Player p, Session ses) {
        net.h2020.api.gui.Menu menu = new net.h2020.api.gui.Menu(ChatColor.DARK_GRAY + "Replay players", 6);
        int slot = 0;
        for (final Puppet pu : ses.puppets) {
            if (slot >= 53) break;
            menu.set(slot++, head(pu.name, teamColor(pu.team) + pu.name,
                    ChatColor.GRAY + "Team " + pu.team, "", ChatColor.YELLOW + "Click to follow"),
                    new net.h2020.api.gui.Menu.Click() {
                @Override public void click(Player who, org.bukkit.event.inventory.ClickType type) {
                    Session s2 = SESSIONS.get(who.getUniqueId());
                    if (s2 != null) s2.follow = pu.name;
                    who.closeInventory();
                    who.sendMessage(net.h2020.api.core.Messages.get("replay.replayviewer.following","p1",pu.name));
                }
            });
        }
        menu.set(53, new net.h2020.api.gui.ItemBuilder(org.bukkit.Material.ARROW)
                .name(ChatColor.GRAY + "Free camera")
                .build(), new net.h2020.api.gui.Menu.Click() {
            @Override public void click(Player who, org.bukkit.event.inventory.ClickType type) {
                Session s2 = SESSIONS.get(who.getUniqueId());
                if (s2 != null) s2.follow = null;
                who.closeInventory();
            }
        });
        menu.open(p);
    }

    /** A player head with a name and lore, built by hand so a missing profile cannot break the whole menu. */
    private static org.bukkit.inventory.ItemStack head(String owner, String name, String... lore) {
        org.bukkit.inventory.ItemStack it = new org.bukkit.inventory.ItemStack(org.bukkit.Material.SKULL_ITEM, 1, (short) 3);
        org.bukkit.inventory.meta.ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore.length > 0) meta.setLore(java.util.Arrays.asList(lore));
            if (meta instanceof org.bukkit.inventory.meta.SkullMeta) {
                try { ((org.bukkit.inventory.meta.SkullMeta) meta).setOwner(owner); } catch (Throwable ignored) { }
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    /**
     * The replay browser the lobby's game menu opens. It is the same menu {@code /replay} opens, so there is one
     * browser and not two: the old one here listed forty-five recordings with no filters, no paging and no sort, while
     * the command had all three - and a player who reached replays from the compass got the worse of the two.
     */
    public static void openBrowser(Player p) {
        ReplayMenu.open(p);
    }

    private static ChatColor teamColor(String team) {
        try { return ChatColor.valueOf(team); } catch (Throwable t) { return ChatColor.WHITE; }
    }

    /**
     * Put the world back the way the recording left it. Everything we changed is remembered with its original block,
     * so a replay leaves nothing behind: the host world stays a clean copy of the map.
     */
    private static void revertBlocks(Session ses) {
        World w = ses.world;
        for (Map.Entry<String, int[]> e : ses.originals.entrySet()) {
            String[] p = e.getKey().split(",");
            try {
                int[] o = e.getValue();
                org.bukkit.block.Block b = w.getBlockAt(Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                        Integer.parseInt(p[2]));
                b.setTypeIdAndData(o[0], (byte) o[1], false);
            } catch (Throwable ignored) { }
        }
        ses.originals.clear();
        ses.blockIdx = 0;
        ses.appliedT = -1;
        clearLive(ses);
    }

    /** Apply (or undo, when the clock went backwards) every block event up to this time. */
    private static void applyBlocks(Session ses, long t, Player p) {
        if (ses.blocks.isEmpty()) return;
        if (t < ses.appliedT) { revertBlocks(ses); }
        World w = ses.world;
        while (ses.blockIdx < ses.blocks.size() && ses.blocks.get(ses.blockIdx)[0] <= t) {
            long[] ev = ses.blocks.get(ses.blockIdx++);
            int x = (int) ev[1], y = (int) ev[2], z = (int) ev[3];
            int id = (int) ev[4], data = (int) ev[5], old = (int) ev[6];
            String key = x + "," + y + "," + z;
            try {
                org.bukkit.block.Block b = w.getBlockAt(x, y, z);
                if (!ses.originals.containsKey(key)) ses.originals.put(key, new int[]{b.getTypeId(), b.getData()});
                // A break is recorded as id=0 with the old block in `old`. Writing `old` back would
                // REPLACE the block with itself, so broken blocks never disappeared from a replay - the
                // old code did exactly that. A break means AIR; `old` is only there so a restore (the
                // undo pass) can put the original back.
                if (id == 0) b.setTypeIdAndData(0, (byte) 0, false);
                else b.setTypeIdAndData(id, (byte) data, false);
                p.playSound(new Location(w, x + 0.5, y + 0.5, z + 0.5),
                        blockSound(id == 0 ? old : id, id != 0), 0.7f, 1f);
                ses.blocksApplied++;
            } catch (Throwable err) {
                ses.blockErrors++;
            }
        }
        ses.appliedT = t;
    }

    /** Sound for a block, so a replay is not silent. */
    private static org.bukkit.Sound blockSound(int id, boolean place) {
        if (id == 35 || id == 159) return place ? org.bukkit.Sound.DIG_WOOL : org.bukkit.Sound.DIG_WOOL;
        if (id == 20 || id == 95 || id == 102) return org.bukkit.Sound.GLASS;
        if (id == 24 || id == 98) return org.bukkit.Sound.STEP_STONE;
        if (id == 5 || id == 17 || id == 25) return org.bukkit.Sound.STEP_WOOD;
        return org.bukkit.Sound.STEP_STONE;
    }

    /**
     * Projectiles, dropped items, break progress, explosions and potion effects, replayed against the same clock as
     * the blocks: real entities in the replay world, so the client draws them exactly as it did live.
     */
    private static void applyEvents(Session ses, long t, Player p) {
        if (t < ses.appliedEventT) clearLive(ses);
        while (ses.eventIdx < ses.events.size() && (Long) ses.events.get(ses.eventIdx)[0] <= t) {
            Object[] ev = ses.events.get(ses.eventIdx++);
            String kind = (String) ev[1];
            double x = (Double) ev[2], y = (Double) ev[3], z = (Double) ev[4];
            double a = (Double) ev[5], b = (Double) ev[6], c = (Double) ev[7];
            Location at = new Location(ses.world, x, y, z);
            try {
                if (kind.equals("p")) {                                   // a projectile leaves a hand
                    org.bukkit.entity.EntityType type = org.bukkit.entity.EntityType.valueOf((String) ev[8]);
                    org.bukkit.entity.Entity e = ses.world.spawnEntity(at, type);
                    e.setVelocity(new org.bukkit.util.Vector(a, b, c));
                    ses.live.put(ses.nextLive++, e);
                    p.playSound(at, type == org.bukkit.entity.EntityType.ARROW ? org.bukkit.Sound.SHOOT_ARROW
                                    : type == org.bukkit.entity.EntityType.ENDER_PEARL ? org.bukkit.Sound.ENDERMAN_TELEPORT
                                    : org.bukkit.Sound.SHOOT_ARROW, 1f, 1f);
                } else if (kind.equals("ph")) {                            // it landed
                    removeNearest(ses, at, 4.0, true);
                    ses.world.playEffect(at, org.bukkit.Effect.CRIT, 0);
                } else if (kind.equals("i")) {                             // a dropped item
                    org.bukkit.entity.Item item = ses.world.dropItem(at, new org.bukkit.inventory.ItemStack((int) a, 1, (short) b));
                    item.setVelocity(new org.bukkit.util.Vector(0, 0.1, 0));
                    ses.live.put(ses.nextLive++, item);
                } else if (kind.equals("ir")) {                            // picked up
                    removeNearest(ses, at, 2.5, false);
                } else if (kind.equals("br")) {                            // started breaking a block
                    long ticks = (long) Math.max(4, a);
                    ses.breaking.put((int) x + "," + (int) y + "," + (int) z,
                            new long[]{t, t + ticks * 50});
                } else if (kind.equals("x")) {                             // explosion
                    ses.world.playEffect(at, org.bukkit.Effect.EXPLOSION_LARGE, 0);
                    p.playSound(at, org.bukkit.Sound.EXPLODE, 1.2f, 1f);
                }
            } catch (Throwable ignored) { }
        }
        // crack stages while a block is being broken
        for (java.util.Iterator<Map.Entry<String, long[]>> it = ses.breaking.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, long[]> e = it.next();
            String[] xyz = e.getKey().split(",");
            long[] span = e.getValue();
            if (t > span[1]) {
                try {
                    net.h2020.api.packet.Packets.send(p, new net.minecraft.server.v1_8_R3.PacketPlayOutBlockBreakAnimation(
                            e.getKey().hashCode() & 0x7FFF,
                            new net.minecraft.server.v1_8_R3.BlockPosition(Integer.parseInt(xyz[0]),
                                    Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2])), -1));
                } catch (Throwable ignored) { }
                it.remove();
                continue;
            }
            int stage = (int) Math.min(9, Math.max(0, (t - span[0]) * 10 / Math.max(1, span[1] - span[0])));
            try {
                net.h2020.api.packet.Packets.send(p, new net.minecraft.server.v1_8_R3.PacketPlayOutBlockBreakAnimation(
                        e.getKey().hashCode() & 0x7FFF,
                        new net.minecraft.server.v1_8_R3.BlockPosition(Integer.parseInt(xyz[0]),
                                Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2])), stage));
            } catch (Throwable ignored) { }
        }
        ses.appliedEventT = t;
    }

    /** Remove the nearest tracked entity (projectile or item) to a point. */
    private static void removeNearest(Session ses, Location at, double radius, boolean projectile) {
        Integer bestKey = null;
        double best = radius * radius;
        for (Map.Entry<Integer, org.bukkit.entity.Entity> e : ses.live.entrySet()) {
            org.bukkit.entity.Entity en = e.getValue();
            if (!en.isValid()) continue;
            boolean isItem = en instanceof org.bukkit.entity.Item;
            if (projectile == isItem) continue;
            double d = en.getLocation().distanceSquared(at);
            if (d < best) { best = d; bestKey = e.getKey(); }
        }
        if (bestKey == null) return;
        org.bukkit.entity.Entity en = ses.live.remove(bestKey);
        try { if (en != null) en.remove(); } catch (Throwable ignored) { }
    }

    private static void clearLive(Session ses) {
        for (org.bukkit.entity.Entity e : ses.live.values()) { try { e.remove(); } catch (Throwable ignored) { } }
        ses.live.clear();
        ses.eventIdx = 0;
        ses.appliedEventT = -1;
        ses.breaking.clear();
    }

    /**
     * Move the clock to {@code t} milliseconds. While paused nothing is applied by the playback loop, so a seek would
     * move the index but leave the world showing the old frame - the helper arms {@code forceTick} so exactly one frame
     * is drawn at the new position. The event cursor is moved with it: events are drained in order, so a backward seek
     * that left it alone would skip everything between the two positions.
     */
    private static void seek(Session ses, long t) {
        long duration = ses.times.get(ses.times.size() - 1)[0];
        long target = Math.max(0, Math.min(duration, t));
        ses.startedAt = System.currentTimeMillis() - (long) (target / ses.speed);
        ses.idx = indexAt(ses, target);
        // put the event cursor back to the first event at or after the new position (events drained up to t are gone)
        int lo = 0, hi = ses.events.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (((Long) ses.events.get(mid)[0]) < target) lo = mid + 1;
            else hi = mid;
        }
        ses.eventIdx = lo;
        ses.appliedEventT = -1;
        // anything alive (arrows, dropped items) and any crack overlay belongs to the old position
        clearLive(ses);
        ses.breaking.clear();
        // Equipment, crouch, invisibility and liveness are all DELTAS in the recording: a slot is only
        // written when it changes, so landing at a new time tells you nothing about what a player is
        // holding unless you fold every frame you skipped over. Doing that properly is cheaper and more
        // correct than re-sending stale values, which is what the seek used to do.
        ses.stateIdx = 0;
        reseedState(ses, target);
        if (ses.paused) ses.forceTick = true;
    }

    /**
     * Fold every frame from the start of the recording up to {@code target}, so each puppet's worn
     * equipment, crouch and invisibility match that instant.
     *
     * <p>This is what a seek has to do. Equipment is recorded as a change stream: a slot carries its
     * value on the frame it changes and -1 on every frame after that. Jumping straight to a later frame
     * therefore leaves every slot the player has not touched since as "-1", and the puppet keeps
     * whatever it was holding at the OLD position - which is why somebody appeared to hold the wrong
     * item after skipping ahead.
     *
     * <p>Folding is cheap: it is a pass over the frame list already in memory, a few hundred microseconds
     * for a whole match, and it is run only on a seek rather than per tick.
     */
    private static void reseedState(Session ses, long target) {
        int upto = indexAt(ses, target);
        for (Puppet pu : ses.puppets) {
            // start from "nothing known", so a slot the recording never mentions stays empty rather
            // than inheriting the value from wherever the viewer jumped from
            java.util.Arrays.fill(pu.worn, Integer.MIN_VALUE);
        }
        Map<String, Puppet> byName = new java.util.HashMap<String, Puppet>();
        for (Puppet pu : ses.puppets) byName.put(pu.name, pu);
        for (int i = 0; i < upto && i < ses.frames.size(); i++) {
            Map<String, double[]> fr = ses.frames.get(i);
            for (Map.Entry<String, double[]> e : fr.entrySet()) {
                Puppet pu = byName.get(e.getKey());
                if (pu == null) continue;
                double[] v = e.getValue();
                if (v.length < 13) continue;
                // equipment: 7=held 8=helmet 9=chest 10=legs 11=boots, -1 means unchanged
                int[] eq = {(int) v[7], (int) v[11], (int) v[10], (int) v[9], (int) v[8]};
                for (int slot = 0; slot < 5; slot++)
                    if (eq[slot] >= 0) pu.worn[slot] = eq[slot];
                // crouch and invisibility ride on the same frames
                pu.sneakState = (int) v[6];
                pu.invisible = ((int) v[12] & 8) != 0;
                // a puppet that was dead at the new position must not be left standing
                pu.dead = v[5] <= 0;
            }
        }
        ses.forceEquipment = true;
    }

    private static int indexAt(Session ses, long t) {
        for (int i = 0; i < ses.times.size(); i++) if (ses.times.get(i)[0] >= t) return i;
        return ses.times.size() - 1;
    }

    /** The playback clock: one frame per recorded frame, paced against the wall clock. */
    private static final class Task implements Runnable {
        @Override public void run() {
            if (SESSIONS.isEmpty()) return;
            long now = System.currentTimeMillis();
            for (Map.Entry<UUID, Session> e : new ArrayList<Map.Entry<UUID, Session>>(SESSIONS.entrySet())) {
                Player p = Bukkit.getPlayer(e.getKey());
                Session ses = e.getValue();
                if (p == null || !p.isOnline()) { SESSIONS.remove(e.getKey()); continue; }
                if (ses.paused && !ses.forceTick) continue;
                long t = (long) ((now - ses.startedAt) * ses.speed);
                if (t > ses.times.get(ses.times.size() - 1)[0]) {
                    plugin.getLogger().info("[replay] " + ses.gameId + " finished: " + ses.blocksApplied
                            + " blocks, " + ses.blockErrors + " errors");
                    p.sendMessage(net.h2020.api.core.Messages.get("replay.finished", "blocks", ses.blocksApplied,
                            "failed", ses.blockErrors > 0 ? net.h2020.api.core.Messages.get("replay.finished-failed", "failed", ses.blockErrors) : ""));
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
                            Location at = new Location(p.getWorld(), cur[0], cur[1] + ses.lift + 3.2, cur[2],
                                    (float) cur[3], 35f);
                            p.teleport(at);
                            // keep the camera in the air without throwing "cannot make player fly" every tick
                            if (!p.getAllowFlight()) p.setAllowFlight(true);
                            if (!p.isFlying()) p.setFlying(true);
                        }
                        break;
                    }
                }
                applyBlocks(ses, t, p);              // the islands build themselves as the replay runs
                applyEvents(ses, t, p);              // arrows, dropped items, crack stages, explosions
                applyChat(ses, t, p);                // what was said, as the clock passes each line
                if (ses.ticks++ % 5 == 0) {
                    long total = ses.times.get(ses.times.size() - 1)[0];
                    actionBar(p, ChatColor.GRAY + clock(Math.min(t, total)) + ChatColor.DARK_GRAY + " / "
                            + ChatColor.GRAY + clock(total) + ChatColor.DARK_GRAY + "  "
                            + ChatColor.YELLOW + ses.speed + "x"
                            + (ses.paused ? ChatColor.RED + "  paused" : "")
                            + (ses.follow != null ? ChatColor.AQUA + "  " + ses.follow : ""));
                }
                int idx = indexAt(ses, t);
                if (idx == ses.idx) continue;
                ses.idx = idx;
                Map<String, double[]> frame = ses.frames.get(idx);
                for (Puppet pu : ses.puppets) {
                    double[] v = frame.get(pu.name);
                    if (v == null) continue;
                    boolean dead = v[5] <= 0;
                    if (dead && pu.visible) { pu.npc.destroy(p); pu.visible = false; continue; }
                    if (!dead && !pu.visible) {
                        pu.npc.show(p);
                        pu.visible = true;
                        pu.worn = new int[]{-1, -1, -1, -1, -1};
                        pu.sneakState = -1;
                        pu.invisible = false;
                        pu.label = null;
                        // force the next frame to set every equipment slot: an untouched slot renders as
                        // whatever the packet default is, which is not "empty"
                        java.util.Arrays.fill(pu.worn, Integer.MIN_VALUE);
                    }
                    if (dead) continue;
                    pu.npc.moveTo(p, v[0], v[1] + ses.lift, v[2], (float) v[3], (float) v[4]);
                    // the frame after a seek applies every slot, then the flag drops and only real
                    // changes are sent again
                    // equipment: held item and the four armour slots, sent only when they change.
                    // Minecraft slots are 0 held, 1 boots, 2 leggings, 3 chestplate, 4 helmet.
                    int[] eq = {(int) v[7], (int) v[11], (int) v[10], (int) v[9], (int) v[8]};
                    // After a seek the folded state in worn[] is correct but has never been SENT: the
                    // frame at the new position carries -1 for every slot the player did not change on
                    // that exact tick, and -1 means "unchanged" and gets skipped. Push the whole folded
                    // set first, then let this frame's own deltas land on top of it.
                    if (ses.forceEquipment) {
                        for (int slot = 0; slot < 5; slot++)
                            if (pu.worn[slot] != Integer.MIN_VALUE)
                                pu.npc.setEquipment(p, slot, pu.worn[slot]);
                    }
                    for (int slot = 0; slot < 5; slot++) {
                        int packed = eq[slot];
                        // -1 means "unchanged since the previous frame", and 0 is a real EMPTY slot -
                        // skipping 0 as if it were nothing is what left a puppet holding an item after
                        // the player had put it away.
                        if (packed < 0) continue;
                        if (packed == pu.worn[slot] && !ses.forceEquipment) continue;
                        pu.worn[slot] = packed;
                        pu.npc.setEquipment(p, slot, packed);
                    }
                    // animations: crouching, arm swing, hurt flash, eating - the things that make a puppet look alive
                    int flags = (int) v[12];
                    boolean invis = (flags & 8) != 0;
                    if (invis != pu.invisible) { pu.invisible = invis; pu.npc.setInvisible(p, invis); }
                    int sneak = (int) v[6];
                    if (sneak != pu.sneakState) {
                        pu.sneakState = sneak;
                        pu.npc.setSneaking(p, sneak != 0);
                    }
                    if ((flags & 2) != 0) {                               // hurt
                        pu.npc.animate(p, 1);
                        p.playSound(new Location(p.getWorld(), v[0], v[1], v[2]), org.bukkit.Sound.HURT_FLESH, 1f, 1f);
                        p.getWorld().playEffect(new Location(p.getWorld(), v[0], v[1] + 1, v[2]),
                                org.bukkit.Effect.CRIT, 0);
                    }
                    if ((flags & 4) != 0) pu.npc.animate(p, 3);          // eating
                    if ((flags & 1) != 0) pu.npc.animate(p, 0);          // arm swing
                    int hpNow = (int) Math.max(0, Math.min(20, v[5]));
                    StringBuilder bar = new StringBuilder(ChatColor.DARK_GRAY + "[");
                    for (int h = 0; h < 10; h++) {
                        boolean full = h < Math.round(hpNow / 2f);
                        bar.append(full ? (hpNow > 10 ? ChatColor.GREEN : ChatColor.GOLD) : ChatColor.DARK_GRAY)
                                .append('|');
                    }
                    bar.append(ChatColor.DARK_GRAY + "]");
                    String label = pu.name + ChatColor.GRAY + " " + pu.team + " " + bar + ChatColor.RED + " " + hpNow;
                    if (!label.equals(pu.label)) { pu.label = label; pu.npc.setLabel(p, label); }
                }
                ses.forceTick = false;      // the one frame a seek asked for has been drawn
                // every puppet has now been sent its whole folded equipment set; from here only real
                // changes go out again
                ses.forceEquipment = false;
            if (ses.ticks % 5 == 0) replayBoard(p, ses);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ parsing

    /** Text between two markers (the recording format is ours, so this is enough). */
    private static String between(String line, String open, String close) {
        int i = line.indexOf(open);
        if (i < 0) return null;
        int j = i + open.length();
        int end = line.lastIndexOf(close);
        if (end <= j) return null;
        return line.substring(j, end);
    }

    /**
     * Pin a mob in place the way the live shop keeper is pinned.
     *
     * <p>In 1.8 there is no Bukkit API for NoAI, so this reaches the NMS handle and calls
     * {@code EntityInsentient.k(true)} - the same call ShopNpc makes. Also silent and invulnerable, so a
     * replay cannot have its keepers drift, hum, or be killed by a stray explosion.
     *
     * <p>Reflection-free and compile-time safe on purpose: the replay module already compiles against the
     * same v1_8_R3 server jar the live shop does, so there is no reason to pay for reflection here.
     */
    private static void still(org.bukkit.entity.Entity e) {
        try {
            net.minecraft.server.v1_8_R3.EntityInsentient nms =
                    (net.minecraft.server.v1_8_R3.EntityInsentient)
                            ((org.bukkit.craftbukkit.v1_8_R3.entity.CraftEntity) e).getHandle();
            nms.k(true);        // NoAI - this is what actually stops the wandering
            nms.b(true);        // silent
            java.lang.reflect.Field inv =
                    net.minecraft.server.v1_8_R3.Entity.class.getDeclaredField("invulnerable");
            inv.setAccessible(true);
            inv.setBoolean(nms, true);
        } catch (Throwable ignored) {
            // a keeper that still wanders is better than a replay that fails to open
        }
    }

    /**
     * One floating line of text, the way the live shop's holograms look.
     *
     * <p>An invisible marker ArmorStand, because that is what the shop uses and it renders identically for a
     * spectator without needing the hologram module.
     */
    private static void sign(World w, Location at, String text) {
        if (text == null || text.isEmpty()) return;
        try {
            org.bukkit.entity.ArmorStand stand = w.spawn(at, org.bukkit.entity.ArmorStand.class);
            stand.setVisible(false);
            stand.setGravity(false);
            stand.setSmall(true);
            stand.setMarker(true);
            stand.setCustomName(text);
            stand.setCustomNameVisible(true);
        } catch (Throwable ignored) {
            // a replay that loses one label still plays
        }
    }

    // ---------------------------------------------------------------- replay shop keepers are inert

    /** Worlds a replay is currently presenting, so the click guards only touch replays. */
    private static final java.util.Set<java.util.UUID> REPLAY_WORLDS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * A shop keeper in a replay is scenery: it must never open a menu.
     *
     * <p>The live game gets away with real villagers because GameListener cancels the interaction unless the
     * player is actually playing a game - and in a replay nobody is playing one, so nothing cancelled it and
     * right-clicking opened the shop or the upgrade menu over the replay. Cancelling here, at MONITOR priority
     * on every path that can open a villager or a stand, keeps the viewer a spectator.
     */
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onShopClick(org.bukkit.event.player.PlayerInteractEntityEvent e) {
        if (e.getPlayer().getWorld() != null && REPLAY_WORLDS.contains(e.getPlayer().getWorld().getUID())) {
            e.setCancelled(true);
        }
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onShopClickAt(org.bukkit.event.player.PlayerInteractAtEntityEvent e) {
        if (e.getPlayer().getWorld() != null && REPLAY_WORLDS.contains(e.getPlayer().getWorld().getUID())) {
            e.setCancelled(true);
        }
    }

    /** An inventory a replay somehow opened (a stale menu, a plugin) closes rather than trapping the viewer. */
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onInventoryOpen(org.bukkit.event.inventory.InventoryOpenEvent e) {
        if (e.getPlayer().getWorld() == null) return;
        if (!REPLAY_WORLDS.contains(e.getPlayer().getWorld().getUID())) return;
        // the replay's own control menus are opened deliberately and are not inventories
        if (e.getInventory() == null || e.getInventory().getHolder() == null) e.setCancelled(true);
    }

    /** Static entities that were in the game world (shops, generators, decorations) come back as real entities. */
    private static List<org.bukkit.entity.Entity> spawnNpcs(World w, List<Object[]> list) {
        List<org.bukkit.entity.Entity> out = new ArrayList<org.bukkit.entity.Entity>();
        for (Object[] e : list) {
            try {
                String kindName = (String) e[2];
                // "SHOP"/"UPGRADES" are the two shop keepers. They are rebuilt the way the live game builds
                // them - a farmer for the item shop, a librarian for upgrades, with the same two-line sign -
                // rather than as a bare villager, so a replay looks like the game it is replaying.
                // "SHOP"/"UPGRADES" are the current recording format. Older files wrote a bare "VILLAGER"
                // with the label in the last field, so a labelled villager is treated as a shop keeper too -
                // otherwise every existing replay would lose its profession and, worse, its click guard.
                String labelField = e.length > 6 && e[6] != null ? (String) e[6] : "";
                boolean legacyShop = "VILLAGER".equals(kindName) && !labelField.isEmpty();
                boolean shop = "SHOP".equals(kindName) || (legacyShop && !labelField.toLowerCase().contains("upgrade"));
                boolean upgrades = "UPGRADES".equals(kindName)
                        || (legacyShop && labelField.toLowerCase().contains("upgrade"));
                org.bukkit.entity.EntityType type = shop || upgrades
                        ? org.bukkit.entity.EntityType.VILLAGER
                        : org.bukkit.entity.EntityType.valueOf(kindName);
                Location at = new Location(w, (Double) e[3], (Double) e[4], (Double) e[5]);
                org.bukkit.entity.Entity spawned = w.spawnEntity(at, type);
                String label = e.length > 6 && e[6] != null ? (String) e[6] : "";
                if (spawned instanceof org.bukkit.entity.ArmorStand) ((org.bukkit.entity.ArmorStand) spawned).setVisible(false);
                if (spawned instanceof org.bukkit.entity.Creature) {
                    ((org.bukkit.entity.Creature) spawned).setTarget(null);   // no aggro
                    // every static NPC from a recording is scenery: pin it, or a stray mob walks out of the
                    // shop it was recorded standing in
                    if (!(spawned instanceof org.bukkit.entity.Villager)) still(spawned);
                }
                if (spawned instanceof org.bukkit.entity.Villager && (shop || upgrades)) {
                    org.bukkit.entity.Villager v = (org.bukkit.entity.Villager) spawned;
                    v.setProfession(shop ? org.bukkit.entity.Villager.Profession.FARMER
                            : org.bukkit.entity.Villager.Profession.LIBRARIAN);
                    v.setAdult();
                    v.setRemoveWhenFarAway(false);
                    v.setCanPickupItems(false);
                    // NoAI, exactly as the live shop keeper does it. Clearing the target is not enough: a
                    // villager has its own wander goal and walks off the pad within a second or two.
                    still(v);
                    // the signage the live shop carries: the name, then the prompt
                    sign(w, at.clone().add(0, 2.55, 0), label);
                    sign(w, at.clone().add(0, 2.25, 0), "\u00a7e\u00a7lRIGHT CLICK");
                }
                if (spawned instanceof org.bukkit.entity.LivingEntity && !(shop || upgrades)) {
                    // a shop keeper gets its label from the floating sign, not from a name tag, so skip it
                    // here or the villager shows the name twice
                    org.bukkit.entity.LivingEntity le = (org.bukkit.entity.LivingEntity) spawned;
                    if (!label.isEmpty()) {
                        le.setCustomName(label);
                        le.setCustomNameVisible(true);
                    }
                }
                out.add(spawned);
            } catch (Throwable ignored) { }
        }
        return out;
    }

    /** Human name for a game type id, the way the lobby menu shows it. */
    /** modeName for the menu, which lives in its own class. */
    public static String modeNamePublic(String id) { return modeName(id); }

    /** Start a replay from the menu: the same path /replay start takes, at normal speed. */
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
}
