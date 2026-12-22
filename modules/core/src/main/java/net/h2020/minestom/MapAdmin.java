package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Map-admin subcommands ported from main's AdminCommand: {@code edit <map> [leave|selftest]}, {@code setlobby},
 * {@code setpoi}, {@code teamshift}, {@code maptag}, {@code tags} and {@code maplist}. Also shared by the
 * {@code /h2020} command in the api module so both roots behave identically.
 */
public final class MapAdmin {

    private static final String[] TEAM_COLORS = {"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"};
    private static final String[] TEAMSHIFT_KEYS = {"spawn", "bed", "generator", "shop", "upgrades", "base"};
    private static final String TEAM_COLOURS = "red, blue, green, yellow, aqua, white, pink, gray";

    private MapAdmin() { }

    // ------------------------------------------------------------------ /lattice edit

    public static void edit(CommandSender s, String[] a, MapCatalog catalog, MapEditService ed) {
        if (ed == null) { s.sendMessage("\u00a7cThe editor is not running"); return; }
        if (a.length == 0) {
            s.sendMessage("\u00a7c/h2020 edit <map> [leave|selftest]");
            s.sendMessage("\u00a7a/lattice edit main - the main lobby (spawn and NPC pads)");
            s.sendMessage("\u00a7a/lattice edit <map> - an arena");
            StringBuilder names = new StringBuilder();
            for (MapInfo t : catalog.allIncludingDisabled()) {
                if (names.length() > 0) names.append(", ");
                names.append(t.name());
            }
            s.sendMessage("\u00a7aMaps: " + names);
            return;
        }
        // map names contain spaces, so the sub-command is the LAST word and everything between is the name
        if (a.length >= 2 && a[1].equalsIgnoreCase("wizard")) {
            String mapName = a[0];
            s.sendMessage("\u00a7b\u00a7lArena wizard \u00a7r" + ed.wizardPlan(mapName));
            if (a.length >= 3) {
                try {
                    s.sendMessage("\u00a77" + ed.wizardDryRun(mapName, Integer.parseInt(a[2])));
                } catch (NumberFormatException ignored) { }
            }
            return;
        }
        if (a.length >= 3 && a[1].equalsIgnoreCase("opentest")) {
            Player target = findPlayer(a[2]);
            if (target == null) { s.sendMessage("\u00a7cNo player " + a[2]); return; }
            InstanceContainer before = target.getInstance() instanceof InstanceContainer c ? c : null;
            String err = ed.open(target, a[0]);
            if (err != null) { s.sendMessage("\u00a7c" + err); return; }
            InstanceContainer now = target.getInstance() instanceof InstanceContainer c ? c : null;
            boolean moved = now != null && now != before;
            int kit = 0;
            for (int i = 0; i < target.getInventory().getSize(); i++)
                if (!target.getInventory().getItemStack(i).isAir()) kit++;
            boolean flying = target.isFlying();
            boolean left = ed.leave(target);
            s.sendMessage("\u00a7aopentest " + a[0] + ": world " + (moved ? "editor" : "unchanged")
                    + ", " + target.getUsername() + " was in " + target.getGameMode()
                    + " with " + kit + " setup item(s), flying=" + flying + ", left=" + left);
            return;
        }
        if (a.length >= 4 && a[1].equalsIgnoreCase("picktest")) {
            int bx = (int) parseDouble(a[2], 0), by = (int) parseDouble(a[3], 64), bz = (int) parseDouble(a[4], 0);
            MapEditor.Point loc = MapEditService.picker(new BlockVec(bx, by, bz));
            s.sendMessage("\u00a7apicktest: block " + bx + "," + by + "," + bz
                    + " -> point " + loc.x() + "," + loc.y() + "," + loc.z());
            return;
        }
        boolean wantsTest = a.length >= 2 && a[a.length - 1].equalsIgnoreCase("selftest");
        if (wantsTest) {
            String mapName = join(a, 0, a.length - 1);
            s.sendMessage("\u00a7a" + ed.selftest(mapName));
            return;
        }
        boolean wantsLeave = a.length == 1 && a[0].equalsIgnoreCase("leave")
                || a.length >= 2 && a[a.length - 1].equalsIgnoreCase("leave");
        if (wantsLeave) {
            if (!(s instanceof Player who)) {
                s.sendMessage("\u00a7cOnly a player can use the map editor - run it in game.");
                return;
            }
            if (!ed.leave(who)) s.sendMessage("\u00a7cYou are not in the map editor.");
            return;
        }
        if (!(s instanceof Player who)) {
            s.sendMessage("\u00a7cOnly a player can use the map editor - run it in game.");
            return;
        }
        String mapName = join(a, 0, a.length);
        String err = ed.open(who, mapName);
        if (err != null) s.sendMessage("\u00a7c" + err);
    }

