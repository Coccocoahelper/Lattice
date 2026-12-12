package net.h2020.core.lobby;

import net.h2020.api.gui.ItemBuilder;
import net.h2020.api.gui.Menu;
import net.h2020.api.game.GameFamily;
import net.h2020.core.Core;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.UUID;

/** The lobby settings GUI: pick a simulated latency and variability for the real client connection. */
public final class SettingsMenu implements org.bukkit.event.Listener {
    private static final int MAX_PING = 1000;
    private static final int MAX_JITTER = 500;
    private static final int STEP = 5;

    private final Core core;

    public SettingsMenu(Core core) { this.core = core; }

    /** The registered instance: a per-open object could never receive the chat reply. */
    private static SettingsMenu shared;

    /**
     * The one SettingsMenu, registered as a listener.
     *
     * <p>The menu used to be constructed fresh for every open, which is fine for drawing an inventory
     * but useless for a chat reply - the object that asked the question is gone by the time the player
     * types. The awaiting-name set is static, so the answer must land on a listener that is still
     * registered, hence one shared instance.
     */
    public static SettingsMenu shared(Core core) {
        if (shared == null) {
            shared = new SettingsMenu(core);
            org.bukkit.Bukkit.getPluginManager().registerEvents(shared, core.plugin);
        }
        return shared;
    }

