package net.h2020.minestom;

import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;

import java.util.List;

/**
 * {@code /lattice} - the server command on the Minestom side.
 *
 * <p>The core registers the commands every module shares (maps, genspeed, play, modes, leave, games); game modules
 * add their own syntaxes to this command when they install.
 */
public final class LatticeCommand extends Command {

    private final net.minestom.server.instance.InstanceContainer lobbyInstance;
    private final net.minestom.server.coordinate.Pos lobbySpawn;
    private final MapCatalog catalog;
    private final MapEditService editor;
    private java.util.function.BiPredicate<net.minestom.server.command.CommandSender, String[]> fallback;

    /** What everybody may use; every other subcommand, of any module, is for operators. Replays check their own. */
    private static final java.util.Set<String> OPEN = java.util.Set.of(
            "maps", "modes", "genspeed", "games", "play", "leave", "answer", "kit", "replay");

    @Override
    public java.util.Collection<net.minestom.server.command.builder.CommandSyntax> addSyntax(
            net.minestom.server.command.builder.CommandExecutor executor,
            net.minestom.server.command.builder.arguments.Argument<?>... args) {
        if (args.length > 0 && OPEN.contains(args[0].getId())) return super.addSyntax(executor, args);
        return super.addSyntax((sender, context) -> {
            if (requireOp(sender)) executor.apply(sender, context);
        }, args);
    }

    public LatticeCommand(final MapCatalog catalog, final Games games,
                          final net.minestom.server.instance.InstanceContainer lobby,
                          final net.minestom.server.coordinate.Pos lobbySpawn) {
        this(catalog, games, lobby, lobbySpawn, MapEditService.instance());
    }

