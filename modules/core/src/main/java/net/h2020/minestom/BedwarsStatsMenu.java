package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Bed Wars statistics and leaderboard menus, ported from HypixelRecreation's {@code GUIBedWarsStatistics}
 * and leaderboard screens. Everything reads local {@link Profiles} (profiles.yml), no external database.
 */
public final class BedwarsStatsMenu {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<Inventory, Map<Integer, Runnable>> MENUS =
            new LinkedHashMap<Inventory, Map<Integer, Runnable>>();
    private static final DecimalFormat RATIO = new DecimalFormat("#,##0.##");

    private BedwarsStatsMenu() { }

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

    public static void open(Player p) { open(p, Profiles.get(p)); }

    public static void open(Player p, Profiles.Profile pr) {
        if (p == null || pr == null) return;
        Inventory inv = menu("Bed Wars Statistics", 6);
        int wins = pr.bwWins, losses = pr.bwLosses;
        int games = wins + losses;
        put(inv, 4, item(Material.PAPER, "\u00a7aOverall Statistics",
                "\u00a77Star: " + BedwarsLevels.progress(pr.bwStar, pr.bwExp),
                "\u00a77Coins: \u00a7e" + Profiles.commas(pr.bwCoins),
                "",
                "\u00a77Games Played: \u00a7a" + Profiles.commas(games),
                "\u00a77Wins: \u00a7a" + Profiles.commas(wins) + rank(pr, "wins"),
                "\u00a77Losses: \u00a7a" + Profiles.commas(losses),
                "\u00a77W/L Ratio: \u00a7a" + RATIO.format(pr.wlr()),
                "",
                "\u00a77Beds Broken: \u00a7a" + Profiles.commas(pr.bwBedsBroken),
                "\u00a77Beds Lost: \u00a7a" + Profiles.commas(pr.bwBedsLost),
                "",
                "\u00a77Kills: \u00a7a" + Profiles.commas(pr.bwKills),
                "\u00a77Deaths: \u00a7a" + Profiles.commas(pr.bwDeaths),
                "\u00a77Final Kills: \u00a7a" + Profiles.commas(pr.bwFinalKills) + rank(pr, "final_kills"),
                "\u00a77Final Deaths: \u00a7a" + Profiles.commas(pr.bwFinalDeaths),
                "\u00a77Final K/D Ratio: \u00a7a" + RATIO.format(pr.fkdr()),
                "",
                "\u00a77Winstreak: \u00a7a" + Profiles.commas(pr.bwWinStreak),
                "\u00a77Best Winstreak: \u00a7a" + Profiles.commas(pr.bwBestWinStreak)), () -> { });

        String[] ids = {"bedwars_eight_one", "bedwars_eight_two", "bedwars_four_three", "bedwars_four_four",
                "bedwars_duel"};
        String[] names = {"Solo", "Doubles", "3v3v3v3", "4v4v4v4", "Duel"};
        int[] slots = {19, 21, 23, 25, 31};
        for (int i = 0; i < ids.length; i++) {
            final String modeId = ids[i];
            final String modeName = names[i];
            put(inv, slots[i], item(Material.PAPER, "\u00a7a" + modeName + " Statistics",
                    "\u00a77Click to view " + modeName + " statistics!"),
                    () -> MenuStyle.open(p, "bedwars-stats", modeMenu(p, pr, modeId, modeName)));
        }
        put(inv, 45, item(Material.GOLDEN_APPLE, "\u00a7aBed Wars Leaderboards",
                "\u00a77View the top players on the server.", "",
                "\u00a7eClick to view!"),
                () -> MenuStyle.open(p, "bedwars-stats", leaderboardCategories(p)));
        put(inv, 53, item(Material.ENDER_EYE, "\u00a7aDream Calendar",
                "\u00a77This week's Dream mode rotation.", "",
                "\u00a7eClick to view!"),
                () -> MenuStyle.open(p, "dream-modes", DreamMenu.build()));
        put(inv, 49, item(Material.BARRIER, "\u00a7cClose"), p::closeInventory);
        fill(inv);
        MenuStyle.open(p, "bedwars-stats", inv);
    }