    // ------------------------------------------------------------------ /lattice setlobby

    public static void setlobby(CommandSender s, String[] a) {
        if (!(s instanceof Player who)) {
            s.sendMessage("\u00a7crun this in game, standing where the point should be");
            return;
        }
        if (a.length < 1) { s.sendMessage("\u00a7c/lattice setlobby <spawn|npc> [npc-id]"); return; }
        String family = Lobby.familyOf(who);
        if (family == null) family = Lobby.MAIN;
        String key = Lobby.spawnKey(family);
        Pos at = who.getPosition();
        int bx = (int) Math.floor(at.x()), by = (int) Math.floor(at.y()), bz = (int) Math.floor(at.z());
        if (a[0].equalsIgnoreCase("spawn")) {
            Lobby.persistSpawn(family, at);
            s.sendMessage("\u00a7aspawn for hub '" + key + "' set to " + bx + "," + by + "," + bz
                    + " yaw " + Math.round(at.yaw()));
            return;
        }
        if (a[0].equalsIgnoreCase("npc")) {
            if (a.length < 2) {
                s.sendMessage("\u00a7c/lattice setlobby npc <npc-id> - ids: " + String.join(", ", LobbyNpcs.ids()));
                return;
            }
            String id = a[1].toLowerCase(Locale.ROOT);
            LobbyNpcs npcs = Lobby.npcsFor(family);
            boolean ok = npcs != null && npcs.move(id, at);
            s.sendMessage(ok
                    ? "\u00a7anpc '" + id + "' in hub '" + key + "' moved to " + bx + "," + by + "," + bz
                    : "\u00a7cno npc '" + id + "' - ids: " + String.join(", ", LobbyNpcs.ids()));
            return;
        }
        s.sendMessage("\u00a7c/lattice setlobby <spawn|npc> [npc-id]");
    }

    // ------------------------------------------------------------------ /lattice setpoi

    public static void setpoi(CommandSender s, String[] raw, MapCatalog catalog) {
        if (raw.length < 2) { s.sendMessage("\u00a7c/h2020 setpoi <map> <key> [head]"); return; }
        List<String> tokens = new ArrayList<String>(java.util.Arrays.asList(raw));
        boolean head = !tokens.isEmpty() && tokens.get(tokens.size() - 1).equalsIgnoreCase("head");
        if (head) tokens.remove(tokens.size() - 1);
        if (tokens.size() < 2) { s.sendMessage("\u00a7c/h2020 setpoi <map> <key> [head]"); return; }

        double x, y, z, yaw = 0;
        String mapName, key;
        if (s instanceof Player who) {
            MapEditor.Point at = MapEditService.picker(who);
            x = at.x(); y = at.y(); z = at.z(); yaw = at.yaw();
            key = tokens.get(tokens.size() - 1);
            mapName = join(tokens, 0, tokens.size() - 1);
        } else {
            if (tokens.size() < 5) {
                s.sendMessage("\u00a7cFrom console: /h2020 setpoi <map> <key> <x> <y> <z>");
                return;
            }
            // console: map key x y z (map names with spaces are supported by taking the last 3 as coords)
            int n = tokens.size();
            x = parseDouble(tokens.get(n - 3), 0);
            y = parseDouble(tokens.get(n - 2), 64);
            z = parseDouble(tokens.get(n - 1), 0);
            key = tokens.get(n - 4);
            mapName = join(tokens, 0, n - 4);
        }
        Path dir = catalog.folderOf(mapName);
        if (dir == null || !Files.isRegularFile(dir.resolve(MapEditor.MAP_YML))) {
            s.sendMessage("\u00a7cUnknown map " + mapName);
            return;
        }
        boolean ok = MapEditor.setPoint(dir, key, x, y, z, (float) yaw, head);
        if (ok) catalog.reload();
        s.sendMessage(ok
                ? "\u00a7aSet " + key + " on " + mapName + " at " + (int) Math.floor(x) + ","
                + (int) Math.floor(y) + "," + (int) Math.floor(z) + " (maps reloaded)"
                : "\u00a7cCould not write map.yml for " + mapName + " at " + dir
                + " (dir=" + Files.isDirectory(dir) + ", map.yml=" + Files.isRegularFile(dir.resolve(MapEditor.MAP_YML)) + ")");
    }

