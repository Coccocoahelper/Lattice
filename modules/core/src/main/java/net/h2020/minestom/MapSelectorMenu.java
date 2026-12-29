package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The map selector, modelled on the Bukkit {@code MapSelector}: a top row of mode buttons, a paginated grid of
 * that mode's fitting maps, and controls for previous/next page, Play and Close. Selecting a map remembers it and
 * Play joins that map; with no map selected Play queues the mode through {@link GameStart}.
 */
public final class MapSelectorMenu {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final int PER_PAGE = 28;
    private static final int[] GRID = gridSlots();
    private static final String[] MODE_IDS = {
            "bedwars_eight_one", "bedwars_eight_two", "bedwars_four_three", "bedwars_four_four",
            "solo_normal", "solo_insane", "teams_normal", "teams_insane"
    };
    private static final Material[] MODE_ICONS = {
            Material.WOODEN_SWORD, Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.DIAMOND_CHESTPLATE,
            Material.FEATHER, Material.FIREWORK_ROCKET, Material.GOLDEN_SWORD, Material.BLAZE_POWDER
    };

    public record State(String modeId, int page, String selected) { }

    private static MapCatalog catalog;
    private static Games games;
    private static final Map<Inventory, State> STATES = new LinkedHashMap<Inventory, State>();

    private MapSelectorMenu() { }

    public static void init(MapCatalog mapCatalog, Games running) {
        catalog = mapCatalog;
        games = running;
    }