    public LatticeCommand(final MapCatalog catalog, final Games games,
                          final net.minestom.server.instance.InstanceContainer lobby,
                          final net.minestom.server.coordinate.Pos lobbySpawn,
                          final MapEditService editor) {
        super("lattice");
        this.lobbyInstance = lobby;
        this.lobbySpawn = lobbySpawn;
        this.catalog = catalog;
        this.editor = editor;

        setDefaultExecutor((sender, context) -> {
            String[] args = parseArgs(context.getInput());
            if (args.length > 0 && fallback != null && fallback.test(sender, args)) return;
            sender.sendMessage(
                    "Lattice (Minestom). " + catalog.size() + " maps loaded, " + games.size() + " game(s) running. "
                            + "Try /lattice maps <family>, /lattice genspeed <family>, /lattice play <map>.");
        });

        // /lattice maps <family> - the arenas of one family, the same set the Bukkit selector shows
        addSyntax((sender, context) -> {
            String family = context.get("family");
            List<MapInfo> maps = catalog.arenas(family.toUpperCase(java.util.Locale.ROOT));
            if (maps.isEmpty()) {
                sender.sendMessage("No maps for family " + family + ".");
                return;
            }
            StringBuilder sb = new StringBuilder("Arenas for " + family + ": " + maps.size());
            int shown = 0;
            for (MapInfo m : maps) {
                if (shown++ >= 10) { sb.append(", ..."); break; }
                sb.append(shown == 1 ? " " : ", ").append(m.name());
            }
            sender.sendMessage(sb.toString());
        }, ArgumentType.Literal("maps"), ArgumentType.Word("family"));

        // /lattice genspeed <family> - how many maps resolve to each category, and the rule they get
        addSyntax((sender, context) -> {
            String family = context.get("family");
            int fast = 0, medium = 0, slow = 0, unset = 0;
            for (MapInfo m : catalog.arenas(family.toUpperCase(java.util.Locale.ROOT))) {
                GeneratorSpeed s = GeneratorSpeed.parse(m.generatorSpeed());
                if (s == null) unset++;
                else switch (s) { case FAST -> fast++; case MEDIUM -> medium++; case SLOW -> slow++; }
            }
            sender.sendMessage("Generator speed (" + family + "): " + fast + " fast, " + medium + " medium, "
                    + slow + " slow, " + unset + " unset.  Rule: fast " + GeneratorSpeed.FAST.ironPerDrop
                    + " iron per " + GeneratorSpeed.FAST.ironTicksSmall + "t, medium "
                    + GeneratorSpeed.MEDIUM.ironPerDrop + " per " + GeneratorSpeed.MEDIUM.ironTicksSmall
                    + "t, slow " + GeneratorSpeed.SLOW.ironPerDrop + " per " + GeneratorSpeed.SLOW.ironTicksSmall + "t.");
        }, ArgumentType.Literal("genspeed"), ArgumentType.Word("family"));

        // /lattice play <map> - build the arena for the map's family and put the caller on a spawn
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            MapInfo map = catalog.resolve(context.get("map"));
            if (map == null) { sender.sendMessage("No map named " + context.get("map") + "."); return; }
            if (map.isLobby()) { sender.sendMessage(map.name() + " is a lobby, not an arena."); return; }
            sender.sendMessage(GameStart.byMap(games, player, map));
        }, ArgumentType.Literal("play"), ArgumentType.Word("map"));

        // /lattice leave - leave the game you are in and go back to the main lobby
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(player.getInstance());
            if (g == null) { sender.sendMessage("You are not in a game."); return; }
            if (Lobby.spawn() != null) {
                Lobby.send(player);
            } else {
                if (g instanceof LatticeGame game) game.leave(player.getUuid());
                player.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
                player.setInstance(lobbyInstance, lobbySpawn);
            }
            sender.sendMessage("Left the game.");
        }, ArgumentType.Literal("leave"));

        // /lattice modes - the queue modes the port knows (main's per-family layout)
        addSyntax((sender, context) -> MapAdmin.modes(sender), ArgumentType.Literal("modes"));

        // /lattice games - what is running and how much iron each forge has produced
        addSyntax((sender, context) -> {
            if (games.size() == 0) { sender.sendMessage("No games running."); return; }
            for (Object g : games.all())
                if (g instanceof LatticeGame game) sender.sendMessage(game.report());
        }, ArgumentType.Literal("games"));

        // /lattice rank <player> <rank> [pluscolor] - set a player's Hypixel rank (persisted with the profile)
        addSyntax((sender, context) -> setRank(sender, context.get("player"), context.get("rankValue"), null),
                ArgumentType.Literal("rank"), ArgumentType.Word("player"), ArgumentType.Word("rankValue"));
        addSyntax((sender, context) -> setRank(sender, context.get("player"), context.get("rankValue"), context.get("plus")),
                ArgumentType.Literal("rank"), ArgumentType.Word("player"), ArgumentType.Word("rankValue"),
                ArgumentType.Word("plus"));

        // /lattice level <player> <level> - set a player's network level (persisted with the profile)
        addSyntax((sender, context) -> {
            if (!ManagementCommands.isOperator(sender)) {
                sender.sendMessage("\u00a7cYou do not have permission to use this command.");
                return;
            }
            Player t = findPlayer(context.get("player"));
            if (t == null) { sender.sendMessage("\u00a7cUnknown player " + context.get("player")); return; }
            int lvl;
            try { lvl = Integer.parseInt(context.get("levelValue")); }
            catch (NumberFormatException e) { sender.sendMessage("\u00a7cLevel must be a number."); return; }
            if (lvl < 1) { sender.sendMessage("\u00a7cLevel must be at least 1."); return; }
            Profiles.setNetworkLevel(t, lvl);
            sender.sendMessage("\u00a7aSet " + t.getUsername() + "'s network level to " + lvl + ".");
        }, ArgumentType.Literal("level"), ArgumentType.Word("player"), ArgumentType.Word("levelValue"));

        // /lattice import <family> <world folder> [name] - an ordinary Minecraft world into a playable map
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapImport.command(sender, new String[0], catalog, java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        }, ArgumentType.Literal("import"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapImport.command(sender, context.get("args"), catalog, java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        }, ArgumentType.Literal("import"), ArgumentType.StringArray("args"));

        // /lattice edit <map> [leave|selftest] - the in-game map editor and hub editor (main AdminCommand parity)
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.edit(sender, new String[0], catalog, editor);
        }, ArgumentType.Literal("edit"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.edit(sender, context.get("args"), catalog, editor);
        }, ArgumentType.Literal("edit"), ArgumentType.StringArray("args"));

        // /lattice setlobby <spawn|npc> [npc-id]
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.setlobby(sender, new String[0]);
        }, ArgumentType.Literal("setlobby"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.setlobby(sender, context.get("args"));
        }, ArgumentType.Literal("setlobby"), ArgumentType.StringArray("args"));

        // /lattice setpoi <map> <key> [head]
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.setpoi(sender, new String[0], catalog);
        }, ArgumentType.Literal("setpoi"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.setpoi(sender, context.get("args"), catalog);
        }, ArgumentType.Literal("setpoi"), ArgumentType.StringArray("args"));

        // /lattice teamshift <map> swap|rotate|offset ...
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.teamshift(sender, new String[0], catalog, editor);
        }, ArgumentType.Literal("teamshift"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.teamshift(sender, context.get("args"), catalog, editor);
        }, ArgumentType.Literal("teamshift"), ArgumentType.StringArray("args"));

        // /lattice maptag <map> <tag,tag|-> and /lattice tags
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.maptag(sender, new String[0], catalog);
        }, ArgumentType.Literal("maptag"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.maptag(sender, context.get("args"), catalog);
        }, ArgumentType.Literal("maptag"), ArgumentType.StringArray("args"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.tags(sender, catalog);
        }, ArgumentType.Literal("tags"));

        // /lattice maplist <mode-id> - selector view of maps for a mode
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.maplist(sender, new String[0], catalog);
        }, ArgumentType.Literal("maplist"));
        addSyntax((sender, context) -> {
            if (requireOp(sender)) MapAdmin.maplist(sender, context.get("args"), catalog);
        }, ArgumentType.Literal("maplist"), ArgumentType.StringArray("args"));
    }

    /** Install the fallback dispatcher for subcommands owned by the api module (/h2020 admin tree). */
    public void setFallback(java.util.function.BiPredicate<net.minestom.server.command.CommandSender, String[]> fb) {
        this.fallback = fb;
    }

    private static String[] parseArgs(String input) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length > 0 && (all[0].equalsIgnoreCase("lattice") || all[0].equalsIgnoreCase("lat")))
            return java.util.Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    private static boolean requireOp(net.minestom.server.command.CommandSender sender) {
        if (ManagementCommands.isOperator(sender)) return true;
        sender.sendMessage("\u00a7cYou do not have permission to use this command.");
        return false;
    }

    private static Player findPlayer(String name) {
        if (name == null) return null;
        for (Player p : net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUsername().equalsIgnoreCase(name)) return p;
        return null;
    }

    private static void setRank(net.minestom.server.command.CommandSender sender, String playerName,
                                String rankRaw, String plusColor) {
        if (!ManagementCommands.isOperator(sender)) {
            sender.sendMessage("\u00a7cYou do not have permission to use this command.");
            return;
        }
        Player t = findPlayer(playerName);
        Rank rank = Rank.parse(rankRaw);
        if (t == null || rank == null) {
            sender.sendMessage("\u00a7cUnknown player or rank. Ranks: NONE, VIP, VIP_PLUS, MVP, MVP_PLUS, "
                    + "MVP_PLUS_PLUS, YOUTUBE, ADMIN");
            return;
        }
        Profiles.setRank(t, rank, plusColor);
        Profiles.Profile pr = Profiles.get(t);
        sender.sendMessage("\u00a7aSet " + t.getUsername() + " to " + pr.displayName(t.getUsername()));
    }
}
