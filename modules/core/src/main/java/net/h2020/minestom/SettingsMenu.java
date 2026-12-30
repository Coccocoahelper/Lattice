package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.PlayerChatEvent;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.inventory.click.ClickType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The lobby /settings GUI, ported from Bukkit's {@code SettingsMenu}: simulated ping and variability, the lobby
 * hub picker (one row per mode family, each its own page of hubs) and the Quick Buy layout import by name.
 */
public final class SettingsMenu {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final int MAX_PING = PingSimulator.MAX_PING;
    private static final int MAX_JITTER = PingSimulator.MAX_JITTER;
    private static final int STEP = 5;

    private interface ClickAction { void run(Player p, ClickType type); }

    /** Bed Wars installs this hook so core can import a Quick Buy layout without depending on it. */
    public interface QuickBuyImporter {
        List<String> namedLayout(String name);
        String applyLayout(Player p, List<String> layout);
    }

    private static QuickBuyImporter QUICK_BUY_IMPORTER;

    /** The bedwars module installs the layout importer here. */
    public static void setQuickBuyImporter(QuickBuyImporter importer) {
        QUICK_BUY_IMPORTER = importer;
    }

    private static final Map<Inventory, Map<Integer, ClickAction>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, ClickAction>>();
    private static final java.util.Set<UUID> AWAITING_NAME = ConcurrentHashMap.newKeySet();

    private SettingsMenu() { }

    /** Install the chat listener that receives the Quick Buy username after the prompt. */
    public static void install(GlobalEventHandler events) {
        events.addListener(PlayerChatEvent.class, event -> {
            Player p = event.getPlayer();
            if (!AWAITING_NAME.remove(p.getUuid())) return;
            event.setCancelled(true);
            importQuickBuy(p, event.getRawMessage().trim());
        });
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

    private static Inventory menu(String title, int rows) {
        InventoryType type = switch (rows) {
            case 1 -> InventoryType.CHEST_1_ROW;
            case 2 -> InventoryType.CHEST_2_ROW;
            case 3 -> InventoryType.CHEST_3_ROW;
            case 4 -> InventoryType.CHEST_4_ROW;
            case 5 -> InventoryType.CHEST_5_ROW;
            default -> InventoryType.CHEST_6_ROW;
        };
        Inventory inv = new Inventory(type, LEGACY.deserialize(title));
        MENUS.put(inv, new LinkedHashMap<Integer, ClickAction>());
        return inv;
    }

    private static void put(Inventory inv, int slot, ItemStack item, ClickAction action) {
        inv.setItemStack(slot, item);
        if (action != null) MENUS.get(inv).put(slot, action);
    }

    private static void fill(Inventory inv, Material pane) {
        ItemStack glass = ItemStack.of(pane).withCustomName(Component.text(" "));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItemStack(i).isAir()) inv.setItemStack(i, glass);
    }

    public static boolean isMenu(Inventory inv) { return MENUS.containsKey(inv); }

    public static boolean click(Player p, Inventory inv, int slot, ClickType type) {
        Map<Integer, ClickAction> actions = MENUS.get(inv);
        if (actions == null) return false;
        ClickAction a = actions.get(slot);
        if (a == null) return true;
        MENUS.remove(inv);
        a.run(p, type == null ? ClickType.LEFT_CLICK : type);
        return true;
    }

    public static boolean click(Player p, Inventory inv, int slot) {
        return click(p, inv, slot, ClickType.LEFT_CLICK);
    }

    // ---------------------------------------------------------------- main settings page

