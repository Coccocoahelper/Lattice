package net.h2020.minestom;

import net.h2020.minestom.via.LegacyTestClient;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * How many bots a server uses, with two 1.8 clients that queue like players: {@code -Dlattice.filltest=minimum|full}
 * and the Via listener on. Prints one line per check.
 */
final class BotFillTest {

    private static int failures;

    private BotFillTest() { }

    static boolean run(MapCatalog catalog) {
        String amount = System.getProperty("lattice.filltest");
        if (amount == null || amount.isBlank()) return false;
        try {
            Path cfg = Files.createTempFile("filltest", ".yml");
            boolean full = amount.equals("full");
            // the defaults, with quicker queues; "full" also switches the lobby bots on
            Files.writeString(cfg, "core:\n" + (full ? "  lobby-bots: 3\n" : "")
                    + "  bot-fill:\n    speed: 12\n" + (full ? "    amount: full\n" : "")
                    + "bedwars:\n  countdown: 6\n");
            System.setProperty("lattice.config", cfg.toString());
            LatticeConfig.reload();
            Files.deleteIfExists(cfg);
            if (full) everySeat(catalog); else minimum(catalog);
        } catch (Throwable t) {
            failures++;
            t.printStackTrace(System.out);
        }
        System.out.println("[filltest] " + (failures == 0 ? "PASSED" : "FAILED: " + failures + " checks"));
        return true;
    }

    private static void minimum(MapCatalog catalog) throws Exception {
        Thread.sleep(4000);
        check(BotRegistry.count() == 0, "no bots at all while nobody plays: " + BotRegistry.count());
        try (LegacyTestClient one = new LegacyTestClient("FillOne"); LegacyTestClient two = new LegacyTestClient("FillTwo")) {
            Player a = player("FillOne"), b = player("FillTwo");
            for (String id : System.getProperty("lattice.filltest.modes", "solo_normal,teams_normal,duels_classic,bedwars_eight_one,bedwars_four_four").split(",")) {
                LatticeGame g = queue(catalog, a, id);
                int min = g.minPlayers();
                await(() -> g.gamePlayerCount() >= min, 15);
                Thread.sleep(1500);
                check(g.gamePlayerCount() == min && BotRegistry.count() == min - 1,
                        id + ": one player and " + BotRegistry.count() + " bots, starts at " + min + ", seats " + g.maxPlayers());
                if (!id.startsWith("duels") && !g.gameState().equals("PLAYING")) {
                    LatticeGame same = queue(catalog, b, id);
                    await(() -> BotRegistry.count() == Math.max(0, min - 2), 5);
                    check(same == g && g.gamePlayerCount() == Math.max(2, min) && BotRegistry.count() == Math.max(0, min - 2),
                            id + ": a second player takes a bot's place, " + BotRegistry.count() + " bots left");
                    leave(g, b);
                    await(() -> g.gamePlayerCount() >= min, 15);
                    check(g.gamePlayerCount() == min, id + ": it fills up again after that player left");
                }
                await(() -> g.gameState().equals("PLAYING"), 40);
                Thread.sleep(3000);
                check(g.gameState().equals("PLAYING"), id + ": starts and is still running after 3 s (" + g.gameState() + ")");
                onTick(() -> { g.shutdown(); return null; });
                await(() -> BotRegistry.count() == 0, 25);
                check(BotRegistry.count() == 0, id + ": every bot is gone after the game: " + BotRegistry.count());
            }
            LatticeGame g = queue(catalog, a, "bedwars_eight_one");
            await(() -> BotRegistry.count() > 0, 10);
            leave(g, a);
            await(() -> BotRegistry.count() == 0, 5);
            check(BotRegistry.count() == 0, "the bots leave a waiting game with its last player: " + BotRegistry.count());
        }
    }

    private static void everySeat(MapCatalog catalog) throws Exception {
        await(() -> LobbyBots.countIn(Lobby.instance()) == 3 && BotRegistry.count() >= 9, 15);
        check(LobbyBots.countIn(Lobby.instance()) == 3, "lobby-bots: 3 puts 3 in the main lobby");
        try (LegacyTestClient one = new LegacyTestClient("FillOne")) {
            LatticeGame g = queue(catalog, player("FillOne"), "bedwars_eight_one");
            await(() -> g.gamePlayerCount() >= g.maxPlayers(), 20);
            check(g.gamePlayerCount() == g.maxPlayers(), "amount: full takes every seat, " + g.gamePlayerCount() + "/" + g.maxPlayers());
        }
        LatticeConfig.get().lobbyBots = 0;
        LobbyBots.reloadTarget();
        await(() -> LobbyBots.countIn(Lobby.instance()) == 0, 5);
        check(LobbyBots.countIn(Lobby.instance()) == 0, "lobby-bots: 0 sends them away while the server runs");
    }

    private static LatticeGame queue(MapCatalog catalog, Player p, String mode) {
        String said = onTick(() -> GameStart.byMode(Games.current(), catalog, p, GameModes.byId(mode)));
        LatticeGame[] g = new LatticeGame[1];
        await(() -> (g[0] = p.getInstance() == null ? null : (LatticeGame) Games.current().gameAt(p.getInstance())) != null, 10);
        if (g[0] == null) throw new IllegalStateException(mode + ": " + said);
        return g[0];
    }

    private static void leave(LatticeGame g, Player p) {
        onTick(() -> { g.leave(p.getUuid()); Lobby.send(p, Lobby.MAIN); return null; });
    }

    private static Player player(String name) {
        await(() -> MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name) != null, 10);
        return MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name);
    }

    private static <T> T onTick(Supplier<T> body) {
        CompletableFuture<T> out = new CompletableFuture<>();
        MinecraftServer.getSchedulerManager().scheduleNextTick(() -> {
            try { out.complete(body.get()); } catch (Throwable t) { out.completeExceptionally(t); }
        });
        return out.join();
    }

    private static void await(BooleanSupplier done, int seconds) {
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (!done.getAsBoolean() && System.currentTimeMillis() < until) {
            try { Thread.sleep(50); } catch (InterruptedException e) { return; }
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        System.out.println("[filltest] " + (ok ? "ok      " : "NOT OK  ") + what);
    }
}
