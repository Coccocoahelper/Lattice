package net.h2020.bedwars;

import net.h2020.api.H2020;
import net.h2020.api.game.BedwarsTools;
import net.h2020.api.game.Game;
import net.h2020.api.game.GameManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** The Bed Wars side of the /h2020 admin commands, registered as a service by the bedwars plugin. */
public final class BedwarsAdminTools implements BedwarsTools {
    private final BedwarsModule module;
    BedwarsAdminTools(BedwarsModule module) { this.module = module; }

    private BedwarsGame game(Player p) {
        GameManager gm = H2020.find(GameManager.class);
        Game g = p == null || gm == null ? null : gm.gameOf(p);
        if (g instanceof BedwarsGame) return (BedwarsGame) g;
        if (gm != null) for (Game any : gm.games()) if (any instanceof BedwarsGame) return (BedwarsGame) any;
        return null;
    }

    @Override public void teamChest(CommandSender s, Player asPlayerOrNull) {
        BedwarsGame g = game(asPlayerOrNull);
        if (g == null) { net.h2020.api.core.Messages.send(s, "bedwars.bedwarsadmintools.no-bedwars-game"); return; }
        for (BwTeam t : g.teams) {
            StringBuilder labels = new StringBuilder();
            if (t.chest != null) {
                java.util.List<String> names = new java.util.ArrayList<String>();
                for (org.bukkit.entity.Entity en : t.chest.getWorld().getNearbyEntities(
                        t.chest.clone().add(0.5, 1.5, 0.5), 1.8, 1.8, 1.8)) {
                    if (en instanceof org.bukkit.entity.ArmorStand && en.getCustomName() != null)
                        names.add(ChatColor.stripColor(en.getCustomName()));
                }
                java.util.Collections.sort(names);
                labels.append(" labels=").append(names);
            }
            s.sendMessage(net.h2020.api.core.Messages.get("bedwars.admin.team-line",
                    "team", t.color.displayName,
                    "chest", t.chest == null ? net.h2020.api.core.Messages.raw("bedwars.admin.no-chest")
                            : t.chest.getBlockX() + "," + t.chest.getBlockY() + "," + t.chest.getBlockZ()
                            + " " + t.chest.getBlock().getType() + labels));
        }
    }

    @Override public void placeCheck(CommandSender s, Block b) {
        BedwarsGame g = game(s instanceof Player ? (Player) s : null);
        if (g == null) { net.h2020.api.core.Messages.send(s, "bedwars.bedwarsadmintools.no-bedwars-game-in"); return; }
        String deny = g.placeDenial(b);
        s.sendMessage(deny == null ? net.h2020.api.core.Messages.get("bedwars.admin.placement-allowed")
                : net.h2020.api.core.Messages.get("bedwars.admin.placement-denied", "reason", deny));
    }

    @Override public void testDeposit(CommandSender s, Player tp, boolean ender) {
        BedwarsGame g = game(tp);
        if (g == null) { net.h2020.api.core.Messages.send(s, "bedwars.bedwarsadmintools.that-player-is-not"); return; }
        BwPlayer bp = g.data(tp);
        BwTeam team = bp.team;
        Block target;
        if (ender) {
            target = tp.getLocation().add(0, 2, 0).getBlock();
            target.setType(org.bukkit.Material.ENDER_CHEST);
        } else {
            if (team == null || team.chest == null) { net.h2020.api.core.Messages.send(s, "bedwars.bedwarsadmintools.no-team-chest-for"); return; }
            target = team.chest.getBlock();
        }
        org.bukkit.Material[] mats = {org.bukkit.Material.WOOL, org.bukkit.Material.IRON_INGOT,
                org.bukkit.Material.GOLD_INGOT, org.bukkit.Material.DIAMOND, org.bukkit.Material.EMERALD};
        int[] amounts = {16, 5, 3, 2, 1};
        for (int i = 0; i < mats.length; i++) {
            tp.getInventory().clear();
            tp.getInventory().setItem(0, new org.bukkit.inventory.ItemStack(mats[i], amounts[i]));
            tp.getInventory().setHeldItemSlot(0);
            TeamChest.deposit(g, bp, target, tp);   // first of a pair fills the chest
            tp.getInventory().setItem(0, new org.bukkit.inventory.ItemStack(mats[i], amounts[i]));
            tp.getInventory().setHeldItemSlot(0);
            TeamChest.deposit(g, bp, target, tp);   // second proves the running total
        }
        org.bukkit.inventory.ItemStack hand = tp.getItemInHand();
        int stored = 0;
        org.bukkit.inventory.Inventory dest = ender ? tp.getEnderChest()
                : ((org.bukkit.block.Chest) target.getState()).getInventory();
        for (org.bukkit.inventory.ItemStack it : dest.getContents()) if (it != null) stored += it.getAmount();
        s.sendMessage(net.h2020.api.core.Messages.get("bedwars.admin.chest-state",
                "hand", hand == null ? net.h2020.api.core.Messages.raw("bedwars.admin.empty")
                        : hand.getType() + "x" + hand.getAmount(),
                "slot1", tp.getInventory().getItem(1) == null
                        ? net.h2020.api.core.Messages.raw("bedwars.admin.empty")
                        : tp.getInventory().getItem(1).getAmount() + "x iron",
                "stored", stored, "chest", ender ? "ender" : "team"));
        if (ender) target.setType(org.bukkit.Material.AIR);
    }