    // ------------------------------------------------------------------ /lattice teamshift

    public static void teamshift(CommandSender s, String[] raw, MapCatalog catalog, MapEditService ed) {
        if (raw.length < 2) {
            s.sendMessage("\u00a7c/lattice teamshift <map> swap <colourA> <colourB> | rotate <1-7> | offset <colour> <dx> <dy> <dz>");
            return;
        }
        List<String> tokens = new ArrayList<String>(java.util.Arrays.asList(raw));
        int modeIdx = -1;
        for (int i = 1; i < tokens.size(); i++) {
            String t = tokens.get(i).toLowerCase(Locale.ROOT);
            if (t.equals("swap") || t.equals("rotate") || t.equals("offset")) { modeIdx = i; break; }
        }
        String mapName = modeIdx > 0 ? join(tokens, 0, modeIdx) : tokens.get(0);
        if (modeIdx < 0) {
            s.sendMessage("\u00a7c/lattice teamshift <map> swap <colourA> <colourB> | rotate <1-7> | offset <colour> <dx> <dy> <dz>");
            return;
        }
        MapInfo t = catalog.resolveAny(mapName);
        if (ed != null && (ed.inSession(mapName) || (t != null && ed.inSession(t.name())))) {
            s.sendMessage("\u00a7cThe editor for " + mapName + " is open - close it before shifting team points.");
            return;
        }
        if (t == null) { s.sendMessage("\u00a7cNo map " + mapName); return; }
        Path dir = catalog.folderOf(t);
        if (dir == null || !Files.isDirectory(dir)) {
            s.sendMessage("\u00a7cNo map folder for " + mapName);
            return;
        }
        String mode = tokens.get(modeIdx).toLowerCase(Locale.ROOT);
        List<String> rest = tokens.subList(modeIdx + 1, tokens.size());

        if (mode.equals("swap")) {
            if (rest.size() < 2) {
                s.sendMessage("\u00a7c/lattice teamshift <map> swap <colourA> <colourB>");
                return;
            }
            String ca = teamColor(rest.get(0)), cb = teamColor(rest.get(1));
            if (ca == null || cb == null) {
                s.sendMessage("\u00a7cUnknown colour. Colours: " + TEAM_COLOURS);
                return;
            }
            if (ca.equals(cb)) { s.sendMessage("\u00a7cPick two different colours."); return; }
            List<String> present = existingTeams(t);
            if (!present.contains(ca) || !present.contains(cb)) {
                s.sendMessage("\u00a7cBoth colours must exist on " + t.name() + " - " + ca + " and " + cb
                        + " are not both set.");
                return;
            }
            Map<String, List<MapEditor.Point>> aa = new LinkedHashMap<String, List<MapEditor.Point>>();
            Map<String, List<MapEditor.Point>> bb = new LinkedHashMap<String, List<MapEditor.Point>>();
            Map<String, List<MapEditor.Point>> all = MapEditor.readPoints(dir);
            for (String k : TEAMSHIFT_KEYS) {
                aa.put(k, new ArrayList<MapEditor.Point>(all.getOrDefault(teamKey(ca, k), List.of())));
                bb.put(k, new ArrayList<MapEditor.Point>(all.getOrDefault(teamKey(cb, k), List.of())));
            }
            int moved = 0;
            boolean ok = true;
            for (String k : TEAMSHIFT_KEYS) {
                if (!writeTeamPoints(dir, ca, k, bb.get(k)) || !writeTeamPoints(dir, cb, k, aa.get(k))) {
                    ok = false; break;
                }
                if (!aa.get(k).isEmpty()) moved++;
                if (!bb.get(k).isEmpty()) moved++;
            }
            if (!ok) {
                s.sendMessage("\u00a7cCould not write the swapped team points into " + mapName + "'s map.yml.");
                return;
            }
            catalog.reload();
            s.sendMessage("\u00a7ateamshift " + t.name() + ": swapped " + ca + " and " + cb + ", "
                    + moved + " key(s) moved.");
            return;
        }

        if (mode.equals("rotate")) {
            if (rest.size() < 1) { s.sendMessage("\u00a7c/lattice teamshift <map> rotate <1-7>"); return; }
            int n = parseInt(rest.get(0), -1);
            if (n < 1 || n > 7) { s.sendMessage("\u00a7crotate needs a number from 1 to 7."); return; }
            List<String> teams = existingTeams(t);
            if (teams.size() < 2) {
                s.sendMessage("\u00a7cNo team points to rotate on " + t.name() + ".");
                return;
            }
            Map<String, List<MapEditor.Point>> all = MapEditor.readPoints(dir);
            Map<String, List<MapEditor.Point>> old = new LinkedHashMap<String, List<MapEditor.Point>>();
            for (String c : teams)
                for (String k : TEAMSHIFT_KEYS)
                    old.put(teamKey(c, k), new ArrayList<MapEditor.Point>(
                            all.getOrDefault(teamKey(c, k), List.of())));
            int moved = 0;
            boolean ok = true;
            for (int i = 0; i < teams.size() && ok; i++) {
                String target = teams.get(i);
                String source = teams.get((i + n) % teams.size());
                for (String k : TEAMSHIFT_KEYS) {
                    List<MapEditor.Point> pts = old.getOrDefault(teamKey(source, k), List.of());
                    if (!writeTeamPoints(dir, target, k, pts)) { ok = false; break; }
                    if (!pts.isEmpty()) moved++;
                }
            }
            if (!ok) {
                s.sendMessage("\u00a7cCould not write the rotated team points into " + mapName + "'s map.yml.");
                return;
            }
            catalog.reload();
            s.sendMessage("\u00a7ateamshift " + t.name() + ": rotated " + n + " position(s) through "
                    + teams.size() + " team(s), " + moved + " key(s) moved.");
            return;
        }

        if (mode.equals("offset")) {
            if (rest.size() < 4) {
                s.sendMessage("\u00a7c/lattice teamshift <map> offset <colour> <dx> <dy> <dz>");
                return;
            }
            String c = teamColor(rest.get(0));
            if (c == null) { s.sendMessage("\u00a7cUnknown colour. Colours: " + TEAM_COLOURS); return; }
            double dx = parseDouble(rest.get(1), Double.NaN);
            double dy = parseDouble(rest.get(2), Double.NaN);
            double dz = parseDouble(rest.get(3), Double.NaN);
            if (Double.isNaN(dx) || Double.isNaN(dy) || Double.isNaN(dz)
                    || Double.isInfinite(dx) || Double.isInfinite(dy) || Double.isInfinite(dz)) {
                s.sendMessage("\u00a7cOffsets must be numbers (dy may be negative).");
                return;
            }
            Map<String, List<MapEditor.Point>> all = MapEditor.readPoints(dir);
            int moved = 0;
            boolean ok = true;
            for (String k : TEAMSHIFT_KEYS) {
                List<MapEditor.Point> pts = all.getOrDefault(teamKey(c, k), List.of());
                if (pts.isEmpty()) continue;
                List<MapEditor.Point> shifted = new ArrayList<MapEditor.Point>();
                for (MapEditor.Point l : pts)
                    shifted.add(new MapEditor.Point(l.x() + dx, l.y() + dy, l.z() + dz, l.yaw()));
                if (!writeTeamPoints(dir, c, k, shifted)) { ok = false; break; }
                moved++;
            }
            if (!ok) {
                s.sendMessage("\u00a7cCould not write the offset team points into " + mapName + "'s map.yml.");
                return;
            }
            if (moved == 0) {
                s.sendMessage("\u00a7cNo team." + c + ".* points on " + t.name() + ".");
                return;
            }
            catalog.reload();
            s.sendMessage("\u00a7ateamshift " + t.name() + ": offset " + c + " by " + dx + ", " + dy
                    + ", " + dz + ", " + moved + " key(s) moved.");
            return;
        }
        s.sendMessage("\u00a7c/lattice teamshift <map> swap <colourA> <colourB> | rotate <1-7> | offset <colour> <dx> <dy> <dz>");
    }

