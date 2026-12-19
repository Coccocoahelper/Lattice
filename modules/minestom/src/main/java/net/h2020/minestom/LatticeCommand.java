package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;

import java.util.List;

/**
 * {@code /lattice} - the server command on the Minestom side.
 *
 * <p>Reports what the port currently knows (the maps read off disk, the forge rule each resolves to) and can start a
 * game: {@code /lattice play <map>} builds an arena from that map's metadata and puts the caller on a team spawn
 * while its forges run.
 */
public final class LatticeCommand extends Command {

    public LatticeCommand(final MapCatalog catalog, final Games games) {
        super("lattice");

        setDefaultExecutor((sender, context) -> sender.sendMessage(
                "Lattice (Minestom). " + catalog.size() + " maps loaded, " + games.size() + " game(s) running. "
                        + "Try /lattice maps <family>, /lattice genspeed <family>, /lattice play <map>."));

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

            switch (map.family().toUpperCase(java.util.Locale.ROOT)) {
                case "BEDWARS" -> {
                    BedwarsGame g = games.playBedwars(map);
                    String team = g.join(player);
                    if (g.state() == BedwarsGame.State.WAITING) g.forceStart();   // a lone caller has nobody to wait for
                    BedwarsScoreboard board = new BedwarsScoreboard(g);
                    board.show(player);
                    g.onSecond(board::update);
                    sender.sendMessage("Playing " + map.family() + "/" + map.name() + " (" +
                            (g.speed() == null ? "default" : g.speed().label()) + ") as " + team
                            + ". " + g.forges().size() + " forge(s) running.");
                }
                case "SKYWARS" -> {
                    SkywarsGame g = games.playSkywars(map);
                    int i = g.join(player.getUuid());
                    if (i < 0) { sender.sendMessage(map.name() + " has no free island spawn."); return; }
                    player.setInstance(g.arena().instance(), g.spawnFor(player.getUuid()));
                    g.forceStart();
                    sender.sendMessage("Playing " + map.family() + "/" + map.name() + " on island " + i + ".");
                }
                case "DUELS" -> {
                    DuelsGame g = games.playDuels(map);
                    int slot = g.join(player.getUuid());
                    if (slot < 0) { sender.sendMessage(map.name() + " is full."); return; }
                    player.setInstance(g.arena().instance(), g.spawnFor(player.getUuid()));
                    sender.sendMessage("Playing " + map.family() + "/" + map.name() + " in slot " + slot + ".");
                }
                default -> sender.sendMessage("No game for family " + map.family() + ".");
            }
        }, ArgumentType.Literal("play"), ArgumentType.Word("map"));

        // /lattice shop - open the shop menu
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            player.openInventory(ShopMenu.inventory());
        }, ArgumentType.Literal("shop"));

        // /lattice modes - the queue modes the port knows (BedWars and SkyWars; Duels modes are not ported yet)
        addSyntax((sender, context) -> {
            StringBuilder sb = new StringBuilder("Modes: " + GameModes.all().size());
            for (GameModes.Mode m : GameModes.all())
                sb.append("  ").append(m.family().toLowerCase(java.util.Locale.ROOT)).append("/").append(m.id())
                  .append("(").append(m.teamSize()).append("x").append(m.teams()).append(")");
            sender.sendMessage(sb.toString());
        }, ArgumentType.Literal("modes"));

        // /lattice games - what is running and how much iron each forge has produced
        addSyntax((sender, context) -> {
            if (games.size() == 0) { sender.sendMessage("No games running."); return; }
            for (Object g : games.all()) {
                if (g instanceof BedwarsGame bw) sender.sendMessage(bw.report());
                else if (g instanceof SkywarsGame sw) sender.sendMessage(sw.report());
                else if (g instanceof DuelsGame dg) sender.sendMessage(dg.report());
            }
        }, ArgumentType.Literal("games"));
    }
}
