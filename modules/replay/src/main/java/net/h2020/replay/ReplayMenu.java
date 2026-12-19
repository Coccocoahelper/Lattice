package net.h2020.replay;

import net.h2020.api.gui.ItemBuilder;
import net.h2020.api.gui.Menu;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Recent Games menu, the way Hypixel shows replays: a chest of one item per recorded game, a row of filters
 * along the bottom, and arrow buttons to page through them. Ported to Minestom inventories and API Menu clicks.
 */
public final class ReplayMenu {

    private static final class Entry {
        final String id;
        final String mode;
        final String family;
        final String map;
        final int players;
        final long size;
        final long when;
        Entry(String id, String mode, String family, String map, int players, long size, long when) {
            this.id = id; this.mode = mode; this.family = family; this.map = map;
            this.players = players; this.size = size; this.when = when;
        }
    }

    private static final class View {
        String family = "all";
        boolean oldestFirst;
        int page;
    }

    private static final Map<java.util.UUID, View> VIEWS = new java.util.HashMap<java.util.UUID, View>();
    private static final int ROWS = 6;
    private static final int PER_PAGE = 45;

    private ReplayMenu() {}

    /** Build the menu for a player without opening it and return a one-line summary per slot. */
    public static List<String> describe(Player p, int page, String family, boolean oldestFirst) {
        List<String> out = new ArrayList<String>();
        List<Entry> all = read();
        List<Entry> shown = new ArrayList<Entry>();
        for (Entry e : all) if (family.equals("all") || family.equals(e.family)) shown.add(e);
        if (oldestFirst) Collections.reverse(shown);
        out.add("title=Recent Games family=" + family + " page=" + (page + 1) + " matched=" + shown.size()
                + " of " + all.size());
        int from = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < shown.size(); i++) {
            Entry e = shown.get(from + i);
            out.add("slot " + i + " = " + e.id + " [" + e.family + "] " + e.mode
                    + (e.map == null ? "" : " on " + e.map) + " players=" + e.players);
        }
        out.add("bar: [compass: mode=" + family + " -> " + familyLore(family) + "] prev,next | sort | close");
        return out;
    }

    public static void open(Player p) {
        View v = VIEWS.get(p.getUuid());
        if (v == null) { v = new View(); VIEWS.put(p.getUuid(), v); }
        show(p, v);
    }

    static String familyLore(String family) {
        String[] ids = {"all", "bedwars", "skywars", "duels", "practice"};
        String[] names = {"All games", "Bed Wars", "SkyWars", "Duels", "Practice"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ids.length; i++) {
            if (b.length() > 0) b.append(", ");
            boolean on = ids[i].equals(family);
            b.append(on ? "GREEN(" + names[i] + ")" : names[i]);
        }
        return b.toString();
    }

    public static String familyOf(Player p) {
        View v = VIEWS.get(p.getUuid());
        return v == null ? "all" : v.family;
    }

    private static void show(Player p, View v) {
        List<Entry> all = read();
        List<Entry> shown = new ArrayList<Entry>();
        for (Entry e : all) if (v.family.equals("all") || v.family.equals(e.family)) shown.add(e);
        if (v.oldestFirst) Collections.reverse(shown);

        int pages = Math.max(1, (shown.size() + PER_PAGE - 1) / PER_PAGE);
        if (v.page >= pages) v.page = pages - 1;
        if (v.page < 0) v.page = 0;

        String title = "\u00a78Recent Games"
                + (v.family.equals("all") ? "" : "\u00a78 - \u00a7f" + cap(v.family))
                + "\u00a78 (" + (v.page + 1) + "/" + pages + ")";
        Menu m = new Menu(title, ROWS);

        int from = v.page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < shown.size(); i++) {
            final Entry e = shown.get(from + i);
            m.set(i, icon(e), (Player clicker, boolean right) -> {
                clicker.closeInventory();
                ReplayViewer.startFromMenu(clicker, e.id);
            });
        }

        int bar = PER_PAGE;
        m.set(bar, familyItem(v.family), (Player c, boolean right) -> {
            String[] order = {"all", "bedwars", "skywars", "duels", "practice"};
            int at = 0;
            for (int i = 0; i < order.length; i++) if (order[i].equals(v.family)) at = i;
            at += right ? order.length - 1 : 1;
            v.family = order[at % order.length];
            v.page = 0;
            show(c, v);
        });

        if (v.page > 0) {
            m.set(bar + 4, new ItemBuilder(Material.ARROW)
                    .name("\u00a7aPrevious page")
                    .lore("\u00a77Page " + v.page + " of " + pages).build(), (Player c, boolean right) -> {
                v.page--; show(c, v);
            });
        }
        if (v.page < pages - 1) {
            m.set(bar + 5, new ItemBuilder(Material.ARROW)
                    .name("\u00a7aNext page")
                    .lore("\u00a77Page " + (v.page + 2) + " of " + pages).build(), (Player c, boolean right) -> {
                v.page++; show(c, v);
            });
        }
        m.set(bar + 6, new ItemBuilder(Material.CLOCK)
                .name("\u00a7eSort: \u00a7f" + (v.oldestFirst ? "Oldest first" : "Newest first"))
                .lore("\u00a77Click to flip the order").build(), (Player c, boolean right) -> {
            v.oldestFirst = !v.oldestFirst; v.page = 0; show(c, v);
        });
        m.set(bar + 8, new ItemBuilder(Material.BARRIER).name("\u00a7cClose").build(),
                (Player c, boolean right) -> c.closeInventory());

        m.open(p);
    }

    private static ItemStack familyItem(String family) {
        String[][] families = {
                {"all", "All games"},
                {"bedwars", "Bed Wars"},
                {"skywars", "SkyWars"},
                {"duels", "Duels"},
                {"practice", "Practice"},
        };
        List<String> lore = new ArrayList<String>();
        lore.add("\u00a77Game mode:");
        for (String[] f : families) {
            boolean on = f[0].equals(family);
            lore.add((on ? "\u00a7a > " : "\u00a77   ") + f[1]);
        }
        lore.add("");
        lore.add("\u00a7eLeft click\u00a77 for the next mode");
        lore.add("\u00a7eRight click\u00a77 for the previous one");
        String label = "All games";
        for (String[] f : families) if (f[0].equals(family)) label = f[1];
        return new ItemBuilder(Material.COMPASS)
                .name("\u00a7fGame mode: \u00a7a" + label)
                .lore(lore)
                .build();
    }

    private static ItemStack icon(Entry e) {
        Material m = Material.PAPER;
        String f = e.family == null ? "" : e.family;
        if (f.equals("bedwars")) m = Material.RED_BED;
        else if (f.equals("skywars")) m = Material.ENDER_EYE;
        else if (f.equals("duels")) m = Material.IRON_SWORD;
        else if (f.equals("practice")) m = Material.SANDSTONE;
        return new ItemBuilder(m).name("\u00a7f" + e.id)
                .lore("\u00a77Game: \u00a7f" + e.mode,
                      "\u00a77Map: \u00a7f" + (e.map == null ? "?" : e.map),
                      "\u00a77Players: \u00a7f" + (e.players <= 0 ? "?" : e.players),
                      "\u00a77Length: \u00a7f" + humanSize(e.size),
                      "\u00a77Played: \u00a7f" + ago(e.when),
                      "",
                      "\u00a7eClick to watch")
                .build();
    }

    private static List<Entry> read() {
        List<Entry> out = new ArrayList<Entry>();
        File dir = Recorder.dir();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return out;
        List<File> list = new ArrayList<File>();
        for (File f : files) if (f.getName().endsWith(".jsonl")) list.add(f);
        list.sort(new Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (File f : list) {
            String type = null;
            String map = null;
            int players = 0;
            try {
                BufferedReader r = new BufferedReader(new FileReader(f));
                try {
                    String head = r.readLine();
                    type = field(head, "type");
                    map = field(head, "map");
                    String line = r.readLine();
                    for (int i = 0; line != null && i < 2000 && players == 0; i++) {
                        int k = line.indexOf("\"p\":[");
                        if (k >= 0) players = countRoster(line.substring(k));
                        if (players == 0) line = r.readLine();
                    }
                } finally { r.close(); }
            } catch (Throwable ignored) { }
            String mode = ReplayViewer.modeNamePublic(type);
            out.add(new Entry(f.getName().replace(".jsonl", ""), mode, familyOf(mode), map, players,
                    f.length(), f.lastModified()));
        }
        return out;
    }

    static String familyOf(String mode) {
        String m = mode == null ? "" : mode.toLowerCase(Locale.ROOT);
        if (m.contains("bed")) return "bedwars";
        if (m.contains("sky")) return "skywars";
        if (m.contains("duel")) return "duels";
        if (m.contains("practice") || m.contains("prac")) return "practice";
        return m;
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

    private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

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
}
