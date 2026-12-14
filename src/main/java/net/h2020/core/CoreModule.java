package net.h2020.core;

import net.h2020.api.H2020;
import net.h2020.api.Module;
import net.h2020.api.core.ProfileService;
import net.h2020.api.core.ScoreboardService;
import net.h2020.api.game.GameManager;
import net.h2020.core.command.AdminCommand;
import net.h2020.core.command.LobbyCommand;
import net.h2020.core.command.PlayCommand;
import net.h2020.api.gui.MenuListener;
import net.h2020.core.tab.TabFilter;
import net.h2020.core.lobby.LobbyBots;
import net.h2020.core.lobby.LobbyManager;
import net.h2020.core.lobby.SettingsMenu;
import net.h2020.core.lobby.npc.NpcManager;
import net.h2020.core.packet.PacketInjector;
import net.h2020.core.packet.PingSimulator;
import net.h2020.core.profile.ChatListener;
import net.h2020.core.profile.ProfileServiceImpl;
import net.h2020.core.profile.StatsListener;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Core: Netty packet injection, profiles/ranks/chat, scoreboards/nametags/tab, matchmaking + bot queue filler,
 * the main/Bed Wars/SkyWars lobbies (items, menus, NPCs, protection, idle bots) and the /play, /lobby, /h2020 commands.
 */
public final class CoreModule implements Module {
    private TabFilter tab;
    private Core core;
    private PacketInjector injector;
    private final java.util.List<Listener> listeners = new java.util.ArrayList<>();

    @Override public String name() { return "core"; }

    /** Set the fake scoreboard date everywhere. */
    public static void applyDate(String date) { HypixelFormat.setDate(date); }