    public static Inventory open(Player p) {
        Inventory inv = menu("Settings", 3);
        for (int slot = 0; slot < 27; slot++)
            inv.setItemStack(slot, item(Material.GRAY_STAINED_GLASS_PANE, " "));
        MENUS.put(inv, new LinkedHashMap<Integer, ClickAction>());

        UUID id = p.getUuid();
        int ping = PingSimulator.delay(id);
        int jitter = PingSimulator.jitter(id);
        boolean pingEnabled = PingSimulator.enabled();

        ItemStack connection = pingEnabled
                ? item(Material.CLOCK, "\u00a7aConnection",
                        "\u00a77Base ping: \u00a7f" + label(ping),
                        "\u00a77Variability: \u00a7f" + jitter + " ms",
                        "\u00a77Applies to your real client connection.")
                : item(Material.BARRIER, "\u00a7aConnection",
                        "\u00a77Base ping: \u00a7f" + label(ping),
                        "\u00a77Variability: \u00a7f" + jitter + " ms",
                        "\u00a77Applies to your real client connection.",
                        "\u00a7cDisabled on this server");
        put(inv, 4, connection, null);

        if (pingEnabled) {
            put(inv, 11, item(Material.CLOCK, "\u00a7aPing: \u00a7f" + label(ping),
                    "\u00a77Current: \u00a7f" + label(ping), "",
                    "\u00a7eLeft-click: +5 ms",
                    "\u00a7eRight-click: -5 ms",
                    "\u00a7eShift-click: +5 ms variability"),
                    (pl, type) -> {
                        if (!PingSimulator.enabled()) return;
                        int curPing = PingSimulator.delay(pl.getUuid());
                        int curJitter = PingSimulator.jitter(pl.getUuid());
                        if (type == ClickType.LEFT_CLICK) curPing = Math.min(MAX_PING, curPing + STEP);
                        else if (type == ClickType.RIGHT_CLICK) curPing = Math.max(0, curPing - STEP);
                        else if (type == ClickType.SHIFT_CLICK || type == ClickType.START_SHIFT_CLICK)
                            curJitter = Math.min(MAX_JITTER, curJitter + STEP);
                        PingSimulator.set(pl, curPing, curJitter);
                        open(pl);
                    });
        } else {
            put(inv, 11, item(Material.CLOCK, "\u00a7aPing: \u00a7f" + label(ping),
                    "\u00a77Current: \u00a7f" + label(ping), "",
                    "\u00a7cSimulated ping is disabled on this server."), null);
        }

        if (pingEnabled) {
            put(inv, 15, item(Material.COMPARATOR,
                    "\u00a7aVariability: \u00a7f" + jitter + " ms",
                    "\u00a77Each packet is held for the base ping",
                    "\u00a77plus or minus this much, chosen at",
                    "\u00a77random for every packet.", "",
                    "\u00a77Shift-click the ping item to change it.", "",
                    "\u00a77In practice: \u00a7f" + practice(ping, jitter)),
                    (pl, type) -> {
                        if (!PingSimulator.enabled()) return;
                        int curPing = PingSimulator.delay(pl.getUuid());
                        int curJitter = PingSimulator.jitter(pl.getUuid());
                        if (type == ClickType.LEFT_CLICK) curJitter = Math.min(MAX_JITTER, curJitter + STEP);
                        else if (type == ClickType.RIGHT_CLICK) curJitter = Math.max(0, curJitter - STEP);
                        PingSimulator.set(pl, curPing, curJitter);
                        open(pl);
                    });
        } else {
            put(inv, 15, item(Material.COMPARATOR,
                    "\u00a7aVariability: \u00a7f" + jitter + " ms",
                    "\u00a7cSimulated ping is disabled on this server."), null);
        }

        put(inv, 22, item(Material.BARRIER, "\u00a7cClose"), (pl, type) -> pl.closeInventory());

        List<String> lobbyLore = new ArrayList<String>(Arrays.asList(
                "\u00a77Choose which hub you wait in",
                "\u00a77for Bed Wars, Sky Wars and Duels.", ""));
        lobbyLore.addAll(Arrays.asList(currentLobbies(p)));
        lobbyLore.add("\u00a7eClick to pick");
        put(inv, 20, item(Material.COMPASS, "\u00a7aLobbies", lobbyLore.toArray(new String[0])),
                (pl, type) -> openLobbies(pl));

        put(inv, 18, item(Material.CHEST, "\u00a7aImport Quick Buy layout",
                "\u00a77Copy a Bed Wars Quick Buy layout from",
                "\u00a77a Hypixel username. Type the name in",
                "\u00a77chat after clicking; 'default' restores",
                "\u00a77the stock layout.", "",
                "\u00a7eClick to enter a username"), (pl, type) -> promptQuickBuy(pl));

        put(inv, 24, item(Material.BOOK, "\u00a7aWhat a lobby is",
                "\u00a77Each mode has a hub you queue from;",
                "\u00a77it is never used as an arena.",
                "\u00a77Picking one only changes where you",
                "\u00a77stand while you wait."), null);

        MenuStyle.open(p, "settings", inv);
        return inv;
    }