    @Override public void tower(CommandSender s, org.bukkit.Location at) {
        net.h2020.bedwars.world.PopUpTower.build(module.plugin(), s instanceof Player ? (Player) s : null, at, (byte) 11, 0f);
    }

    // ---------------------------------------------------------------- quick buy layouts

    @Override
    public java.util.List<String> quickBuyLayout(Player p) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (net.h2020.api.game.BedwarsShopItem i : module.quickBuy(p.getUniqueId()))
            out.add(i == null ? null : i.name());
        return out;
    }

    @Override
    public String setQuickBuyLayout(Player p, java.util.List<String> items) {
        if (items == null) return "no layout given";
        net.h2020.api.game.BedwarsShopItem[] layout =
                new net.h2020.api.game.BedwarsShopItem[Math.max(items.size(), 21)];
        java.util.List<String> unknown = new java.util.ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            String name = items.get(i);
            if (name == null || name.trim().isEmpty()) { layout[i] = null; continue; }
            net.h2020.api.game.BedwarsShopItem item = BedwarsModule.shopItem(name);
            if (item == null) unknown.add(name); else layout[i] = item;
        }
        if (!unknown.isEmpty()) return "unknown shop item(s): " + String.join(", ", unknown);
        module.setQuickBuy(p.getUniqueId(), layout);
        module.saveQuickBuy(p.getUniqueId());
        return null;
    }

    @Override
    public java.util.List<String> defaultQuickBuyLayout() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (net.h2020.api.game.BedwarsShopItem i : net.h2020.bedwars.shop.ShopCatalog.defaultQuickBuy())
            out.add(i == null ? null : i.name());
        return out;
    }

    /**
     * A layout by name.
     *
     * <p>Three routes, in order:
     *
     * <ol>
     *   <li>a preset shipped in {@code shops/quick-buy-presets.yml}, so an operator can curate the
     *       layouts people can import;</li>
     *   <li>{@code default}, the layout Hypixel gives a new player;</li>
     *   <li>a HYPIXEL USERNAME, fetched live from api.hypixel.net when an API key is configured.</li>
     * </ol>
     *
     * <p>The API half is real rather than simulated: Hypixel publishes each player's Quick Buy as
     * {@code stats.Bedwars.favourites_<mode>} (a comma-separated list of shop item ids). Without a key
     * that call cannot succeed, so a username returns null and the caller says so instead of
     * pretending to have imported something.
     */
    @Override
    public java.util.List<String> namedQuickBuyLayout(String name) {
        if (name == null) return null;
        String key = name.trim();
        if (key.equalsIgnoreCase("default")) return defaultQuickBuyLayout();

        java.io.File presets = new java.io.File(module.plugin().getDataFolder(), "shops/quick-buy-presets.yml");
        // write the bundled examples out on first use, the same way shops/bedwars.yml is seeded, so the
        // feature has something to offer without an operator authoring a file first
        ensurePresets(presets);
        if (presets.isFile()) {
            org.bukkit.configuration.file.YamlConfiguration y =
                    org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(presets);
            java.util.List<String> preset = y.getStringList(key.toLowerCase(java.util.Locale.ROOT));
            if (preset == null || preset.isEmpty()) preset = y.getStringList(key);
            if (preset != null && !preset.isEmpty()) return preset;
        }
        return fromHypixel(key);
    }

    /**
     * Hypixel's own layout for a player, if this server has an API key.
     *
     * @return the layout, or null when there is no key or the player has none
     */
    private java.util.List<String> fromHypixel(String username) {
        String apiKey = module.plugin().getConfig().getString("quick-buy.hypixel-api-key", "");
        if (apiKey == null || apiKey.trim().isEmpty())
            apiKey = System.getenv("HYPIXEL_API_KEY");
        if (apiKey == null || apiKey.trim().isEmpty()) return null;
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                    "https://api.hypixel.net/v2/player?name=" + java.net.URLEncoder.encode(username, "UTF-8"))
                    .openConnection();
            c.setRequestProperty("API-Key", apiKey.trim());
            c.setRequestProperty("User-Agent", "Lattice/1.0");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return null;
            String body = new java.util.Scanner(c.getInputStream(), "UTF-8").useDelimiter("\\A").next();
            return parseFavourites(body);
        } catch (Throwable t) {
            module.plugin().getLogger().fine("[bedwars] hypixel layout lookup failed: " + t);
            return null;
        }
    }

    /**
     * Pull {@code stats.Bedwars.favourites_<mode>} out of a Hypixel player document.
     *
     * <p>Deliberately a hand parse over the small region we need rather than a JSON dependency in the
     * module: the field is a flat comma-separated string, and the response is large enough that a real
     * parser would be the only thing in this method worth testing.
     */
    static java.util.List<String> parseFavourites(String body) {
        if (body == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"favourites_(?:eight_one|eight_two|four_three|four_four|two_four)\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(body);
        if (!m.find()) return null;
        String csv = m.group(1);
        if (csv.trim().isEmpty()) return null;
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String raw : csv.split(",")) {
            String id = raw.trim().toUpperCase(java.util.Locale.ROOT).replace(' ', '_');
            if (id.isEmpty() || id.equals("EMPTY") || id.equals("NULL")) { out.add(null); continue; }
            out.add(id);
        }
        return out;
    }

    /** Seed shops/quick-buy-presets.yml from the jar when it is absent. */
    static void ensurePresets(java.io.File target) {
        if (target.isFile()) return;
        try {
            java.io.File dir = target.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            try (java.io.InputStream in = BedwarsAdminTools.class.getResourceAsStream("/shops/quick-buy-presets.yml")) {
                if (in == null) return;
                java.nio.file.Files.copy(in, target.toPath());
            }
        } catch (Throwable ignored) {
            // an unwritable data folder must not stop the plugin; the import then just has only "default"
        }
    }

    @Override public void reload() {
        net.h2020.bedwars.shop.ShopCatalog.load(new java.io.File(module.plugin().getDataFolder(), "shops/bedwars.yml"));
    }

    @Override
    public void applySprint(boolean on) {
        BedwarsSettings st = module.settings();
        st.applySprint(on);
        String line = "§6[sprint] §etraining speed §f" + (on ? "on" : "off")
                + "§7 - countdown " + st.efCountdown() + "s, respawn " + st.efRespawnSeconds()
                + "s, end " + st.efEndSeconds() + "s, timeline x"
                + String.format(java.util.Locale.ROOT, "%s", st.efTimelineScale());
        Bukkit.getServer().getConsoleSender().sendMessage(line);
    }

    @Override public void generators(CommandSender s, Player asPlayerOrNull) {
        BedwarsGame g = game(asPlayerOrNull);
        if (g == null) { net.h2020.api.core.Messages.send(s, "bedwars.bedwarsadmintools.no-game-running"); return; }
        s.sendMessage(net.h2020.api.core.Messages.get("bedwars.bedwarsadmintools.map-type","p1",g.mapName(),"p2",g.type().id()));
        s.sendMessage(net.h2020.api.core.Messages.get("bedwars.bedwarsadmintools.diamond-emerald-registry-diamond","p1",g.diamondGenerators().size(),"p2",g.emeraldGenerators().size(),"p3",net.h2020.api.game.GeneratorRegistry.points(g.world(),
                net.h2020.api.game.GeneratorRegistry.DIAMOND_GEN).size(),"p4",net.h2020.api.game.GeneratorRegistry.points(g.world(),
                net.h2020.api.game.GeneratorRegistry.EMERALD_GEN).size()));
    }
}