    @Override
    public void enable(JavaPlugin plugin) {
        net.h2020.api.game.GameModes.install();
        // every message the plugins send lives in messages.yml, merged with the defaults on each boot
        net.h2020.api.core.Messages.load(plugin);
        // the two data files a server edits: identity and menu presentation
        for (String res : new String[]{"network.yml", "menus.yml"}) {
            try { plugin.saveResource(res, false); }
            catch (IllegalArgumentException alreadyThere) { /* first run only */ }
        }
        CoreConfig config = new CoreConfig();
        config.load(plugin);
        config.applyNetwork(plugin);
        applyDate(config.date);

        core = new Core(plugin, config);
        net.h2020.core.arena.PvpArena.install(plugin);
        if (plugin.getCommand("playagain") != null) plugin.getCommand("playagain").setExecutor(new net.h2020.core.command.PlayAgainCommand());
        core.scoreboards.setDefaultTab(config.tabHeader, config.tabFooter);
        core.lobby = new LobbyManager(core);
        core.games.setLobbyHooks(core.lobby);
        core.npcs = new NpcManager(core);
        core.lobbyBots = new LobbyBots(core);
        core.profiles.setChangeListener(new ProfileServiceImpl.ChangeListener() {
            @Override public void profileChanged(Player p) { core.lobby.profileChanged(p); }
        });

        H2020.register(ProfileService.class, core.profiles);
        H2020.register(ScoreboardService.class, core.scoreboards);
        H2020.register(GameManager.class, core.games);
        net.h2020.api.core.Sidebars.init(plugin);

        injector = new PacketInjector(plugin.getLogger());
        core.ping = new PingSimulator(core, plugin.getLogger(),
                plugin.getConfig().getBoolean("core.simulated-ping", false));
        // order matters within a priority: profiles/scoreboards first so the lobby can use them on join
        register(plugin, injector);
        register(plugin, core.ping);
        register(plugin, core.profiles);
        register(plugin, core.scoreboards);
        register(plugin, new ChatListener(core));
        register(plugin, new StatsListener(core.profiles));
        // the map editor can configure a generated hub too, but the maps module cannot see core - hand it the
        // two things it needs instead of reversing the dependency
        installHubEditorHooks(core);
        // time played is a duration, not an event: it needs its own minute ticker
        net.h2020.core.profile.PlaytimeAwarder.start(plugin, core.profiles, core.games);
        register(plugin, core.games);
        register(plugin, new MenuListener());
        tab = new TabFilter(plugin);
        tab.start();
        register(plugin, tab);
        register(plugin, core.lobby);
        register(plugin, core.npcs);

        register(plugin, new net.h2020.core.command.HelpMenu());
        command(plugin, "play", new PlayCommand(core));
        // Hypixel's map browser: /maps opens the selector, and a bare /maps is what players type.
        command(plugin, "maps", new org.bukkit.command.CommandExecutor() {
            @Override public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command cmd,
                                                String label, String[] args) {
                // "describe" answers the console too, on purpose: a chest GUI cannot be inspected from a terminal, so
                // this is the only way to check the selector's contents on a live server without a second client.
                if (!(sender instanceof Player)) {
                    if (args.length >= 1 && args[0].equalsIgnoreCase("describe")) {
                        net.h2020.api.game.GameType cm = args.length > 1
                                ? net.h2020.api.game.GameType.byId(args[1].toLowerCase()) : null;
                        for (String l : net.h2020.core.lobby.MapSelector.describe(null, cm, 0)) {
                            sender.sendMessage(org.bukkit.ChatColor.GRAY + l);
                        }
                        return true;
                    }
                    sender.sendMessage(net.h2020.api.core.Messages.get("core.command.players-only"));
                    return true;
                }
                Player p = (Player) sender;
                if (args.length >= 1) {
                    // /maps <mode id> opens straight onto that mode, which is what the lobby NPCs need
                    if (args[0].equalsIgnoreCase("describe")) {
                        // a chest GUI cannot be read from a terminal; this prints the same contents as text
                        net.h2020.api.game.GameType m = args.length > 1
                                ? net.h2020.api.game.GameType.byId(args[1].toLowerCase()) : null;
                        for (String l : net.h2020.core.lobby.MapSelector.describe(p, m, 0)) {
                            sender.sendMessage(org.bukkit.ChatColor.GRAY + l);
                        }
                        return true;
                    }
                    net.h2020.api.game.GameType t = net.h2020.api.game.GameType.byId(args[0].toLowerCase());
                    if (t != null) { net.h2020.core.lobby.MapSelector.open(p, t); return true; }
                }
                net.h2020.core.lobby.MapSelector.open(p);
                return true;
            }
        });
        command(plugin, "lobby", new LobbyCommand(core));
        command(plugin, "settings", new org.bukkit.command.CommandExecutor() {
            @Override public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command cmd,
                                                String label, String[] args) {
                if (!(sender instanceof Player)) {
                    sender.sendMessage(net.h2020.api.core.Messages.get("core.command.players-only"));
                    return true;
                }
                SettingsMenu.shared(core).open((Player) sender);
                return true;
            }
        });
        net.h2020.core.command.SpectateCommand spec = new net.h2020.core.command.SpectateCommand(core);
        command(plugin, "spectate", spec);
        org.bukkit.command.PluginCommand sp = plugin.getCommand("spectate");
        if (sp != null) sp.setTabCompleter(spec);
        AdminCommand admin = new AdminCommand(core);
        PluginCommand h = plugin.getCommand("h2020");
        if (h != null) { h.setExecutor(admin); h.setTabCompleter(admin); }
        // every subcommand also answers on its own (/games, /replay, /arena ...), so the tree stops needing the
        // /h2020 prefix for the things an operator types all day
        net.h2020.core.command.AdminRoots.register(plugin, admin);
        PluginCommand play = plugin.getCommand("play");
        if (play != null) play.setTabCompleter(new PlayCommand(core));

        injector.injectAll();
        core.filler.start();
        // everything below needs the other modules (maps, bots) which enable after core
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override public void run() {
                core.lobby.applyWorldSettings();
                core.lobby.start();
                // hubs keep their players: falling off a lobby edge is a rescue, not a death
                net.h2020.core.lobby.VoidGuard guard = new net.h2020.core.lobby.VoidGuard(plugin, core.lobby);
                register(plugin, guard);
                guard.start();
                core.npcs.start();
                core.lobbyBots.start();
            }
        });
        Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() { core.profiles.saveAll(); }
        }, 20L * 300, 20L * 300);
    }

    private void register(JavaPlugin plugin, Listener l) {
        PluginManager pm = Bukkit.getPluginManager();
        pm.registerEvents(l, plugin);
        listeners.add(l);
    }

    private static void command(JavaPlugin plugin, String name, org.bukkit.command.CommandExecutor ex) {
        PluginCommand c = plugin.getCommand(name);
        if (c != null) c.setExecutor(ex);
    }

    @Override
    public void disable() {
        if (core == null) return;
        try { core.games.shutdownAll(); } catch (Throwable ignored) {}
        try { core.npcs.stop(); } catch (Throwable ignored) {}
        core.profiles.saveAll();
        if (injector != null) injector.uninjectAll();
        core.scoreboards.shutdown();
        for (Listener l : listeners) HandlerList.unregisterAll(l);
        listeners.clear();
        core = null;
    }

    /**
     * Give the map editor access to the lobby's spawn and NPC pads.
     *
     * <p>Core depends on maps, not the other way round, so the editor gets callbacks rather than a Core reference.
     * Without this the main lobby - a generated hub with no map folder - could not be configured in game at all.
     */
    private void installHubEditorHooks(final Core core) {
        net.h2020.maps.MapEditService.installHubHooks(new net.h2020.maps.MapEditService.HubHooks(
                new net.h2020.maps.MapEditService.HubSpawn() {
                    @Override public org.bukkit.Location spawn(org.bukkit.World w) { return core.lobby.spawn(w); }
                    @Override public void setSpawn(org.bukkit.Location at) { core.lobby.setSpawn(at); }
                    @Override public org.bukkit.World mainLobby() { return core.lobby.lobbyWorld(null); }
                    @Override public org.bukkit.World familyLobby(net.h2020.api.game.GameFamily f) { return core.lobby.lobbyWorld(f); }
                    @Override public net.h2020.api.game.GameFamily familyOf(org.bukkit.World w) { return core.lobby.familyOf(w); }
                    @Override public boolean isMainLobby(org.bukkit.World w) { return core.lobby.isMainLobby(w); }
                },
                new net.h2020.maps.MapEditService.HubNpcs() {
                    @Override public java.util.Map<String, org.bukkit.Location> positions() { return core.npcs.positions(); }
                    @Override public boolean move(String id, org.bukkit.Location at) { return core.npcs.move(id, at); }
                }));
    }
}
