package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerChatEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The lobby-side player commands from the Bukkit core: {@code /lobby} (/l, /hub), {@code /play <id>},
 * {@code /spectate [player]} and {@code /playagain}, plus the lobby chat format and per-world chat recipients.
 */
public final class LobbyCommands {

    private LobbyCommands() { }

    public static void register(MapCatalog catalog, Games games) {
        MinecraftServer.getCommandManager().register(lobbyCommand(), playCommand(catalog, games),
                spectateCommand(games), playAgainCommand(catalog, games), settingsCommand());
        BedwarsCommands.register();
        DreamMenu.init(games, catalog);

        // chat: "Name: msg" in gray/white, seen only by players in the same world (the Bukkit ChatListener rules)
        MinecraftServer.getGlobalEventHandler().addListener(PlayerChatEvent.class, event -> {
            Player p = event.getPlayer();
            String msg = event.getRawMessage();
            event.setFormattedMessage(Component.text(p.getUsername() + ": " + msg));
            event.getRecipients().removeIf(r -> r.getInstance() != p.getInstance());
        });
    }

    private static Command lobbyCommand() {
        Command cmd = new Command("lobby", "l", "hub");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            Lobby.send(p);
            p.sendMessage(Component.text("\u00a7aSent you to the main lobby."));
        });
        return cmd;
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

    private static Command spectateCommand(Games games) {
        Command cmd = new Command("spectate", "spec");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            p.stopSpectating();
            Lobby.send(p);
            p.sendMessage(Component.text("\u00a77You are no longer spectating."));
        });
        cmd.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String name = context.get("player");
            Player target = null;
            for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
                if (o.getUsername().equalsIgnoreCase(name)) { target = o; break; }
            if (target == null) {
                sender.sendMessage("\u00a7cNo player called " + name + ".");
                return;
            }
            if (target == p) {
                sender.sendMessage("\u00a7cYou cannot spectate yourself.");
                return;
            }
            if (games.gameAt(target.getInstance()) == null) {
                sender.sendMessage("\u00a7c" + target.getUsername() + " is not in a game.");
                return;
            }
            Object cur = games.gameAt(p.getInstance());
            if (cur instanceof LatticeGame game) game.leave(p.getUuid());
            Lobby.hideSidebar(p);
            p.setGameMode(GameMode.SPECTATOR);
            p.setInstance(target.getInstance(), target.getPosition());
            p.spectate(target);
            p.sendMessage(Component.text("\u00a77Spectating \u00a7a" + target.getUsername()
                    + "\u00a77. Use /spectate to stop."));
        }, ArgumentType.Word("player"));
        return cmd;
    }

    private static Command playAgainCommand(MapCatalog catalog, Games games) {
        Command cmd = new Command("playagain", "ra");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            GameModes.Mode mode = LastMode.of(p);
            if (mode == null) {
                p.sendMessage(Component.text("\u00a7cYou have not finished a game yet."));
                return;
            }
            Lobby.enterGame(p);
            p.sendMessage(GameStart.byMode(games, catalog, p, mode));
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
