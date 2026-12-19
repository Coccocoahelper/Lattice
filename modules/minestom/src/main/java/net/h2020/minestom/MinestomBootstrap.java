package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Path;

/**
 * Entry point for the Minestom server.
 *
 * <p>This is the start of the port: a server that boots on Minestom, reads the existing {@code maps/**&#47;map.yml}
 * metadata, puts a joining player on a platform and answers {@code /lattice} queries about what it loaded. It
 * intentionally does none of the game yet - the point of the first milestone is a process that runs, not a
 * reimplementation that does not.
 *
 * <p>Run it with {@code ./gradlew :minestom:runServer}. Memory is pinned low in the run task on purpose: this is
 * meant to run beside other processes rather than take the machine.
 */
public final class MinestomBootstrap {

    private static final int DEFAULT_PORT = 25565;
    private static final double[] DEFAULT_SPAWN = {0.5, 64, 0.5, 0};

    public static void main(String[] args) {
        MinecraftServer server = MinecraftServer.init();

        Path mapsDir = Path.of(System.getProperty("lattice.maps", "maps"));
        MapCatalog catalog = new MapCatalog(mapsDir);
        System.out.println("[lattice] maps loaded: " + catalog.size() + " from " + mapsDir.toAbsolutePath());

        InstanceContainer lobby = MinecraftServer.getInstanceManager().createInstanceContainer();
        // a small floor so a joining player has something under them; the real hub world arrives with the world
        // loader (Anvil -> Minestom), which is the next milestone
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++)
                lobby.setBlock(x, 63, z, Block.STONE);

        double[] sp = spawnPoint();
        Pos spawn = new Pos(sp[0], sp[1], sp[2], (float) sp[3], 0f);

        GlobalEventHandler events = MinecraftServer.getGlobalEventHandler();
        events.addListener(AsyncPlayerConfigurationEvent.class, event -> event.setSpawningInstance(lobby));
        events.addListener(PlayerSpawnEvent.class, event -> {
            if (!event.isFirstSpawn()) return;
            event.getPlayer().teleport(spawn);
            event.getPlayer().sendMessage(Component.text(
                    "Lattice (Minestom port). " + catalog.size() + " maps loaded. Try /lattice maps bedwars"));
        });

        Games games = new Games(java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        MinecraftServer.getCommandManager().register(new LatticeCommand(catalog, games));

        // death: with a bed you respawn on your team spawn, without one you are out
        events.addListener(net.minestom.server.event.player.PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof BedwarsGame bw) bw.playerDied(event.getPlayer().getUuid());
            else if (game instanceof SkywarsGame sw) sw.playerDied(event.getPlayer().getUuid());
            else if (game instanceof DuelsGame dg) dg.playerDied(event.getPlayer().getUuid());
        });
        events.addListener(net.minestom.server.event.player.PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            net.minestom.server.entity.Player p = event.getPlayer();

            if (any instanceof BedwarsGame game) {
                String team = game.teamOf(p.getUuid());
                if (team == null) return;
                if (game.isOut(p.getUuid())) p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
                else event.setRespawnPosition(game.teamSpawn(team));
            } else if (any instanceof SkywarsGame sw) {
                // alive -> back on their island; out -> spectator
                if (sw.alive().contains(p.getUuid()) && sw.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(sw.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            } else if (any instanceof DuelsGame dg) {
                if (dg.state() != DuelsGame.State.ENDING && dg.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(dg.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            }
        });

        // the shop menu: a click buys the item at that slot, and the slot is put back (the event is not cancellable)
        events.addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (event.getInventory() != ShopMenu.inventory()) return;
            int slot = event.getSlot();
            ShopMenu.restore(slot);
            ShopItem item = ShopMenu.itemAt(slot);
            if (item == null) return;
            boolean ok = Shop.buy(event.getPlayer().getInventory(), item);
            event.getPlayer().sendMessage(Component.text(ok
                    ? "Bought " + ShopMenu.pretty(item)
                    : "Not enough " + item.currency.name().toLowerCase() + " for " + ShopMenu.pretty(item)));
        });

        // breaking a team's bed takes that team's bed out of the game; the game decides whether that eliminates them
        events.addListener(net.minestom.server.event.player.PlayerBlockBreakEvent.class, event -> {
            BedwarsGame game = games.byInstance(event.getPlayer().getInstance());
            if (game == null) return;
            net.minestom.server.coordinate.BlockVec pos = event.getBlockPosition();
            String team = game.bedOwnerAt(pos.blockX(), pos.blockY(), pos.blockZ());
            if (team != null && game.breakBed(team) != null) {
                event.getPlayer().sendMessage(Component.text(team + "'s bed was destroyed."));
            }
        });

        int port = port();
        server.start("0.0.0.0", port);
        System.out.println("[lattice] Minestom server listening on " + port);

        // headless check of the ported loop: tick a game a fixed number of times and print what the forges made
        SelfTest.run(catalog);
    }

    /** Port from -Dlattice.port, or 25565. */
    private static int port() {
        try { return Integer.parseInt(System.getProperty("lattice.port", String.valueOf(DEFAULT_PORT))); }
        catch (NumberFormatException e) { return DEFAULT_PORT; }
    }

    /** Spawn from -Dlattice.spawn="x,y,z,yaw", or the default. */
    private static double[] spawnPoint() {
        String raw = System.getProperty("lattice.spawn");
        if (raw == null || raw.isBlank()) return DEFAULT_SPAWN;
        String[] parts = raw.split(",");
        double[] out = DEFAULT_SPAWN.clone();
        for (int i = 0; i < Math.min(parts.length, 4); i++) {
            try { out[i] = Double.parseDouble(parts[i].trim()); } catch (NumberFormatException ignored) { }
        }
        return out;
    }
}
