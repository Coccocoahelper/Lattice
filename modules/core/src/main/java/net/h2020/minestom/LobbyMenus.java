package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.inventory.InventoryType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The 2020 lobby chest menus: Game Menu (family picker), My Profile, Collectibles, Lobby Selector and the map
 * selector entry. Each open inventory keeps its own slot-to-action map; the click listener in the bootstrap routes
 * clicks here after the mode menu has had its turn.
 */
public final class LobbyMenus {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Map<Inventory, Map<Integer, Action>> MENUS = new WeakHashMap<Inventory, Map<Integer, Action>>();
    private static java.util.function.Consumer<Player> BOT_SETTINGS_OPENER;

    /** The bots module installs its settings screen here so the profile menu can open it. */
    public static void setBotSettingsOpener(java.util.function.Consumer<Player> opener) {
        BOT_SETTINGS_OPENER = opener;
    }

    private interface Action { void run(Player p); }

    private LobbyMenus() { }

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
        MENUS.put(inv, new LinkedHashMap<Integer, Action>());
        return inv;
    }

    private static void put(Inventory inv, int slot, ItemStack item, Action action) {
        inv.setItemStack(slot, item);
        MENUS.get(inv).put(slot, action);
    }

    private static void fill(Inventory inv, Material pane) {
        ItemStack glass = ItemStack.of(pane).withCustomName(Component.text(" "));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItemStack(i).isAir()) inv.setItemStack(i, glass);
    }

    /** Handle a click in one of our menus. Returns true when the inventory was ours. */
    public static boolean click(Player p, Inventory inv, int slot) {
        Map<Integer, Action> actions = MENUS.get(inv);
        if (actions == null) return false;
        Action a = actions.get(slot);
        if (a != null) a.run(p);
        return true;
    }

    public static boolean isMenu(Inventory inv) { return MENUS.containsKey(inv); }

    public static void openGameMenu(Player p) {
        Inventory inv = menu("\u00a78Game Menu", 6);
        int players = PlayerCounts.network();
        put(inv, 4, item(Material.PLAYER_HEAD, "\u00a7aHypixel Network",
                "\u00a77Players online: \u00a7a" + Profiles.commas(players), "",
                "\u00a77Select a game below to connect",
                "\u00a77to its lobby!"), pl -> { });
        put(inv, 11, item(Material.RED_BED, "\u00a7aBed Wars",
                "\u00a78Team Survival", "",
                "\u00a77Protect your bed and destroy the enemy beds.",
                "\u00a77Upgrade yourself and your team by collecting",
                "\u00a77Iron, Gold, Emerald, and Diamond from generators",
                "\u00a77to access powerful upgrades.", "",
                "\u00a7a\u25b8 Click to Connect",
                "\u00a77" + GameModes.of("BEDWARS").size() + " modes available!"),
                pl -> { pl.closeInventory(); Lobby.send(pl, Lobby.BEDWARS); });
        put(inv, 13, item(Material.ENDER_EYE, "\u00a7aSkyWars",
                "\u00a78Solo/Team Survival", "",
                "\u00a77Gather resources and equipment on your island",
                "\u00a77in order to eliminate every other player.",
                "\u00a77Go to the center island for special chests", "",
                "\u00a7a\u25b8 Click to Connect",
                "\u00a77" + GameModes.of("SKYWARS").size() + " modes available!"),
                pl -> { pl.closeInventory(); Lobby.send(pl, Lobby.SKYWARS); });
        put(inv, 12, item(Material.IRON_SWORD, "\u00a7aPractice",
                "\u00a78Mechanics", "",
                "\u00a77Fireball jumping, deflecting, bridging,",
                "\u00a77bed defence, block-ins and game sense.",
                "\u00a77Drills, timed and recorded.", "",
                "\u00a7a\u25b8 Click to Connect"),
                pl -> {
                    pl.closeInventory();
                    Lobby.send(pl, Lobby.PRACTICE);
                });
        put(inv, 20, item(Material.FISHING_ROD, "\u00a7aDuels",
                "\u00a781v1 Combat", "",
                "\u00a77Fight your opponents in a variety of 1v1 modes,",
                "\u00a77from classic to UHC, bow, sumo and The Bridge.", "",
                "\u00a7a\u25b8 Click to Connect"),
                pl -> {
                    pl.closeInventory();
                    Lobby.send(pl, Lobby.DUELS);
                });
        put(inv, 16, item(Material.WRITABLE_BOOK, "\u00a7aReplays",
                "\u00a78Watch", "",
                "\u00a77Replay recorded games: every bot",
                "\u00a77match on the server is recorded.", "",
                "\u00a7a\u25b8 Click to Connect"), pl -> {
                    pl.closeInventory();
                    try { net.minestom.server.MinecraftServer.getCommandManager().execute(pl, "lattice replay list"); }
                    catch (Throwable t) { pl.sendMessage(Component.text("Use /lattice replay list to browse recorded games.")); }
                });
        deco(inv, 15, Material.OAK_SAPLING, "SkyBlock", "Sandbox",
                "Collect resources, craft items, and grow your island in the brand-new SkyBlock world!", 31000, 1);
        deco(inv, 19, Material.BOW, "Murder Mystery", "Social Deduction",
                "Can you find the Murderer before everyone is killed?", 12500, 2);
        deco(inv, 21, Material.CRAFTING_TABLE, "Build Battle", "Creative Building",
                "Build a masterpiece on a given theme and vote on everyone's builds!", 2600, 4);
        deco(inv, 22, Material.GOLDEN_APPLE, "UHC Champions", "Survival PvP",
                "Gather resources, craft gear and fight to be the last one standing in the Ultra Hardcore world.", 900, 5);
        deco(inv, 23, Material.DIAMOND_SWORD, "Blitz Survival Games", "Survival PvP",
                "Loot chests, choose a kit, and survive. Grab the Blitz Star to unleash a powerful ability!", 700, 6);
        deco(inv, 24, Material.SOUL_SAND, "Mega Walls", "Team Survival",
                "Gather resources and prepare for the walls to fall. Protect your Wither and destroy the others!", 1400, 7);
        deco(inv, 25, Material.SLIME_BALL, "Arcade Games", "Party Games",
                "Play a variety of fun mini games, including Party Games, Hide and Seek, Zombies and more!", 3300, 8);
        deco(inv, 28, Material.TNT, "TNT Games", "Classic Minigames",
                "TNT Run, PVP Run, Bow Spleef, TNT Tag and TNT Wizards!", 1500, 9);
        deco(inv, 29, Material.JUKEBOX, "Classic Games", "Retro Games",
                "Play the classics: VampireZ, Quakecraft, Paintball, The Walls, Arena Brawl and more!", 600, 10);
        deco(inv, 30, Material.IRON_HORSE_ARMOR, "Cops and Crims", "Team Combat",
                "Defend the bomb site or plant the bomb in this team-based shooter!", 300, 11);
        deco(inv, 31, Material.STONE_AXE, "Warlords", "Team Combat",
                "Choose a class and fight in a large scale battle to capture the flag!", 350, 12);
        deco(inv, 32, Material.PLAYER_HEAD, "Smash Heroes", "Arena Brawler",
                "Knock your opponents off the map using unique heroes and abilities!", 250, 13);
        deco(inv, 33, Material.DIRT, "The Pit", "Survival PvP",
                "Jump in the Pit and fight! Earn gold, upgrades and prestige.", 2700, 14);
        deco(inv, 34, Material.DARK_OAK_DOOR, "Housing", "Creative",
                "Build your own house, invite your friends and visit others!", 1900, 15);
        put(inv, 49, item(Material.BOOKSHELF, "\u00a7aMain Lobby",
                "\u00a77Return to the main lobby.", "",
                "\u00a7a\u25b8 Click to Connect"), pl -> {
                    pl.closeInventory();
                    Lobby.send(pl);
                });
        fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        inv.setItemStack(4, item(Material.PLAYER_HEAD, "\u00a7aHypixel Network",
                "\u00a77Players online: \u00a7a" + players, "",
                "\u00a77Select a game below to connect",
                "\u00a77to its lobby!"));
        MenuStyle.open(p, "game-menu", inv);
    }

    private static void deco(Inventory inv, int slot, Material icon, String name, String sub, String desc,
                             int base, int salt) {
        int c = PlayerCounts.decorative(base, salt);
        put(inv, slot, item(icon, "\u00a7a" + name,
                "\u00a78" + sub, "",
                "\u00a77" + desc, "",
                "\u00a7cNot available on this server",
                "\u00a77" + Profiles.commas(c) + " currently playing!"), pl -> {
                    pl.closeInventory();
                    pl.sendMessage(Component.text("\u00a7c" + name + " is not available on this server!"));
                });
    }

    public static void openProfile(Player p) {
        Profiles.Profile pr = Profiles.get(p);
        Inventory inv = menu("My Profile", 6);
        int need = HypixelFormat.networkExpForLevel(pr.networkLevel);
        int toGo = (int) Math.round(need * (1.0 - Math.max(0, Math.min(1, pr.levelProgress))));
        put(inv, 13, item(Material.PLAYER_HEAD, "\u00a7aCharacter Information",
                "\u00a77Rank: " + pr.rankDisplay(),
                "\u00a77Hypixel Level: \u00a76" + pr.networkLevel,
                "\u00a77Experience until next Level: \u00a76" + Profiles.commas(toGo),
                "\u00a77Achievement Points: \u00a7e" + Profiles.commas(pr.achievementPoints),
                "\u00a77Quests Completed: \u00a76" + Profiles.commas(pr.achievementPoints / 7),
                "\u00a77Karma: \u00a7d" + Profiles.commas(pr.karma)), pl -> { });
        put(inv, 21, item(Material.RED_BED, "\u00a7aBed Wars Stats",
                "\u00a77Star: " + BedwarsLevels.progress(pr.bwStar, pr.bwExp),
                "\u00a77Kills: \u00a7a" + Profiles.commas(pr.bwKills)
                        + " \u00a77Final Kills: \u00a7a" + Profiles.commas(pr.bwFinalKills),
                "\u00a77Wins: \u00a7a" + Profiles.commas(pr.bwWins)
                        + " \u00a77Beds: \u00a7a" + Profiles.commas(pr.bwBedsBroken),
                "\u00a77Coins: \u00a7e" + Profiles.commas(pr.bwCoins),
                "\u00a77Loot Chests: \u00a7e" + pr.bwLootChests,
                "", "\u00a7eClick to view full stats!"), pl -> {
                    pl.closeInventory();
                    BedwarsStatsMenu.open(pl);
                });
        put(inv, 23, item(Material.ENDER_EYE, "\u00a7aSkyWars Stats",
                "\u00a77Level: \u00a7b" + pr.swLevel + "\u22c6 \u00a77(" + pr.swExpProgressPct + "%)",
                "\u00a77Kills: \u00a7a" + Profiles.commas(pr.swKills)
                        + " \u00a77Wins: \u00a7a" + Profiles.commas(pr.swWins),
                "\u00a77Coins: \u00a7e" + Profiles.commas(pr.swCoins),
                "\u00a77Souls: \u00a7b" + Profiles.commas(pr.swSouls)
                        + " \u00a77Tokens: \u00a72" + Profiles.commas(pr.swTokens)), pl -> { });
        put(inv, 22, item(Material.ZOMBIE_SPAWN_EGG, "\u00a7aBot Settings",
                "\u00a78Configuration", "",
                "\u00a77Skill level, perceived latency,",
                "\u00a77combat block play, fireballs, bed raids",
                "\u00a77and whether the AI may learn from bots.",
                "",
                "\u00a7a\u25b8 Click to configure"), pl -> {
                    pl.closeInventory();
                    if (BOT_SETTINGS_OPENER != null) BOT_SETTINGS_OPENER.accept(pl);
                    else pl.sendMessage(Component.text("\u00a7cThe bots module is not loaded."));
                });
        put(inv, 30, item(Material.DIAMOND, "\u00a7aAchievements",
                "\u00a77Track your progress as you unlock",
                "\u00a77achievements across the network.", "",
                "\u00a77Points: \u00a7e" + Profiles.commas(pr.achievementPoints)), pl -> {
                    pl.closeInventory();
                    pl.sendMessage(Component.text("\u00a7cAchievements is not available on this server!"));
                });
        put(inv, 31, item(Material.BOOK, "\u00a7aQuests & Challenges",
                "\u00a77Complete quests and challenges to",
                "\u00a77earn Hypixel Experience and coins."), pl -> {
                    pl.closeInventory();
                    pl.sendMessage(Component.text("\u00a7cQuests is not available on this server!"));
                });
        put(inv, 32, item(Material.PLAYER_HEAD, "\u00a7aSocial",
                "\u00a77Manage your friends, party and guild."), pl -> {
                    pl.closeInventory();
                    pl.sendMessage(Component.text("\u00a7cSocial is not available on this server!"));
                });
        put(inv, 33, item(Material.POTION, "\u00a7aNetwork Boosters",
                "\u00a77Activate Network Boosters to give",
                "\u00a77everyone in a game triple coins!"), pl -> {
                    pl.closeInventory();
                    pl.sendMessage(Component.text("\u00a7cNetwork Boosters is not available on this server!"));
                });
        put(inv, 34, item(Material.COMPARATOR, "\u00a7aSettings & Visibility",
                "\u00a77Customise your Hypixel experience."), pl -> {
                    pl.closeInventory();
                    SettingsMenu.open(pl);
                });
        put(inv, 49, item(Material.ARROW, "\u00a77Back"), pl -> {
            pl.closeInventory();
            openGameMenu(pl);
        });
        fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        MenuStyle.open(p, "profile", inv);
    }

    private static final String[] COLLECTIBLE_NAMES = {"Pets", "Mounts", "Gadgets", "Particle Packs", "Hats",
            "Clothing", "Banners", "Morphs", "Emotes", "Mystery Vault"};
    private static final Material[] COLLECTIBLE_ICONS = {Material.BONE, Material.SADDLE, Material.PISTON,
            Material.BLAZE_POWDER, Material.GOLDEN_HELMET, Material.LEATHER_CHESTPLATE, Material.WHITE_BANNER,
            Material.ZOMBIE_SPAWN_EGG, Material.FIREWORK_ROCKET, Material.ENDER_CHEST};
    private static final String[] COLLECTIBLE_DESC = {"Cute pets that follow you around the lobby.",
            "Ride around the lobby in style.", "Fun gadgets to use in the lobby.",
            "Particles that trail behind you.", "Show off a hat on your head.",
            "Dress up in outfits and armor.", "Wear a banner as a cape.", "Disguise yourself as a mob.",
            "Express yourself with emotes.", "Open Mystery Boxes to unlock cosmetics!"};

    public static void openCollectibles(Player p) {
        Inventory inv = menu("Collectibles", 6);
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 21, 22, 23};
        for (int i = 0; i < COLLECTIBLE_NAMES.length; i++) {
            final String name = COLLECTIBLE_NAMES[i];
            final String catId = Cosmetics.collectibleCategoryId(i);
            int total = Cosmetics.itemsFor(catId).size();
            put(inv, slots[i], item(COLLECTIBLE_ICONS[i], "\u00a7a" + name,
                    "\u00a77" + COLLECTIBLE_DESC[i], "",
                    "\u00a77Unlocked: \u00a7a" + total + "\u00a77/" + total, "",
                    "\u00a7eClick to view!"), pl -> {
                        pl.closeInventory();
                        openCosmeticCategory(pl, catId, name);
                    });
        }
        put(inv, 49, item(Material.BARRIER, "\u00a7cClose"), Player::closeInventory);
        fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        MenuStyle.open(p, "collectibles", inv);
    }

    /** A collectible/shop category page: every item with its status, click buys/equips it. */
    public static void openCosmeticCategory(Player p, String categoryId, String title) {
        Inventory inv = menu(title, 6);
        List<String> ids = Cosmetics.itemsFor(categoryId);
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
        for (int i = 0; i < ids.size() && i < slots.length; i++) {
            final String id = ids.get(i);
            Cosmetics.Entry e = Cosmetics.entry(id);
            if (e == null) continue;
            String status = Cosmetics.status(p, id);
            int price = e.price();
            ItemStack icon = item(e.icon(), "\u00a7a" + e.name(),
                    "\u00a77" + e.description(), "",
                    price > 0 ? "\u00a77Cost: \u00a76" + price + " coins" : "\u00a77Free collectible",
                    "", status, "\u00a7eClick to " + (id.startsWith("mystery_") ? "open!" : "equip!"));
            put(inv, slots[i], icon, pl -> {
                pl.closeInventory();
                pl.sendMessage(LEGACY.deserialize(Cosmetics.click(pl, id)));
                openCosmeticCategory(pl, categoryId, title);
            });
        }
        put(inv, 49, item(Material.ARROW, "\u00a77Back"), pl -> {
            pl.closeInventory();
            if (categoryId.startsWith("bw_") || categoryId.startsWith("sw_")) {
                openShop(pl, categoryId.startsWith("sw_") ? "SKYWARS" : "BEDWARS");
            } else {
                openCollectibles(pl);
            }
        });
        fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        MenuStyle.open(p, "cosmetics", inv);
    }

    public static int collectibleCategoryCount() { return COLLECTIBLE_NAMES.length; }

    public static void openShop(Player p, String family) {
        boolean bw = !"SKYWARS".equalsIgnoreCase(family);
        Profiles.Profile pr = Profiles.get(p);
        Inventory inv = menu(bw ? "Bed Wars Shop" : "SkyWars Shop", 5);
        String[] names = bw
                ? new String[]{"Shopkeeper Skins", "Projectile Trails", "Kill Effects", "Kill Messages", "Glyphs",
                "Bed Destroys", "Victory Dances", "Sprays", "Wood Skins"}
                : new String[]{"Kits", "Perks", "Cages", "Kill Effects", "Kill Messages", "Projectile Trails",
                "Victory Dances", "Sprays"};
        Material[] icons = bw
                ? new Material[]{Material.ZOMBIE_SPAWN_EGG, Material.BOW, Material.DIAMOND_SWORD, Material.GOLDEN_SWORD,
                Material.LIGHT_GRAY_STAINED_GLASS_PANE, Material.RED_BED, Material.FIREWORK_ROCKET, Material.NOTE_BLOCK,
                Material.OAK_PLANKS}
                : new Material[]{Material.IRON_SWORD, Material.BLAZE_POWDER, Material.GLASS, Material.DIAMOND_SWORD,
                Material.GOLDEN_SWORD, Material.ARROW, Material.FIREWORK_ROCKET, Material.NOTE_BLOCK};
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 22, 23};
        for (int i = 0; i < names.length; i++) {
            final String name = names[i];
            final String catId = Cosmetics.shopCategoryId(bw, i);
            put(inv, slots[i], item(icons[i], "\u00a7a" + name,
                    "\u00a77Browse " + name + ".", "",
                    "\u00a77" + Cosmetics.itemsFor(catId).size() + " item(s)", "", "\u00a7eClick to browse!"),
                    pl -> {
                        pl.closeInventory();
                        openCosmeticCategory(pl, catId, name);
                    });
        }
        put(inv, 40, item(Material.EMERALD, "\u00a77Total Coins: \u00a76" + Profiles.commas(bw ? pr.bwCoins : pr.swCoins),
                "\u00a76https://store.hypixel.net"), pl -> { });
        fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        MenuStyle.open(p, "lobby-shop", inv);
    }

    public static void openLobbySelector(Player p) {
        int count = Math.max(1, Math.min(28, LatticeConfig.get().lobbyCount));
        int rows = Math.min(6, 2 + (count + 6) / 7);
        Inventory inv = menu("Lobby Selector", rows);
        Profiles.Profile pr = Profiles.get(p);
        for (int i = 0; i < count; i++) {
            final int number = i + 1;
            int slot = 10 + (i / 7) * 9 + (i % 7);
            if (slot >= rows * 9) break;
            boolean current = number == pr.lobbyNumber;
            int players = current ? MinecraftServerPlayers.lobby()
                    : 35 + new java.util.Random((System.currentTimeMillis() / 60000L) * 31 + number * 7)
                            .nextInt(66);
            if (current) {
                put(inv, slot, item(Material.RED_TERRACOTTA, "\u00a7cLobby #" + number,
                        "\u00a77Players: " + players + "/100", "",
                        "\u00a7cAlready connected!"), pl -> {
                            pl.closeInventory();
                            pl.sendMessage(Component.text("\u00a7cYou are already connected to this lobby!"));
                        });
            } else {
                put(inv, slot, item(Material.QUARTZ_BLOCK, "\u00a7aLobby #" + number,
                        "\u00a77Players: " + players + "/100", "",
                        "\u00a7eClick to connect!"), pl -> {
                            pl.closeInventory();
                            Profiles.Profile target = Profiles.get(pl);
                            target.lobbyNumber = number;
                            if (!Lobby.isBot(pl)) target.real = true;
                            Profiles.save();
                            Lobby.send(pl, Lobby.familyOf(pl.getInstance()));
                        });
            }
        }
        put(inv, rows * 9 - 1, item(Material.BARRIER, "\u00a7cClose"), Player::closeInventory);
        fill(inv, Material.GRAY_STAINED_GLASS_PANE);
        MenuStyle.open(p, "lobby-selector", inv);
    }

    public static void openMapSelector(Player p) {
        MapSelectorMenu.open(p);
    }
}