    private static Inventory modeMenu(Player p, Profiles.Profile pr, String modeId, String name) {
        Inventory inv = menu(name + " Statistics", 4);
        int[] m = pr.bwModes.get(modeId);
        if (m == null) m = new int[Profiles.Profile.MODE_SIZE];
        int games = m[Profiles.Profile.MODE_WINS] + m[Profiles.Profile.MODE_LOSSES];
        double fkdr = m[Profiles.Profile.MODE_FINAL_DEATHS] > 0
                ? (double) m[Profiles.Profile.MODE_FINAL_KILLS] / m[Profiles.Profile.MODE_FINAL_DEATHS]
                : m[Profiles.Profile.MODE_FINAL_KILLS];
        put(inv, 13, item(Material.PAPER, "\u00a7a" + name + " Statistics",
                "\u00a77Games Played: \u00a7a" + Profiles.commas(games),
                "",
                "\u00a77Wins: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_WINS]),
                "\u00a77Losses: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_LOSSES]),
                "",
                "\u00a77Beds Broken: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_BEDS_BROKEN]),
                "\u00a77Beds Lost: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_BEDS_LOST]),
                "",
                "\u00a77Kills: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_KILLS]),
                "\u00a77Deaths: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_DEATHS]),
                "\u00a77Final Kills: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_FINAL_KILLS]),
                "\u00a77Final Deaths: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_FINAL_DEATHS]),
                "\u00a77Final K/D Ratio: \u00a7a" + RATIO.format(fkdr),
                "",
                "\u00a77Winstreak: \u00a7a" + Profiles.commas(m[Profiles.Profile.MODE_WINSTREAK])), () -> { });
        put(inv, 31, item(Material.ARROW, "\u00a77Back"), () -> open(p, pr));
        fill(inv);
        return inv;
    }

    private static Inventory leaderboardCategories(Player p) {
        Inventory inv = menu("Bed Wars Leaderboards", 4);
        String[][] cats = {
                {"wins", "\u00a7aWins", "Total wins"},
                {"final_kills", "\u00a7aFinal Kills", "Final kills"},
                {"beds_broken", "\u00a7aBeds Broken", "Beds destroyed"},
                {"star", "\u00a7aBed Wars Level", "Star level"}
        };
        int[] slots = {10, 12, 14, 16};
        for (int i = 0; i < cats.length; i++) {
            final String stat = cats[i][0];
            put(inv, slots[i], item(Material.PAPER, cats[i][1], "\u00a77" + cats[i][2], "",
                    "\u00a7eClick to view top players!"),
                    () -> MenuStyle.open(p, "bedwars-stats", leaderboardTop(p, stat)));
        }
        put(inv, 31, item(Material.ARROW, "\u00a77Back"), () -> open(p));
        put(inv, 35, item(Material.BARRIER, "\u00a7cClose"), p::closeInventory);
        fill(inv);
        return inv;
    }

    public static void openLeaderboard(Player p, String stat) {
        if (p == null) return;
        MenuStyle.open(p, "bedwars-stats", leaderboardTop(p, stat == null ? "wins" : stat));
    }

    private static Inventory leaderboardTop(Player p, String stat) {
        Inventory inv = menu("Bed Wars Leaderboards", 6);
        List<Profiles.TopEntry> top = Profiles.top(stat, 10);
        int slot = 10;
        for (int i = 0; i < top.size() && slot < 44; i++) {
            Profiles.TopEntry t = top.get(i);
            if (slot % 9 == 8) slot += 2;
            String color = i == 0 ? "\u00a76" : i == 1 ? "\u00a77" : i == 2 ? "\u00a7c" : "\u00a7a";
            put(inv, slot, item(Material.PLAYER_HEAD,
                    color + "#" + (i + 1) + " " + t.name(),
                    "\u00a77" + statLabel(stat) + ": \u00a7e" + Profiles.commas(t.value())), () -> { });
            slot++;
        }
        if (top.isEmpty()) {
            put(inv, 22, item(Material.PAPER, "\u00a7cNo players ranked yet",
                    "\u00a77Play Bed Wars to appear here!"), () -> { });
        }
        put(inv, 45, item(Material.ARROW, "\u00a77Back"),
                () -> MenuStyle.open(p, "bedwars-stats", leaderboardCategories(p)));
        put(inv, 49, item(Material.BARRIER, "\u00a7cClose"), p::closeInventory);
        fill(inv);
        return inv;
    }

    private static String statLabel(String stat) {
        return switch (stat == null ? "wins" : stat.toLowerCase(java.util.Locale.ROOT)) {
            case "final_kills" -> "Final Kills";
            case "beds_broken" -> "Beds Broken";
            case "star" -> "Star";
            case "kills" -> "Kills";
            default -> "Wins";
        };
    }

    private static String rank(Profiles.Profile pr, String stat) {
        int r = Profiles.leaderboardRank(pr.uuid, stat);
        return r > 0 ? " \u00a77(#" + Profiles.commas(r) + ")" : "";
    }
}
