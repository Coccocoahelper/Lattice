package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.entity.Player;

/** Clickable /help page replacing the vanilla management help (main's HelpMenu). */
public final class HelpMenu {

    private static final String[][] PLAY = {
            {"/play bedwars_eight_one", "Bed Wars Solo (also _eight_two, _four_three, _four_four)"},
            {"/play solo_normal", "SkyWars Solo Normal (also solo_insane, teams_normal, teams_insane)"},
            {"/duel ", "Challenge a player: /duel <player>, they answer with accept or deny"},
            {"/practice", "Bridging, clutching, fireball and bow drills"},
            {"/private 2", "Bed Wars with friends: /private [players] [mode] [map] gives a code"},
            {"/joincode ", "Into a private game: /joincode <code>"},
            {"/spectate ", "Watch a player's game: /spectate <player>"},
            {"/playagain", "Another game of the last mode"},
            {"/rejoin", "Back into a running game after a lost connection"},
            {"/lattice replay list", "Your recorded games"},
            {"/settings", "Your settings"},
            {"/lobby", "Back to the lobby (aliases /l, /hub)"},
            {"/shout ", "Bed Wars: talk to every team in team modes"},
    };

    private static final String[][] ADMIN = {
            {"/h2020 games", "List running games with ids and maps"},
            {"/h2020 create bedwars_eight_one Speedway", "Start a game on a chosen map"},
            {"/h2020 start ", "Fill a waiting game with bots so it starts now"},
            {"/h2020 join ", "Put a player or bot into a game: /h2020 join <player> <mode>"},
            {"/h2020 watch ", "Spectate a game: /h2020 watch <gameId>"},
            {"/spectate ", "Spectate a player (camera follows them): /spectate <player>"},
            {"/h2020 fillspeed 1", "How fast bots fill lobbies (1 = Hypixel-like 20-60 s)"},
            {"/h2020 cheaters 0", "Percent of queue bots that cheat (Watchdog bans them)"},
            {"/h2020 date today", "Scoreboard date: today's real date (or 2020, or MM/dd/yy)"},
            {"/h2020 rank ", "Set a rank: /h2020 rank <player> MVP_PLUS RED"},
            {"/h2020 bots 15", "Number of idle bots in the lobby"},
    };

    private static final String[][] TOOLS = {
            {"/bot spawn ", "Spawn a bot: /bot spawn [name] [KILLAURA|REACH|FLY|SPEED|SCAFFOLD|...]"},
            {"/bot list", "All bots and what they are doing"},
            {"/bot look ", "One bot's aim, movement and state"},
            {"/bot remove ", "Remove a bot (or all)"},
    };

    private HelpMenu() { }

    public static Command command() {
        Command c = new Command("help", "?");
        c.setDefaultExecutor((sender, context) -> {
            String raw = context.getInput() == null ? "" : context.getInput().trim();
            String arg = "";
            int space = raw.indexOf(' ');
            if (space > 0) arg = raw.substring(space + 1).trim().toLowerCase(java.util.Locale.ROOT);
            show(sender, arg.equals("2") || arg.equals("admin") || arg.equals("bots"));
        });
        return c;
    }

    public static void show(CommandSender s, boolean page2) {
        boolean admin = ManagementCommands.isOperator(s);
        s.sendMessage("\u00a76\u00a7m-----------------------------------------------------");
        if (!page2 || !admin) {
            s.sendMessage("\u00a7e\u00a7lHypixel 2020 \u00a77- click a command to use it");
            section(s, "Playing", PLAY);
            s.sendMessage("\u00a77Or use the \u00a7acompass\u00a77 / the NPCs in the lobby.");
            if (admin) {
                section(s, "Recording & games (admin)", ADMIN);
                line(s, "/help 2", "\u00a7bNext page: bots & Watchdog tools", true);
            }
        } else {
            s.sendMessage("\u00a7e\u00a7lHypixel 2020 \u00a77- bots & Watchdog (page 2)");
            section(s, "Bots & Watchdog (admin)", TOOLS);
            line(s, "/help", "\u00a7bBack to page 1", true);
        }
        s.sendMessage("\u00a76\u00a7m-----------------------------------------------------");
    }

    private static void section(CommandSender s, String title, String[][] rows) {
        s.sendMessage("\u00a76" + title + ":");
        for (String[] r : rows) line(s, r[0], "\u00a77" + r[1], !r[0].endsWith(" ") && r[0].split(" ").length <= 2);
    }

    private static void line(CommandSender s, String cmd, String desc, boolean run) {
        if (!(s instanceof Player)) {
            s.sendMessage("\u00a7e" + cmd.trim() + desc);
            return;
        }
        Component c = Component.text(" " + cmd.trim(), NamedTextColor.YELLOW)
                .append(Component.text(" - " + desc.replace("\u00a77", ""), NamedTextColor.GRAY))
                .clickEvent(ClickEvent.runCommand(cmd.trim()))
                .hoverEvent(HoverEvent.showText(Component.text((run ? "Click to run " : "Click to type ")
                        + cmd.trim(), NamedTextColor.YELLOW)));
        s.sendMessage(c);
    }
}
