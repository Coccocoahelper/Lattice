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
import java.util.Map;

/**
 * The in-game Compass menu: Quick Communications (team shout presets, team/resource pickers) and the enemy
 * Tracker Shop (2 emeralds, tracks an enemy team until you die, unlocked once all enemy beds are gone). Ported
 * from HypixelRecreation's GUITrackerAndCommunication / GUIQuickCommunications / GUIPurchaseEnemyTracker.
 */
public final class TrackerMenu {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<Inventory, Map<Integer, Runnable>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Runnable>>();

    private TrackerMenu() { }

    public static boolean isMenu(Inventory inv) { return inv != null && MENUS.containsKey(inv); }

    public static boolean click(Player p, Inventory inv, int slot) {
        Map<Integer, Runnable> actions = MENUS.remove(inv);
        if (actions == null) return false;
        Runnable r = actions.get(slot);
        if (r != null) r.run();
        return true;
    }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack s = ItemStack.of(m).withCustomName(LEGACY.deserialize(name));
        if (lore.length > 0) {
            List<Component> ls = new ArrayList<Component>();
            for (String l : lore) ls.add(LEGACY.deserialize(l));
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
        MENUS.put(inv, new LinkedHashMap<Integer, Runnable>());
        return inv;
    }

    private static void put(Inventory inv, int slot, ItemStack stack, Runnable action) {
        inv.setItemStack(slot, stack);
        MENUS.get(inv).put(slot, action);
    }

