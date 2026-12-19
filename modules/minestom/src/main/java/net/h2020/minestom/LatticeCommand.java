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

    private final net.minestom.server.instance.InstanceContainer lobbyInstance;
    private final net.minestom.server.coordinate.Pos lobbySpawn;

    public LatticeCommand(final MapCatalog catalog, final Games games,
                          final net.minestom.server.instance.InstanceContainer lobby,
                          final net.minestom.server.coordinate.Pos lobbySpawn) {
        super("lattice");
        this.lobbyInstance = lobby;
        this.lobbySpawn = lobbySpawn;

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
            sender.sendMessage(GameStart.byMap(games, player, map));
        }, ArgumentType.Literal("play"), ArgumentType.Word("map"));

        // /lattice upgrades - the team-upgrade menu for the Bed Wars game you are in
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(player.getInstance());
            if (!(g instanceof BedwarsGame bw)) { sender.sendMessage("Not in a Bed Wars game."); return; }
            String team = bw.teamOf(player.getUuid());
            if (team == null) { sender.sendMessage("You are not on a team."); return; }
            player.openInventory(UpgradeMenu.build(bw, team));
        }, ArgumentType.Literal("upgrades"));

        // /lattice traps - the trap menu for the Bed Wars game you are in
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(player.getInstance());
            if (!(g instanceof BedwarsGame bw)) { sender.sendMessage("Not in a Bed Wars game."); return; }
            String team = bw.teamOf(player.getUuid());
            if (team == null) { sender.sendMessage("You are not on a team."); return; }
            player.openInventory(TrapMenu.build(bw, team));
        }, ArgumentType.Literal("traps"));

        // /lattice answer <1-3> - answer the game-sense question you were served
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            int n = context.get("n");
            Object g = games.gameAt(player.getInstance());
            if (g instanceof PracticeGame pg && pg.gameSense() != null) {
                if (!pg.gameSense().answer(player, n, pg.ticks())) sender.sendMessage("No question pending.");
            } else {
                sender.sendMessage("Game sense is not running here.");
            }
        }, ArgumentType.Literal("answer"), ArgumentType.Integer("n"));

        // /lattice bot spawn - spawn a randomly named bot where you stand; /lattice bot clear removes them
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Bot b = BotRegistry.spawn(player.getInstance(), player.getPosition());
            sender.sendMessage("Spawned bot " + b.name() + " (" + BotRegistry.count() + " on the roster)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"));
        addSyntax((sender, context) -> {
            int n = BotRegistry.count();
            BotRegistry.clear();
            sender.sendMessage("Cleared " + n + " bot(s)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("clear"));

        // /lattice leave - leave the game you are in and go back to the main lobby
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Object g = games.gameAt(player.getInstance());
            if (g == null) { sender.sendMessage("You are not in a game."); return; }
            if (g instanceof BedwarsGame bw) bw.leave(player.getUuid());
            else if (g instanceof SkywarsGame sw) sw.leave(player.getUuid());
            else if (g instanceof DuelsGame dg) dg.leave(player.getUuid());
            else if (g instanceof PracticeGame pg) pg.leave(player.getUuid());
            player.setGameMode(net.minestom.server.entity.GameMode.SURVIVAL);
            player.setInstance(lobbyInstance, lobbySpawn);
            sender.sendMessage("Left the game.");
        }, ArgumentType.Literal("leave"));

        // /lattice shop - open the shop menu
        addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            player.openInventory(ShopMenu.home());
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
