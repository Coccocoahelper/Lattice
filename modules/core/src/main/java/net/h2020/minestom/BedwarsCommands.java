package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;

/** Bed Wars player commands: /bwstats [player] and /bwleaderboard <stat>. */
public final class BedwarsCommands {

    private BedwarsCommands() { }

    public static void register() {
        MinecraftServer.getCommandManager().register(statsCommand(), leaderboardCommand(), dreamsCommand());
    }

    private static Command statsCommand() {
        Command cmd = new Command("bwstats", "bws");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            BedwarsStatsMenu.open(p);
        });
        cmd.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Run this in game."); return; }
            String name = context.get("player");
            Player target = findPlayer(name);
            if (target != null) {
                BedwarsStatsMenu.open(p, Profiles.get(target));
                return;
            }
            Profiles.Profile pr = Profiles.findByName(name);
            if (pr == null) {
                p.sendMessage(Component.text("\u00a7cNo player called " + name + " has Bed Wars stats."));
                return;
            }
            BedwarsStatsMenu.open(p, pr);
        }, ArgumentType.Word("player"));
        return cmd;
    }

    private static Command leaderboardCommand() {
        Command cmd = new Command("bwleaderboard", "bwtop", "bwlb");
        cmd.setDefaultExecutor((sender, context) -> {
            if (sender instanceof Player p) BedwarsStatsMenu.openLeaderboard(p, "wins");
            else sender.sendMessage(topText("wins"));
        });
        cmd.addSyntax((sender, context) -> {
            String stat = context.get("stat");
            if (sender instanceof Player p) BedwarsStatsMenu.openLeaderboard(p, stat);
            else sender.sendMessage(topText(stat));
        }, ArgumentType.Word("stat"));
        return cmd;
    }

    private static Command dreamsCommand() {
        Command cmd = new Command("dreams", "dream");
        cmd.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Dream rotation: " + BedwarsDreamRotation.current(java.time.LocalDate.now())
                        .mode().displayName());
                return;
            }
            DreamMenu.open(p);
        });
        return cmd;
    }

    static String topText(String stat) {
        StringBuilder sb = new StringBuilder("Bed Wars top " + stat + ":");
        java.util.List<Profiles.TopEntry> top = Profiles.top(stat, 10);
        if (top.isEmpty()) return sb.append(" none yet").toString();
        int i = 1;
        for (Profiles.TopEntry t : top) sb.append("  #").append(i++).append(" ").append(t.name())
                .append("=").append(t.value());
        return sb.toString();
    }

    private static Player findPlayer(String name) {
        if (name == null) return null;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUsername().equalsIgnoreCase(name)) return p;
        return null;
    }
}