    // ---------------------------------------------------------------- quick buy import

    private static void promptQuickBuy(Player p) {
        p.closeInventory();
        AWAITING_NAME.add(p.getUuid());
        p.sendMessage(Component.text("\u00a7aType the Hypixel username whose Quick Buy layout you want, "
                + "or \u00a7fdefault\u00a7a for the stock one."));
        p.sendMessage(Component.text("\u00a77Type \u00a7fcancel\u00a7a to leave it alone."));
    }

    static void importQuickBuy(Player p, String answer) {
        if (answer == null || answer.isEmpty() || answer.equalsIgnoreCase("cancel")) {
            p.sendMessage(Component.text("\u00a77Quick Buy import cancelled."));
            return;
        }
        if (QUICK_BUY_IMPORTER == null) {
            p.sendMessage(Component.text("\u00a7cThe Bed Wars module is not loaded, so there is no shop to set."));
            return;
        }
        List<String> layout = QUICK_BUY_IMPORTER.namedLayout(answer);
        if (layout == null) {
            p.sendMessage(Component.text("\u00a7cNo layout for \u00a7f" + answer + "\u00a7c"
                    + ". A Hypixel username needs an API key on this server; 'default' always works."));
            return;
        }
        String problem = QUICK_BUY_IMPORTER.applyLayout(p, layout);
        if (problem != null) {
            p.sendMessage(Component.text("\u00a7cCould not import that layout: " + problem));
            return;
        }
        int used = 0, empty = 0;
        for (String item : layout) {
            if (item == null || item.trim().isEmpty()) empty++;
            else used++;
        }
        p.sendMessage(Component.text("\u00a7aQuick Buy layout set from \u00a7f" + answer
                + "\u00a7a (" + used + " items)."));
        if (empty > 0)
            p.sendMessage(Component.text("\u00a77" + empty + " slot(s) were empty or unrecognised."));
        p.sendMessage(Component.text("\u00a77It applies from your next game."));
    }

    // ---------------------------------------------------------------- lobby hub picker

    private static String[] currentLobbies(Player p) {
        List<String> out = new ArrayList<String>();
        for (String f : new String[]{"BEDWARS", "SKYWARS", "DUELS"}) {
            String picked = Profiles.lobbyChoice(p, f);
            out.add("\u00a77" + pretty(f) + ": \u00a7f" + (picked == null ? "server default" : picked));
        }
        return out.toArray(new String[0]);
    }

    public static Inventory openLobbies(Player p) {
        Inventory inv = menu("Where you wait", 3);
        for (int slot = 0; slot < 27; slot++)
            inv.setItemStack(slot, item(Material.GRAY_STAINED_GLASS_PANE, " "));
        MENUS.put(inv, new LinkedHashMap<Integer, ClickAction>());

        String[] fams = {"BEDWARS", "SKYWARS", "DUELS"};
        Material[] icons = {Material.DIAMOND_SWORD, Material.FEATHER, Material.IRON_SWORD};
        int[] slots = {10, 13, 16};
        for (int i = 0; i < fams.length; i++) {
            final String fam = fams[i];
            int count = lobbyChoices(fam).size();
            String picked = Profiles.lobbyChoice(p, fam);
            put(inv, slots[i], item(icons[i], "\u00a7a" + pretty(fam),
                    "\u00a77Waiting in: \u00a7f" + (picked == null ? "server default" : picked),
                    "\u00a77" + count + " hub(s) available", "",
                    "\u00a7eClick to choose"), (pl, type) -> openFamily(pl, fam));
        }
        put(inv, 22, item(Material.ARROW, "\u00a77Back"), (pl, type) -> open(pl));
        MenuStyle.open(p, "settings", inv);
        return inv;
    }