    public static MapCatalog catalog() { return catalog; }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack s = ItemStack.of(m).withCustomName(LEGACY.deserialize(name));
        if (lore.length > 0) {
            Component[] ls = new Component[lore.length];
            for (int i = 0; i < lore.length; i++) ls[i] = LEGACY.deserialize(lore[i]);
            s = s.withLore(ls);
        }
        return s;
    }

    private static int[] gridSlots() {
        int[] out = new int[PER_PAGE];
        int i = 0;
        for (int row = 1; row <= 4; row++) for (int col = 1; col <= 7; col++) out[i++] = row * 9 + col;
        return out;
    }

    private static List<GameModes.Mode> topModes() {
        List<GameModes.Mode> out = new ArrayList<GameModes.Mode>();
        for (String id : MODE_IDS) {
            GameModes.Mode m = GameModes.byId(id);
            if (m != null) out.add(m);
        }
        return out;
    }

    private static List<MapInfo> fitting(MapCatalog cat, GameModes.Mode mode) {
        List<MapInfo> out = new ArrayList<MapInfo>();
        if (cat == null || mode == null) return out;
        for (MapInfo m : cat.arenas(mode.family())) {
            if (m.isLobby()) continue;
            if (m.teams().contains(mode.teams()) || m.teams().isEmpty()) out.add(m);
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    public static Inventory open(Player p) { return open(p, "bedwars_eight_one"); }

    public static Inventory open(Player p, String modeId) {
        State s = new State(modeId == null ? "bedwars_eight_one" : modeId, 0, null);
        Inventory inv = build(s);
        MenuStyle.open(p, "map-selector", inv);
        return inv;
    }

    static Inventory build(State s) {
        GameModes.Mode mode = GameModes.byId(s.modeId());
        if (mode == null) mode = GameModes.byId("bedwars_eight_one");
        List<MapInfo> all = fitting(catalog, mode);
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        int page = Math.max(0, Math.min(s.page(), pages - 1));
        String selected = s.selected();
        if (selected != null) {
            boolean still = false;
            for (MapInfo m : all) if (m.name().equalsIgnoreCase(selected)) { still = true; break; }
            if (!still) selected = null;
        }
        State st = new State(mode.id(), page, selected);
        Inventory inv = new Inventory(InventoryType.CHEST_6_ROW,
                Component.text("Map Selector (" + mode.displayName() + ") " + (page + 1) + "/" + pages,
                        NamedTextColor.DARK_GRAY));
        List<GameModes.Mode> modes = topModes();
        for (int i = 0; i < modes.size() && i < 8; i++) {
            GameModes.Mode t = modes.get(i);
            boolean on = t.id().equals(mode.id());
            inv.setItemStack(i, item(MODE_ICONS[i], (on ? "\u00a7a\u00a7l" : "\u00a77") + t.displayName(),
                    on ? "\u00a7aSelected" : "\u00a7eClick to view",
                    "\u00a78" + t.maxPlayers() + " players, " + fitting(catalog, t).size() + " maps"));
        }
        inv.setItemStack(8, item(Material.MAP, "\u00a7bSelection",
                "\u00a77Mode: \u00a7f" + mode.displayName(),
                "\u00a77Map: \u00a7f" + (selected == null ? "any" : selected),
                "", "\u00a7eClick a map below, then Play"));
        if (all.isEmpty()) {
            inv.setItemStack(GRID[0], item(Material.BARRIER, "\u00a7cNo playable maps",
                    "\u00a77Every " + mode.displayName() + " map needs arena points."));
        }
        int from = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < all.size(); i++) {
            MapInfo m = all.get(from + i);
            boolean chosen = selected != null && selected.equalsIgnoreCase(m.name());
            inv.setItemStack(GRID[i], item(Material.PAPER,
                    (chosen ? "\u00a7a\u00a7l" : "\u00a7f") + m.name(),
                    "\u00a77" + mode.displayName() + "\u00a78 - " + m.teams() + " teams",
                    "\u00a77Build " + m.buildFloor() + " to " + m.buildLimit(),
                    chosen ? "\u00a7aSelected - press Play" : "\u00a7eClick to select"));
        }
        inv.setItemStack(45, item(Material.ARROW, "\u00a7aPrevious page"));
        inv.setItemStack(46, item(Material.ARROW, "\u00a7aNext page"));
        inv.setItemStack(48, item(Material.HOPPER, "\u00a7bFilter",
                "\u00a77Showing \u00a7a" + all.size() + " \u00a77maps",
                "\u00a78" + pages + " page(s)"));
        inv.setItemStack(50, item(Material.EMERALD_BLOCK, "\u00a7a\u00a7lPlay " + mode.displayName(),
                "\u00a77Map: \u00a7f" + (selected == null ? "any" : selected),
                "", "\u00a7eClick to join"));
        inv.setItemStack(52, item(Material.BARRIER, "\u00a7cClose"));
        STATES.put(inv, st);
        return inv;
    }

    public static boolean isMenu(Inventory inv) { return STATES.containsKey(inv); }

    public static boolean click(Player p, Inventory inv, int slot) {
        State s = STATES.remove(inv);
        if (s == null) return false;
        GameModes.Mode mode = GameModes.byId(s.modeId());
        if (mode == null) mode = GameModes.byId("bedwars_eight_one");
        List<GameModes.Mode> modes = topModes();
        if (slot >= 0 && slot < modes.size()) {
            MenuStyle.open(p, "map-selector", build(new State(modes.get(slot).id(), 0, null)));
            return true;
        }
        List<MapInfo> all = fitting(catalog, mode);
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        if (slot == 45) {
            MenuStyle.open(p, "map-selector", build(new State(mode.id(), Math.max(0, s.page() - 1), s.selected())));
            return true;
        }
        if (slot == 46) {
            MenuStyle.open(p, "map-selector", build(new State(mode.id(), Math.min(pages - 1, s.page() + 1), s.selected())));
            return true;
        }
        if (slot == 52) { p.closeInventory(); return true; }
        if (slot == 50) {
            p.closeInventory();
            Lobby.enterGame(p);
            MapInfo chosen = s.selected() == null ? null : catalog.byName(mode.family(), s.selected());
            if (chosen != null) {
                boolean insane = mode.family().equalsIgnoreCase("SKYWARS") && mode.id().contains("insane");
                p.sendMessage(Component.text(GameStart.byMap(games, p, chosen, insane)));
            } else {
                p.sendMessage(Component.text(GameStart.byMode(games, catalog, p, mode)));
            }
            return true;
        }
        for (int i = 0; i < PER_PAGE; i++) {
            if (GRID[i] != slot) continue;
            int idx = s.page() * PER_PAGE + i;
            if (idx >= all.size()) return true;
            String name = all.get(idx).name();
            String next = name.equalsIgnoreCase(s.selected()) ? null : name;
            MenuStyle.open(p, "map-selector", build(new State(mode.id(), s.page(), next)));
            return true;
        }
        return true;
    }

    /** Diagnostic for the selftest/console: what the selector holds for a mode/page. */
    public static String describe(MapCatalog cat, String modeId, int page) {
        GameModes.Mode mode = GameModes.byId(modeId);
        if (mode == null) return "unknown mode " + modeId;
        List<MapInfo> all = fitting(cat, mode);
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.max(0, Math.min(page, pages - 1));
        int from = pg * PER_PAGE;
        int shown = Math.min(PER_PAGE, Math.max(0, all.size() - from));
        String first = all.isEmpty() ? "-" : all.get(from).name();
        return "mode=" + mode.id() + " maps=" + all.size() + " pages=" + pages + " shown=" + shown
                + " first=" + first + " gridSlots=" + PER_PAGE;
    }
}
