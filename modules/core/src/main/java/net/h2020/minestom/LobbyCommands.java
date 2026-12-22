package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.ArgumentWord;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerChatEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Lobby-side player commands: /maps, /lobby, /play, /spectate, /playagain, /settings, plus Hypixel chat formatting
 * and per-world recipients (main's ChatListener).
 */
public final class LobbyCommands {

    private static final long LOBBY_CONFIRM_MS = 10000L;
    private static final Map<UUID, Long> LOBBY_CONFIRM = new HashMap<UUID, Long>();
    /** Set by the api module so /playagain uses the shared LastGame + cooldown flow. */
    private static java.util.function.Function<Player, String> playAgainHandler;

    private LobbyCommands() { }

    public static void setPlayAgainHandler(java.util.function.Function<Player, String> handler) {
        playAgainHandler = handler;
    }

    /** Requeue a player for the mode/map they last finished; used by /playagain and the end-screen item. */
    public static String requeueLast(Player p, MapCatalog catalog, Games games) {
        if (playAgainHandler != null) return playAgainHandler.apply(p);
        GameModes.Mode mode = LastMode.of(p);
        if (mode == null) return "\u00a7cYou have not finished a game yet.";
        Lobby.enterGame(p);
        return GameStart.byMode(games, catalog, p, mode);
    }

    public static void register(MapCatalog catalog, Games games) {
        MinecraftServer.getCommandManager().register(mapsCommand(catalog), lobbyCommand(games),
                playCommand(catalog, games), spectateCommand(games), playAgainCommand(catalog, games),
                settingsCommand());
        BedwarsCommands.register();
        DreamMenu.init(games, catalog);

        // chat: rank prefix + Bed Wars star / SkyWars level, color stripping, per-world recipients
        MinecraftServer.getGlobalEventHandler().addListener(PlayerChatEvent.class, event -> {
            Player p = event.getPlayer();
            Profiles.Profile d = Profiles.get(p);
            Object game = p.getInstance() == null ? null : games.gameAt(p.getInstance());
            String family = null;
            if (game instanceof LatticeGame lg) family = lg.family();
            else family = Lobby.familyOf(p.getInstance());
            String level = "";
            if ("BEDWARS".equalsIgnoreCase(family)) level = HypixelFormat.bedwarsStar(d.bwStar) + " ";
            else if ("SKYWARS".equalsIgnoreCase(family)) level = HypixelFormat.skywarsLevelColor(d.swLevel)
                    + "[" + d.swLevel + "\u22c6] ";
            String head = d.rank == Rank.NONE
                    ? "\u00a77" + p.getUsername() + "\u00a77: "
                    : d.prefix() + p.getUsername() + "\u00a7f: ";
            String msg = stripColor(event.getRawMessage());
            event.setFormattedMessage(Component.text(level + head + msg));
            event.getRecipients().removeIf(r -> r.getInstance() != p.getInstance());
        });
    }

    static String stripColor(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7' && i + 1 < text.length()) { i++; continue; }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String[] rawArgs(String input, String... roots) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length == 0) return all;
        for (String r : roots)
            if (all[0].equalsIgnoreCase(r)) return Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    private static Command mapsCommand(MapCatalog catalog) {
        Command cmd = new Command("maps");
        cmd.setDefaultExecutor((sender, context) -> maps(sender, rawArgs(context.getInput(), "maps"), catalog));
        return cmd;
    }

    private static void maps(net.minestom.server.command.CommandSender sender, String[] args, MapCatalog catalog) {
        MapCatalog cat = MapSelectorMenu.catalog() != null ? MapSelectorMenu.catalog() : catalog;
        boolean describe = args.length >= 1 && args[0].equalsIgnoreCase("describe");
        if (describe) {
            String modeId = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "bedwars_eight_one";
            GameModes.Mode m = mode(args.length >= 2 ? args[1] : null);
            sender.sendMessage("\u00a77" + MapSelectorMenu.describe(cat, m == null ? modeId : m.id(), 0));
            return;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("\u00a7cPlayers only. Use /maps describe [mode] from the console.");
            return;
        }
        GameModes.Mode m = args.length >= 1 ? mode(args[0]) : null;
        if (m != null) MapSelectorMenu.open(p, m.id());
        else MapSelectorMenu.open(p);
    }

    private static GameModes.Mode mode(String raw) {
        if (raw == null) return null;
        String a = raw.toLowerCase(Locale.ROOT);
        a = switch (a) {
            case "bw_solo", "bedwars_solo", "bw1" -> "bedwars_eight_one";
            case "bw_doubles", "bedwars_doubles", "bw2" -> "bedwars_eight_two";
            case "bw_3v3v3v3", "bw3" -> "bedwars_four_three";
            case "bw_4v4v4v4", "bw4" -> "bedwars_four_four";
            case "skywars_solo_normal", "sw_normal" -> "solo_normal";
            case "skywars_solo_insane", "sw_insane" -> "solo_insane";
            case "skywars_teams_normal" -> "teams_normal";
            case "skywars_teams_insane" -> "teams_insane";
            default -> a;
        };
        return GameModes.byId(a);
    }

    private static Command lobbyCommand(Games games) {
        Command cmd = new Command("lobby", "l", "hub");
        ArgumentWord arg = (ArgumentWord) ArgumentType.Word("target");
        arg.setSuggestionCallback((sender, context, suggestion) -> {
            for (String s : new String[]{"main", "bedwars", "skywars", "duels", "practice"})
                suggestion.addEntry(new SuggestionEntry(s));
        });
        cmd.setDefaultExecutor((sender, context) ->
                lobby(sender, rawArgs(context.getInput(), "lobby", "l", "hub"), games));
        cmd.addSyntax((sender, context) -> lobby(sender, new String[]{context.get("target")}, games), arg);
        return cmd;
    }

    private static void lobby(net.minestom.server.command.CommandSender sender, String[] args, Games games) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
        Object raw = p.getInstance() == null ? null : games.gameAt(p.getInstance());
        LatticeGame game = raw instanceof LatticeGame lg ? lg : null;
        String target = null;
        boolean explicit = args.length > 0 && args[0] != null && !args[0].isBlank();
        if (explicit) {
            String a = args[0].toLowerCase(Locale.ROOT);
            if (a.startsWith("b")) target = Lobby.BEDWARS;
            else if (a.startsWith("s")) target = Lobby.SKYWARS;
            else if (a.startsWith("d")) target = Lobby.DUELS;
            else if (a.startsWith("p")) target = Lobby.PRACTICE;
            else target = Lobby.MAIN;
        } else if (game != null && game.family() != null && !game.family().isBlank()) {
            target = game.family();
        }
        if (game != null && "PLAYING".equalsIgnoreCase(game.gameState()) && !game.isGhost(p)
                && p.getGameMode() != GameMode.SPECTATOR) {
            long now = System.currentTimeMillis();
            Long at = LOBBY_CONFIRM.get(p.getUuid());
            if (at == null || now - at > LOBBY_CONFIRM_MS) {
                LOBBY_CONFIRM.put(p.getUuid(), now);
                p.sendMessage(Component.text("\u00a7eAre you sure? Type /lobby again if you really want to quit."));
                return;
            }
        }
        LOBBY_CONFIRM.remove(p.getUuid());
        if (p.getGameMode() == GameMode.SPECTATOR && game == null) p.setGameMode(GameMode.ADVENTURE);
        if (explicit && target != null && Lobby.MAIN.equals(target)) Lobby.send(p, Lobby.MAIN);
        else if (target != null) Lobby.send(p, target);
        else Lobby.send(p);
        p.sendMessage(Component.text(target == null || Lobby.MAIN.equals(target)
                ? "\u00a7aSent you to the main lobby."
                : "\u00a7aSent you to the " + pretty(target) + " lobby."));
    }

    private static String pretty(String family) {
        return switch (Lobby.familyKey(family)) {
            case Lobby.BEDWARS -> "Bed Wars";
            case Lobby.SKYWARS -> "SkyWars";
            case Lobby.DUELS -> "Duels";
            case Lobby.PRACTICE -> "Practice";
            default -> "main";
        };
    }

    private static Command playCommand(MapCatalog catalog, Games games) {
        Command cmd = new Command("play");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            sender.sendMessage("Usage: /play <id>  Modes: " + ids());
        });
        cmd.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String raw = context.get("id");
            GameModes.Mode mode = GameModes.byId(alias(raw));
            if (mode == null) {
                sender.sendMessage("\u00a7cUnknown game. Available: " + ids());
                return;
            }
            Lobby.enterGame(p);
            p.sendMessage(GameStart.byMode(games, catalog, p, mode));
        }, ArgumentType.Word("id"));
        return cmd;
    }

    private static ArgumentWord spectateArg(Games games) {
        ArgumentWord arg = (ArgumentWord) ArgumentType.Word("target");
        arg.setSuggestionCallback((sender, context, suggestion) -> {
            String pre = suggestion.getInput() == null ? "" : suggestion.getInput().toLowerCase(Locale.ROOT);
            for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
                if (!(sender instanceof Player s) || o != s)
                    if (o.getUsername().toLowerCase(Locale.ROOT).startsWith(pre))
                        suggestion.addEntry(new SuggestionEntry(o.getUsername()));
            }
            for (Object g : games.all())
                if (g instanceof LatticeGame lg && lg.gameId() != null
                        && lg.gameId().toLowerCase(Locale.ROOT).startsWith(pre))
                    suggestion.addEntry(new SuggestionEntry(lg.gameId()));
        });
        return arg;
    }

    private static Command spectateCommand(Games games) {
        Command cmd = new Command("spectate", "spec");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            p.stopSpectating();
            Object cur = games.gameAt(p.getInstance());
            if (cur instanceof LatticeGame lg) lg.leave(p.getUuid());
            Lobby.send(p, Lobby.MAIN);
            p.sendMessage(Component.text("\u00a77You are no longer spectating."));
        });
        cmd.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String targetArg = context.get("target");
            Object byId = games.byId(targetArg);
            if (byId instanceof LatticeGame lg) { spectateGame(p, lg, games); return; }
            Player target = null;
            for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
                if (o.getUsername().equalsIgnoreCase(targetArg)) { target = o; break; }
            if (target == null) {
                sender.sendMessage("\u00a7cNo player or game called " + targetArg + ".");
                return;
            }
            if (target == p) {
                sender.sendMessage("\u00a7cYou cannot spectate yourself.");
                return;
            }
            Object targetGame = games.gameAt(target.getInstance());
            if (targetGame == null) {
                sender.sendMessage("\u00a7c" + target.getUsername() + " is not in a game.");
                return;
            }
            Object cur = games.gameAt(p.getInstance());
            if (cur instanceof LatticeGame game) game.leave(p.getUuid());
            Lobby.hideSidebar(p);
            p.getInventory().clear();
            p.setGameMode(GameMode.SPECTATOR);
            p.setInstance(target.getInstance(), target.getPosition());
            p.spectate(target);
            p.sendMessage(Component.text("\u00a77Spectating \u00a7a" + target.getUsername()
                    + "\u00a77. Use /spectate to stop."));
        }, spectateArg(games));
        return cmd;
    }

    private static void spectateGame(Player p, LatticeGame game, Games games) {
        if (game.instance() == null) {
            p.sendMessage(Component.text("\u00a7cThat game is not in a world."));
            return;
        }
        Object cur = games.gameAt(p.getInstance());
        if (cur instanceof LatticeGame lg && lg != game) lg.leave(p.getUuid());
        Lobby.hideSidebar(p);
        p.getInventory().clear();
        p.setGameMode(GameMode.SPECTATOR);
        Pos spawn = game.spectatorSpawn();
        p.setInstance(game.instance(), spawn == null ? new Pos(0, 64, 0) : spawn);
        p.sendMessage(Component.text("\u00a77Spectating game \u00a7a" + game.gameId() + " \u00a77("
                + game.gameMap() + "). Use /spectate to stop."));
    }

    private static Command playAgainCommand(MapCatalog catalog, Games games) {
        Command cmd = new Command("playagain", "pa");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String reply = requeueLast(p, catalog, games);
            if (reply != null && !reply.isEmpty()) p.sendMessage(Component.text(reply));
        });
        return cmd;
    }

    private static Command settingsCommand() {
        Command cmd = new Command("settings");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            SettingsMenu.open(p);
        });
        return cmd;
    }

    private static String alias(String s) {
        String a = s.toLowerCase(Locale.ROOT);
        return switch (a) {
            case "bw_solo", "bedwars_solo", "bw1" -> "bedwars_eight_one";
            case "bw_doubles", "bedwars_doubles", "bw2" -> "bedwars_eight_two";
            case "bw_3v3v3v3", "bw3" -> "bedwars_four_three";
            case "bw_4v4v4v4", "bw4" -> "bedwars_four_four";
            case "skywars_solo_normal", "sw_normal" -> "solo_normal";
            case "skywars_solo_insane", "sw_insane" -> "solo_insane";
            case "skywars_teams_normal" -> "teams_normal";
            case "skywars_teams_insane" -> "teams_insane";
            default -> a;
        };
    }

    private static String ids() {
        List<String> out = new ArrayList<String>();
        for (GameModes.Mode m : GameModes.all()) out.add(m.id());
        return String.join(", ", out);
    }
}