    public void open(Player p) {
        Menu m = new Menu("Settings", 3);
        for (int slot = 0; slot < 27; slot++) {
            m.set(slot, new ItemBuilder(Material.STAINED_GLASS_PANE, 1, 7).name(" ").build());
        }

        UUID id = p.getUniqueId();
        int ping = core.ping.delay(id);
        int jitter = core.ping.jitter(id);
        boolean pingEnabled = core.ping.enabled();

        ItemBuilder connection = new ItemBuilder(pingEnabled ? Material.WATCH : Material.BARRIER)
                .name(ChatColor.GREEN + "Connection")
                .lore(ChatColor.GRAY + "Base ping: " + ChatColor.WHITE + label(ping),
                        ChatColor.GRAY + "Variability: " + ChatColor.WHITE + jitter + " ms",
                        ChatColor.GRAY + "Applies to your real client connection.");
        if (!pingEnabled) connection.lore(ChatColor.RED + "Disabled on this server");
        m.set(4, connection.build());

        ItemBuilder pingItem = new ItemBuilder(Material.WATCH)
                .name(ChatColor.GREEN + "Ping: " + ChatColor.WHITE + label(ping))
                .lore(ChatColor.GRAY + "Current: " + ChatColor.WHITE + label(ping), "");
        if (pingEnabled) {
            pingItem.lore(ChatColor.YELLOW + "Left-click: +5 ms",
                    ChatColor.YELLOW + "Right-click: -5 ms",
                    ChatColor.YELLOW + "Shift-left: +5 ms variability",
                    ChatColor.YELLOW + "Shift-right: -5 ms variability");
            if (ping > 0) pingItem.glow();
        } else {
            pingItem.lore(ChatColor.RED + "Simulated ping is disabled on this server.");
        }
        m.set(11, pingItem.hideAll().build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) {
                if (!core.ping.enabled()) return;
                int currentPing = core.ping.delay(pl.getUniqueId());
                int currentJitter = core.ping.jitter(pl.getUniqueId());
                if (type == ClickType.LEFT) currentPing = Math.min(MAX_PING, currentPing + STEP);
                else if (type == ClickType.RIGHT) currentPing = Math.max(0, currentPing - STEP);
                else if (type == ClickType.SHIFT_LEFT) currentJitter = Math.min(MAX_JITTER, currentJitter + STEP);
                else if (type == ClickType.SHIFT_RIGHT) currentJitter = Math.max(0, currentJitter - STEP);
                core.ping.set(pl, currentPing, currentJitter);
                pl.playSound(pl.getLocation(), Sound.CLICK, 1f, 1f);
                open(pl);
            }
        });

        ItemBuilder jitterItem = new ItemBuilder(Material.REDSTONE_COMPARATOR)
                .name(ChatColor.GREEN + "Variability: " + ChatColor.WHITE + jitter + " ms");
        if (pingEnabled) {
            jitterItem.lore(ChatColor.GRAY + "Each packet is held for the base ping",
                    ChatColor.GRAY + "plus or minus this much, chosen at",
                    ChatColor.GRAY + "random for every packet.",
                    "",
                    ChatColor.GRAY + "Shift-click the ping item to change it.",
                    "",
                    ChatColor.GRAY + "In practice: " + ChatColor.WHITE + practice(ping, jitter));
        } else {
            jitterItem.lore(ChatColor.RED + "Simulated ping is disabled on this server.");
        }
        m.set(15, jitterItem.hideAll().build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) {
                if (!core.ping.enabled()) return;
                core.ping.set(pl, core.ping.delay(pl.getUniqueId()), core.ping.jitter(pl.getUniqueId()));
                pl.playSound(pl.getLocation(), Sound.CLICK, 1f, 1f);
                open(pl);
            }
        });

        m.set(22, new ItemBuilder(Material.BARRIER).name(ChatColor.RED + "Close").build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) { pl.closeInventory(); }
        });

        // A lobby is the hub a queue waits in, not an arena, so each mode family gets its own hub
        // and each player picks their own: a seasonal build, the newest, or the classic they know.
        java.util.List<String> lobbyLore = new java.util.ArrayList<String>(java.util.Arrays.asList(
                ChatColor.GRAY + "Choose which hub you wait in",
                ChatColor.GRAY + "for Bed Wars, Sky Wars and Duels.",
                ""));
        lobbyLore.addAll(java.util.Arrays.asList(currentLobbies(p)));
        lobbyLore.add(ChatColor.YELLOW + "Click to pick");
        m.set(20, new ItemBuilder(Material.COMPASS)
                .name(ChatColor.GREEN + "Lobbies")
                .lore(lobbyLore.toArray(new String[0]))
                .hideAll().build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) { openLobbies(pl); }
        });

        // Import a Quick Buy layout straight from Hypixel by username - the flow the request describes:
        // click, type the name in chat, and your shop layout is replaced.
        m.set(18, new ItemBuilder(Material.CHEST)
                .name(ChatColor.GREEN + "Import Quick Buy layout")
                .lore(ChatColor.GRAY + "Copy a Bed Wars Quick Buy layout from",
                        ChatColor.GRAY + "a Hypixel username. Type the name in",
                        ChatColor.GRAY + "chat after clicking; 'default' restores",
                        ChatColor.GRAY + "the stock layout.",
                        "",
                        ChatColor.YELLOW + "Click to enter a username")
                .hideAll().build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) { promptQuickBuy(pl); }
        });

        m.set(24, new ItemBuilder(Material.BOOK)
                .name(ChatColor.GREEN + "What a lobby is")
                .lore(ChatColor.GRAY + "Each mode has a hub you queue from;",
                        ChatColor.GRAY + "it is never used as an arena.",
                        ChatColor.GRAY + "Picking one only changes where you",
                        ChatColor.GRAY + "stand while you wait.")
                .hideAll().build());
        m.open(p);
    }

    // ---------------------------------------------------------------- quick buy import

    /** Players waiting to type a username for the layout import. */
    private static final java.util.Set<java.util.UUID> awaitingName =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void promptQuickBuy(Player p) {
        p.closeInventory();
        awaitingName.add(p.getUniqueId());
        p.sendMessage(ChatColor.GREEN + "Type the Hypixel username whose Quick Buy layout you want, "
                + "or " + ChatColor.WHITE + "default" + ChatColor.GREEN + " for the stock one.");
        p.sendMessage(ChatColor.GRAY + "Type " + ChatColor.WHITE + "cancel" + ChatColor.GRAY + " to leave it alone.");
    }

    /** Chat line: the username for the import, or cancel. */
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onChat(org.bukkit.event.player.AsyncPlayerChatEvent e) {
        if (!awaitingName.remove(e.getPlayer().getUniqueId())) return;
        e.setCancelled(true);
        final Player p = e.getPlayer();
        final String answer = e.getMessage().trim();
        // the profile service reads Bukkit state, and the chat event is async
        org.bukkit.Bukkit.getScheduler().runTask(core.plugin, new Runnable() {
            @Override public void run() { importQuickBuy(p, answer); }
        });
    }

    /**
     * Apply a layout by name to the player who asked.
     *
     * <p>All the failure modes get a distinct message, because "nothing happened" is the worst
     * outcome for a flow that asks the player to type something: an unknown name, a name with no
     * layout, and a server with no Hypixel API key are three different problems with three different
     * fixes.
     */
    void importQuickBuy(Player p, String answer) {
        if (answer == null || answer.isEmpty() || answer.equalsIgnoreCase("cancel")) {
            p.sendMessage(ChatColor.GRAY + "Quick Buy import cancelled.");
            return;
        }
        net.h2020.api.game.BedwarsTools tools = net.h2020.api.H2020.find(net.h2020.api.game.BedwarsTools.class);
        if (tools == null) {
            p.sendMessage(ChatColor.RED + "The Bed Wars module is not loaded, so there is no shop to set.");
            return;
        }
        java.util.List<String> layout = tools.namedQuickBuyLayout(answer);
        if (layout == null) {
            p.sendMessage(ChatColor.RED + "No layout for " + ChatColor.WHITE + answer + ChatColor.RED
                    + ". A Hypixel username needs an API key on this server; 'default' always works.");
            return;
        }
        String problem = tools.setQuickBuyLayout(p, layout);
        if (problem != null) {
            p.sendMessage(ChatColor.RED + "Could not import that layout: " + problem);
            return;
        }
        int used = 0, empty = 0;
        for (String item : layout) {
            if (item == null || item.trim().isEmpty()) empty++;
            else used++;
        }
        p.playSound(p.getLocation(), Sound.LEVEL_UP, 1f, 1.4f);
        p.sendMessage(ChatColor.GREEN + "Quick Buy layout set from " + ChatColor.WHITE + answer
                + ChatColor.GREEN + " (" + used + " items).");
        if (empty > 0) {
            // Hypixel's own slugs we could not translate would otherwise vanish without a word
            p.sendMessage(ChatColor.GRAY + String.valueOf(empty) + " slot(s) were empty or unrecognised.");
        }
        p.sendMessage(ChatColor.GRAY + "It applies from your next game.");
    }

    /** "Bed Wars: Bedwars Lobby 2023" lines, one per family that has a choice. */
    private String[] currentLobbies(Player p) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (GameFamily f : new GameFamily[]{GameFamily.BEDWARS, GameFamily.SKYWARS, GameFamily.DUELS}) {
            String picked = core.profiles == null ? null : core.profiles.lobbyChoice(p, f.name());
            out.add(ChatColor.GRAY + pretty(f) + ": " + ChatColor.WHITE
                    + (picked == null ? "server default" : picked));
        }
        return out.toArray(new String[0]);
    }

    /**
     * The lobby picker: one row per mode, each its own page of hubs.
     *
     * <p>Only worlds tagged `lobby` are listed, and only those whose tag says they belong to this
     * mode - a Bed Wars hub is not where a Sky Wars queue waits. The server default is always the
     * first entry so a player can go back to it.
     */
    public void openLobbies(Player p) {
        Menu m = new Menu("Where you wait", 3);
        for (int slot = 0; slot < 27; slot++)
            m.set(slot, new ItemBuilder(Material.STAINED_GLASS_PANE, 1, 7).name(" ").build());

        GameFamily[] fams = {GameFamily.BEDWARS, GameFamily.SKYWARS, GameFamily.DUELS};
        Material[] icons = {Material.DIAMOND_SWORD, Material.FEATHER, Material.IRON_SWORD};
        int[] slots = {10, 13, 16};
        for (int i = 0; i < fams.length; i++) {
            final GameFamily fam = fams[i];
            int count = lobbyChoices(fam).size();
            String picked = core.profiles == null ? null : core.profiles.lobbyChoice(p, fam.name());
            ItemBuilder b = new ItemBuilder(icons[i]).name(ChatColor.GREEN + pretty(fam))
                    .lore(ChatColor.GRAY + "Waiting in: " + ChatColor.WHITE
                                    + (picked == null ? "server default" : picked),
                            ChatColor.GRAY + String.valueOf(count) + " hub(s) available",
                            "",
                            ChatColor.YELLOW + "Click to choose");
            m.set(slots[i], b.hideAll().build(), new Menu.Click() {
                @Override public void click(Player pl, ClickType type) { openFamily(pl, fam); }
            });
        }
        m.set(22, new ItemBuilder(Material.ARROW).name(ChatColor.GRAY + "Back").build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) { open(pl); }
        });
        m.open(p);
    }

    /** The hubs of one family, 7 per page, with the server default first. */
    public void openFamily(Player p, GameFamily fam) {
        java.util.List<String> choices = lobbyChoices(fam);
        int rows = Math.max(2, Math.min(6, (choices.size() + 1 + 6) / 7 + 1));
        Menu m = new Menu(pretty(fam) + " hubs", rows);
        for (int slot = 0; slot < rows * 9; slot++)
            m.set(slot, new ItemBuilder(Material.STAINED_GLASS_PANE, 1, 7).name(" ").build());

        String picked = core.profiles == null ? null : core.profiles.lobbyChoice(p, fam.name());
        m.set(4, new ItemBuilder(Material.BARRIER)
                .name(ChatColor.YELLOW + "Server default")
                .lore(ChatColor.GRAY + "Use whatever the server is configured",
                        ChatColor.GRAY + "to send you to.",
                        "",
                        picked == null ? ChatColor.GREEN + "Currently selected" : ChatColor.YELLOW + "Click to use")
                .hideAll().build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) { pick(pl, fam, null); }
        });

        int slot = 9;
        for (final String name : choices) {
            if (slot >= rows * 9 - 1) break;
            boolean on = picked != null && picked.equalsIgnoreCase(name);
            ItemBuilder b = new ItemBuilder(on ? Material.EMERALD : Material.MAP)
                    .name((on ? ChatColor.GREEN : ChatColor.WHITE) + name)
                    .lore(on ? ChatColor.GREEN + "Currently selected"
                             : ChatColor.YELLOW + "Click to wait here");
            if (on) b.glow();
            m.set(slot++, b.hideAll().build(), new Menu.Click() {
                @Override public void click(Player pl, ClickType type) { pick(pl, fam, name); }
            });
        }
        m.set(rows * 9 - 1, new ItemBuilder(Material.ARROW).name(ChatColor.GRAY + "Back").build(), new Menu.Click() {
            @Override public void click(Player pl, ClickType type) { openLobbies(pl); }
        });
        m.open(p);
    }

    private void pick(Player p, GameFamily fam, String world) {
        if (core.profiles != null) core.profiles.setLobbyChoice(p, fam.name(), world);
        p.playSound(p.getLocation(), Sound.LEVEL_UP, 1f, 1.4f);
        p.sendMessage(ChatColor.GREEN + (world == null
                ? "Back to the server default " + pretty(fam) + " hub."
                : "You will wait in " + ChatColor.WHITE + world + ChatColor.GREEN + " for " + pretty(fam) + "."));
        openFamily(p, fam);
    }

    /** Bed Wars / Sky Wars / Duels from the enum name. */
    private static String pretty(GameFamily f) {
        switch (f) {
            case BEDWARS: return "Bed Wars";
            case SKYWARS: return "Sky Wars";
            case DUELS: return "Duels";
            default: return f.name().charAt(0) + f.name().substring(1).toLowerCase();
        }
    }

    /** Hubs of a family: the configured one plus every `lobby`-tagged map that names this mode. */
    private java.util.List<String> lobbyChoices(GameFamily fam) {
        net.h2020.api.map.MapService ms = net.h2020.api.H2020.find(net.h2020.api.map.MapService.class);
        if (ms instanceof net.h2020.maps.MapServiceImpl)
            return ((net.h2020.maps.MapServiceImpl) ms).lobbyChoices(fam);
        return java.util.Collections.emptyList();
    }

    private static String label(int ms) {
        return ms <= 0 ? "Off" : ms + " ms";
    }

    private static String practice(int ping, int jitter) {
        return jitter <= 0 ? "Off" : ping + " +/- " + jitter + " ms";
    }
}