    // ------------------------------------------------------------------ /lattice maptag, tags, maplist, modes

    public static void maptag(CommandSender s, String[] raw, MapCatalog catalog) {
        if (raw.length < 2) { s.sendMessage("\u00a7c/h2020 maptag <map> <tag,tag|->"); return; }
        List<String> tokens = new ArrayList<String>(java.util.Arrays.asList(raw));
        String tagSpec = tokens.get(tokens.size() - 1);
        String mapName = join(tokens, 0, tokens.size() - 1);
        MapInfo t = catalog.resolveAny(mapName);
        if (t == null) { s.sendMessage("\u00a7cNo map " + mapName); return; }
        Path dir = catalog.folderOf(t);
        if (dir == null) { s.sendMessage("\u00a7cNo map folder for " + mapName); return; }
        List<String> tags = new ArrayList<String>();
        if (!tagSpec.equals("-")) {
            for (String x : tagSpec.split(",")) {
                String tag = x.trim().toLowerCase(Locale.ROOT);
                if (!tag.isEmpty()) tags.add(tag);
            }
        }
        try {
            MapEditor.writeTags(dir, tags);
        } catch (Exception e) {
            s.sendMessage("\u00a7cCould not write tags: " + e.getMessage());
            return;
        }
        catalog.reload();
        s.sendMessage("\u00a7aTags for " + t.name() + ": " + (tags.isEmpty() ? "none" : String.join(", ", tags)));
    }