    public static Inventory openFamily(Player p, String fam) {
        List<String> choices = lobbyChoices(fam);
        int rows = Math.max(2, Math.min(6, (choices.size() + 1 + 6) / 7 + 1));
        Inventory inv = menu(pretty(fam) + " hubs", rows);
        for (int slot = 0; slot < rows * 9; slot++)
            inv.setItemStack(slot, item(Material.GRAY_STAINED_GLASS_PANE, " "));
        MENUS.put(inv, new LinkedHashMap<Integer, ClickAction>());

        String picked = Profiles.lobbyChoice(p, fam);
        put(inv, 4, item(Material.BARRIER, "\u00a7eServer default",
                "\u00a77Use whatever the server is configured",
                "\u00a77to send you to.", "",
                picked == null ? "\u00a7aCurrently selected" : "\u00a7eClick to use"),
                (pl, type) -> pick(pl, fam, null));

        int slot = 9;
        for (final String name : choices) {
            if (slot >= rows * 9 - 1) break;
            boolean on = picked != null && picked.equalsIgnoreCase(name);
            put(inv, slot++, item(on ? Material.EMERALD : Material.MAP,
                    (on ? "\u00a7a" : "\u00a7f") + name,
                    on ? "\u00a7aCurrently selected" : "\u00a7eClick to wait here"),
                    (pl, type) -> pick(pl, fam, name));
        }
        put(inv, rows * 9 - 1, item(Material.ARROW, "\u00a77Back"), (pl, type) -> openLobbies(pl));
        MenuStyle.open(p, "settings", inv);
        return inv;
    }

    private static void pick(Player p, String fam, String world) {
        Profiles.setLobbyChoice(p, fam, world);
        p.sendMessage(Component.text("\u00a7a" + (world == null
                ? "Back to the server default " + pretty(fam) + " hub."
                : "You will wait in \u00a7f" + world + "\u00a7a for " + pretty(fam) + ".")));
        openFamily(p, fam);
    }

    private static String pretty(String f) {
        return switch (f) {
            case "BEDWARS" -> "Bed Wars";
            case "SKYWARS" -> "Sky Wars";
            case "DUELS" -> "Duels";
            default -> f;
        };
    }

    private static String label(int ms) { return ms <= 0 ? "Off" : ms + " ms"; }

    private static String practice(int ping, int jitter) {
        return jitter <= 0 ? "Off" : ping + " +/- " + jitter + " ms";
    }

    /** Hubs of a family: the configured default plus every `lobby`-tagged map naming this mode. */
    public static List<String> lobbyChoices(String family) {
        String fam = family.toUpperCase(Locale.ROOT);
        MapCatalog catalog = MapSelectorMenu.catalog();
        List<String> out = new ArrayList<String>();
        if (catalog != null) out.addAll(catalog.lobbyChoices(fam));
        String def = defaultLobby(fam, catalog);
        if (def != null && out.stream().noneMatch(s -> s.equalsIgnoreCase(def))) out.add(0, def);
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** The family's configured default hub map: config name when it matches, else the canonical lobby map. */
    private static String defaultLobby(String fam, MapCatalog catalog) {
        Path config = Path.of(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
        String configured = null;
        if (Files.isRegularFile(config)) {
            try {
                Object root = new Yaml().load(Files.newBufferedReader(config));
                if (root instanceof Map<?, ?> m && m.get("maps") instanceof Map<?, ?> maps) {
                    String key = fam.equals("BEDWARS") ? "bedwars-lobby-world"
                            : fam.equals("SKYWARS") ? "skywars-lobby-world"
                            : fam.equals("DUELS") ? "duels-lobby-world" : "main-lobby-world";
                    Object v = maps.get(key);
                    if (v != null) configured = String.valueOf(v);
                }
            } catch (Exception ignored) { }
        }
        if (fam.equals("DUELS") && (configured == null || configured.isEmpty()))
            configured = "Duels Lobby 2021";
        List<String> choices = catalog == null ? List.of() : catalog.lobbyChoices(fam);
        if (configured != null) {
            final String want = configured;
            for (String c : choices) if (c.equalsIgnoreCase(want)) return c;
        }
        String best = null;
        for (String c : choices) {
            boolean seasonal = c.toLowerCase(Locale.ROOT).matches(
                    ".*(autumn|winter|spring|summer|christmas|halloween|easter|lunar).*");
            if (!seasonal) return c;
            if (best == null || c.compareTo(best) > 0) best = c;
        }
        if (best != null) return best;
        return choices.isEmpty() ? null : choices.get(0);
    }
}