    private static void fill(Inventory inv) {
        ItemStack glass = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE).withCustomName(Component.text(" "));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItemStack(i).isAir()) inv.setItemStack(i, glass);
    }

    public static Inventory build(BedwarsGame game, Player p) {
        Inventory inv = menu("Tracker & Communication", 3);
        put(inv, 11, item(Material.EMERALD, "\u00a7aQuick Communications",
                "\u00a77Send highlighted chat messages to", "\u00a77your teammates!", "",
                "\u00a7eClick to open!"),
                () -> MenuStyle.open(p, "bedwars-tracker", quickCommunications(game, p)));
        put(inv, 15, item(Material.COMPASS, "\u00a7aTracker Shop",
                "\u00a77Purchase a tracking upgrade for your", "\u00a77compass which will track each player",
                "\u00a77on a specific team until you die.", "",
                "\u00a7eClick to open!"),
                () -> MenuStyle.open(p, "bedwars-tracker", trackerShop(game, p)));
        fill(inv);
        return inv;
    }

    private static Inventory quickCommunications(BedwarsGame game, Player p) {
        Inventory inv = menu("Quick Communications", 5);
        put(inv, 10, item(Material.BOOK, "\u00a7aHello (\uff9f\u25e1\uff9f)/!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "Hello (\uff9f\u25e1\uff9f)/!"));
        put(inv, 11, item(Material.BOOK, "\u00a7aI'm coming back to base!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "I'm coming back to base!"));
        put(inv, 12, item(Material.IRON_BARS, "\u00a7aI'm defending!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "I'm defending!"));
        put(inv, 13, item(Material.IRON_SWORD, "\u00a7aI'm attacking!",
                "\u00a77You will be able to select the Team.", "", "\u00a7eClick to select!"),
                () -> MenuStyle.open(p, "bedwars-tracker", teamSelect(game, p, "I'm attacking")));
        put(inv, 14, item(Material.DIAMOND, "\u00a7aI'm collecting resources!",
                "\u00a77You will be able to select the", "\u00a77Resource.", "", "\u00a7eClick to select!"),
                () -> MenuStyle.open(p, "bedwars-tracker", resourceSelect(game, p, "I'm collecting")));
        put(inv, 15, item(Material.CHEST, "\u00a7aI have resources!",
                "\u00a77You will be able to select the", "\u00a77Resource.", "", "\u00a7eClick to select!"),
                () -> MenuStyle.open(p, "bedwars-tracker", resourceSelect(game, p, "I have")));
        put(inv, 20, item(Material.BOOK, "\u00a7aThank You!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "Thank You!"));
        put(inv, 21, item(Material.BOOK, "\u00a7aGet back to base!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "Get back to base!"));
        put(inv, 22, item(Material.IRON_BARS, "\u00a7aPlease defend!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "Please defend!"));
        put(inv, 23, item(Material.IRON_SWORD, "\u00a7aLet's attack!",
                "\u00a77You will be able to select the Team.", "", "\u00a7eClick to select!"),
                () -> MenuStyle.open(p, "bedwars-tracker", teamSelect(game, p, "Let's attack")));
        put(inv, 24, item(Material.DIAMOND, "\u00a7aWe need resources!",
                "\u00a77You will be able to select the", "\u00a77Resource.", "", "\u00a7eClick to select!"),
                () -> MenuStyle.open(p, "bedwars-tracker", resourceSelect(game, p, "We need")));
        put(inv, 25, item(Material.FEATHER, "\u00a7aPlayer incoming!!", "", "\u00a7eClick to send!"),
                () -> sendAndClose(game, p, "Player incoming!!"));
        put(inv, 40, item(Material.ARROW, "\u00a77Back"), () -> MenuStyle.open(p, "bedwars-tracker", build(game, p)));
        fill(inv);
        return inv;
    }

    private static void sendAndClose(BedwarsGame game, Player p, String msg) {
        sendTeamMessage(game, p, msg);
        p.closeInventory();
    }

    private static Inventory teamSelect(BedwarsGame game, Player p, String action) {
        Inventory inv = menu("Select Team", 3);
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19};
        int i = 0;
        String own = game.teamOf(p.getUuid());
        for (String team : game.teams().keySet()) {
            if (i >= slots.length) break;
            if (team.equals(own)) continue;
            final String t = team;
            put(inv, slots[i++], item(Material.RED_BED,
                    TeamColors.chat(team) + TeamColors.displayName(team) + " Team",
                    "\u00a77Click to send!", "", "\u00a7eClick to select!"),
                    () -> sendAndClose(game, p, action + " " + TeamColors.displayName(t) + " Team!"));
        }
        put(inv, 31, item(Material.ARROW, "\u00a77Back"), () -> MenuStyle.open(p, "bedwars-tracker", quickCommunications(game, p)));
        fill(inv);
        return inv;
    }

    private static Inventory resourceSelect(BedwarsGame game, Player p, String action) {
        Inventory inv = menu("Select Resource", 3);
        Object[][] rows = {
                {10, Material.IRON_INGOT, "Iron"},
                {11, Material.GOLD_INGOT, "Gold"},
                {12, Material.DIAMOND, "Diamond"},
                {13, Material.EMERALD, "Emerald"}
        };
        for (Object[] r : rows) {
            final String res = (String) r[2];
            put(inv, (Integer) r[0], item((Material) r[1], "\u00a7a" + res,
                    "\u00a77Click to send!", "", "\u00a7eClick to select!"),
                    () -> sendAndClose(game, p, action + " " + res + "!"));
        }
        put(inv, 31, item(Material.ARROW, "\u00a77Back"), () -> MenuStyle.open(p, "bedwars-tracker", quickCommunications(game, p)));
        fill(inv);
        return inv;
    }

    /** Send the highlighted TEAM > message to the player's team (or everyone in solo). */
    public static void sendTeamMessage(BedwarsGame game, Player from, String msg) {
        if (game == null || from == null) return;
        String line = "\u00a7a\u00a7lTEAM > \u00a7r" + BedwarsGame.rankName(from) + "\u00a7f: " + msg;
        Component c = LEGACY.deserialize(line);
        if (game.soloMode()) {
            for (Player o : game.arena().instance().getPlayers()) if (!Lobby.isBot(o)) o.sendMessage(c);
            return;
        }
        String team = game.teamOf(from.getUuid());
        if (team == null) return;
        for (java.util.UUID id : game.teamIds(team)) {
            Player o = net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
            if (o != null && !Lobby.isBot(o)) o.sendMessage(c);
        }
    }

    private static Inventory trackerShop(BedwarsGame game, Player p) {
        Inventory inv = menu("Purchase Enemy Tracker", 4);
        String own = game.teamOf(p.getUuid());
        List<String> enemies = new ArrayList<String>();
        boolean anyBed = false;
        for (String team : game.teams().keySet()) {
            if (team.equals(own)) continue;
            boolean hasPlayers = false;
            for (java.util.UUID id : game.teamIds(team)) {
                Player m = net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
                if (m != null && !game.isOut(id)) { hasPlayers = true; break; }
            }
            if (!hasPlayers) continue;
            enemies.add(team);
            if (game.hasBed(team)) anyBed = true;
        }
        boolean unlocked = !anyBed;
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19};
        if (enemies.isEmpty()) {
            put(inv, 13, item(Material.LIME_STAINED_GLASS_PANE, "\u00a7aNo enemies left",
                    "\u00a77There are no enemy teams", "\u00a77left to track."), () -> { });
        }
        for (int i = 0; i < enemies.size() && i < slots.length; i++) {
            String team = enemies.get(i);
            boolean tracking = team.equalsIgnoreCase(game.trackedTeam(p.getUuid()));
            boolean afford = Shop.count(p.getInventory(), Material.EMERALD) >= 2;
            String color = unlocked && (afford || tracking) ? "\u00a7a" : "\u00a7c";
            List<String> lore = new ArrayList<String>();
            lore.add("\u00a77Purchase tracking upgrade for your");
            lore.add("\u00a77compass which will track each player");
            lore.add("\u00a77on a specific team until you die.");
            lore.add("");
            lore.add("\u00a77Cost: \u00a72" + 2 + " Emeralds");
            lore.add("");
            if (!unlocked) lore.add("\u00a7cUnlocks when all enemy beds are destroyed!");
            else if (tracking) lore.add("\u00a7aYou are already tracking this team!");
            else if (afford) lore.add("\u00a7eClick to purchase!");
            else lore.add("\u00a7cYou don't have enough Emeralds!");
            put(inv, slots[i], item(Material.RED_BED,
                    color + "Track Team " + TeamColors.chat(team) + TeamColors.displayName(team),
                    lore.toArray(new String[0])),
                    () -> { purchaseTracker(p, game, team); MenuStyle.open(p, "bedwars-tracker", trackerShop(game, p)); });
        }
        put(inv, 31, item(Material.ARROW, "\u00a77Back"), () -> MenuStyle.open(p, "bedwars-tracker", build(game, p)));
        fill(inv);
        return inv;
    }

    /** Buy the tracker for a team; returns null on success or the player-facing refusal. */
    public static String purchaseTracker(Player p, BedwarsGame game, String team) {
        String own = game.teamOf(p.getUuid());
        if (team == null || team.equals(own)) return "\u00a7cYou can't track your own team!";
        for (String t : game.teams().keySet())
            if (t.equalsIgnoreCase(team) && game.hasBed(t))
                return "\u00a7cUnlocks when all enemy beds are destroyed!";
        if (team.equalsIgnoreCase(game.trackedTeam(p.getUuid())))
            return "\u00a7cYou are already tracking this team!";
        if (Shop.count(p.getInventory(), Material.EMERALD) < 2)
            return "\u00a7cYou don't have enough Emeralds!";
        Shop.remove(p.getInventory(), Material.EMERALD, 2);
        game.setTracker(p.getUuid(), team);
        String msg = "\u00a7aYour compass is now tracking " + TeamColors.chat(team)
                + TeamColors.displayName(team) + " Team\u00a7a!";
        p.sendMessage(Component.text(msg));
        return null;
    }
}