    public static void tags(CommandSender s, MapCatalog catalog) {
        Map<String, int[]> sum = catalog.tagSummary();
        if (sum.isEmpty()) { s.sendMessage("\u00a7aNo tags on any map."); return; }
        for (Map.Entry<String, int[]> e : sum.entrySet())
            s.sendMessage("\u00a7c" + e.getKey() + "\u00a7a - " + e.getValue()[0] + " map(s), "
                    + (e.getValue()[1] == 1 ? "DISABLED" : "enabled"));
    }

    public static void maplist(CommandSender s, String[] a, MapCatalog catalog) {
        if (a.length < 1) { s.sendMessage("\u00a7c/lattice maplist <mode-id>"); return; }
        GameModes.Mode gm = GameModes.byId(a[0]);
        if (gm == null) { s.sendMessage("\u00a7cunknown mode " + a[0]); return; }
        List<String> names = new ArrayList<String>();
        List<String> lob = new ArrayList<String>();
        for (MapInfo t : catalog.allIncludingDisabled()) {
            if (t.family() == null || !t.family().equalsIgnoreCase(gm.family())) continue;
            if (t.name() == null || t.name().isEmpty()) continue;
            List<Integer> counts = t.teams();
            if (counts != null && !counts.isEmpty() && !counts.contains(gm.teams())) continue;
            if (t.tags() != null && t.tags().contains("lobby")) { lob.add(t.name()); continue; }
            names.add(t.name());
        }
        s.sendMessage("\u00a7amaplist " + gm.id() + ": " + names.size() + " maps (selector view)");
        s.sendMessage("\u00a7a  lobbies excluded by the filter: " + lob.size()
                + (lob.isEmpty() ? "" : " -> " + String.join(", ", lob)));
    }

    public static void modes(CommandSender s) {
        for (String fam : new String[]{"BEDWARS", "SKYWARS", "DUELS", "PRACTICE"}) {
            StringBuilder line = new StringBuilder();
            for (GameModes.Mode m : GameModes.of(fam))
                line.append("  ").append(m.id()).append(" (").append(m.teams()).append("x")
                        .append(m.teamSize()).append(")");
            s.sendMessage("\u00a7a" + fam + ":" + (line.length() == 0 ? "  none" : line.toString()));
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String teamColor(String raw) {
        if (raw == null) return null;
        for (String c : TEAM_COLORS) if (c.equalsIgnoreCase(raw)) return c;
        return null;
    }

    private static String teamKey(String c, String suffix) {
        return "team." + c + "." + suffix;
    }

    private static List<String> existingTeams(MapInfo t) {
        List<String> out = new ArrayList<String>();
        if (t == null) return out;
        for (String c : TEAM_COLORS) {
            for (String k : TEAMSHIFT_KEYS) {
                if (!t.pointsOf(teamKey(c, k)).isEmpty()) { out.add(c); break; }
            }
        }
        return out;
    }

    private static boolean writeTeamPoints(Path dir, String c, String suffix, List<MapEditor.Point> pts) {
        return MapEditor.writePointList(dir, teamKey(c, suffix), pts);
    }

    public static Player findPlayer(String name) {
        if (name == null) return null;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUsername().equalsIgnoreCase(name)) return p;
        for (String fam : new String[]{Lobby.MAIN, Lobby.BEDWARS, Lobby.SKYWARS, Lobby.DUELS, Lobby.PRACTICE}) {
            InstanceContainer inst = Lobby.MAIN.equals(fam) ? Lobby.instance() : Lobby.instanceFor(fam);
            if (inst == null) continue;
            for (Player p : inst.getPlayers()) if (p.getUsername().equalsIgnoreCase(name)) return p;
        }
        Games g = Games.current();
        if (g != null) {
            for (InstanceContainer inst : g.entries().keySet())
                for (Player p : inst.getPlayers())
                    if (p.getUsername().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    private static String join(String[] a, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end && i < a.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(a[i]);
        }
        return sb.toString();
    }

    private static String join(List<String> a, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end && i < a.size(); i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(a.get(i));
        }
        return sb.toString();
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }

    private static double parseDouble(String s, double def) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return def; }
    }
}
