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
 * How many bots a server has, with 1.8 clients that queue like players and the Via listener on:
 * {@code -Dlattice.filltest=players} fills, joins and leaves in the modes of {@code -Dlattice.filltest.modes},
 * {@code several} has three games at once, {@code pace} starts games at the default speed with a config of an earlier
 * version. Prints one line per check.
 */
final class BotFillTest {

    private static int failures;

    private BotFillTest() { }

    static boolean run(MapCatalog catalog) {
        String amount = System.getProperty("lattice.filltest");
        if (amount == null || amount.isBlank()) return false;
        try {
            Path cfg = Files.createTempFile("filltest", ".yml");
            boolean pace = amount.equals("pace");
            Files.writeString(cfg, "core:\n" + (pace ? "  lobby-bots: 3\n  bot-fill:\n    amount: minimum\nbedwars:\n  min-players: 2\n"
                    : "  bot-fill:\n    speed: 12\nbedwars:\n  countdown: 8\n"));
            System.setProperty("lattice.config", cfg.toString());
            LatticeConfig.reload();
            Files.deleteIfExists(cfg);
            if (pace) pace(catalog); else if (amount.equals("several")) several(catalog); else players(catalog);
        } catch (Throwable t) {
            failures++;
            t.printStackTrace(System.out);
        }
        System.out.println("[filltest] " + (failures == 0 ? "PASSED" : "FAILED: " + failures + " checks"));
        return true;
    }

    private static void players(MapCatalog catalog) throws Exception {
        Thread.sleep(4000);
        check(BotRegistry.count() == 0, "no bots at all while nobody plays: " + BotRegistry.count());
        try (LegacyTestClient one = new LegacyTestClient("FillOne"); LegacyTestClient two = new LegacyTestClient("FillTwo")) {
            Player a = player("FillOne"), b = player("FillTwo");
            for (String id : System.getProperty("lattice.filltest.modes", "solo_normal,teams_normal,duels_classic,bedwars_eight_one,bedwars_four_four").split(",")) {
                LatticeGame g = queue(catalog, a, id);
                int seats = g.maxPlayers();
                int[] most = new int[1];
                Thread watch = Thread.ofVirtual().start(() -> {
                    while (!g.gameState().equals("ENDING")) { most[0] = Math.max(most[0], g.gamePlayerCount()); sleep(10); }
                });
                await(() -> g.gamePlayerCount() >= seats, 15);
                check(full(g, 1), id + ": one player and " + BotRegistry.count() + " bots on " + seats + " seats");
                LatticeGame same = queue(catalog, b, id);
                await(() -> full(g, 2), 5);
                check(same == g && full(g, 2), id + ": a second player takes a bot's seat, " + BotRegistry.count() + " bots, "
                        + g.gamePlayerCount() + "/" + seats + ", " + g.gameState());
                leave(g, b);
                await(() -> full(g, 1), 5);
                check(full(g, 1) && !g.gameState().equals("PLAYING"), id + ": a bot takes the seat again when that player leaves, "
                        + BotRegistry.count() + " bots, " + g.gameState());
                await(() -> g.gameState().equals("PLAYING"), 40);
                check(g.gameState().equals("PLAYING") && g.gamePlayerCount() == seats, id + ": starts full, " + g.gamePlayerCount() + "/" + seats + ", " + g.gameState());
                Thread.sleep(3000);
                check(!g.gameState().equals("WAITING") && most[0] == seats, id + ": never more than " + seats + " in it: " + most[0]);
                onTick(() -> { g.shutdown(); return null; });
                long over = System.currentTimeMillis();
                await(() -> BotRegistry.count() == 0, 25);
                check(BotRegistry.count() == 0, id + ": every bot is gone " + (System.currentTimeMillis() - over) / 100 / 10.0 + " s after the game: " + BotRegistry.count());
                watch.join();

                if (id.startsWith("duels")) continue; // three seconds are too short to look at
                LatticeGame w = queue(catalog, a, id);
                await(() -> BotRegistry.count() > 1, 10);
                queue(catalog, b, id);
                leave(w, a);
                await(() -> full(w, 1), 10);
                check(full(w, 1), id + ": the first leaves, the second stays and the game is full: " + BotRegistry.count() + " bots");
                leave(w, b);
                await(() -> BotRegistry.count() == 0, 3);
                Thread.sleep(1500);
                check(BotRegistry.count() == 0 && w.gamePlayerCount() == 0, id + ": the bots leave with the last player: " + BotRegistry.count());
                onTick(() -> { w.shutdown(); return null; });
            }
        }
    }

    /** Three games at once, and as many bots as they have free seats. */
    private static void several(MapCatalog catalog) throws Exception {
        try (LegacyTestClient one = new LegacyTestClient("FillOne"); LegacyTestClient two = new LegacyTestClient("FillTwo");
             LegacyTestClient three = new LegacyTestClient("FillThree"); LegacyTestClient four = new LegacyTestClient("FillFour")) {
            Player a = player("FillOne"), b = player("FillTwo"), c = player("FillThree"), d = player("FillFour");
            LatticeGame x = queue(catalog, a, "bedwars_eight_one"), y = queue(catalog, b, "solo_normal"), z = queue(catalog, c, "bedwars_four_four");
            int seats = x.maxPlayers() + y.maxPlayers() + z.maxPlayers();
            await(() -> BotRegistry.count() == seats - 3, 8);
            check(BotRegistry.count() == seats - 3, "three games with " + seats + " seats and 3 players: " + BotRegistry.count() + " bots");
            check(queue(catalog, d, "bedwars_four_four") == z, "a fourth player comes into the full game of that mode");
            await(() -> BotRegistry.count() == seats - 4, 5);
            check(BotRegistry.count() == seats - 4, "4 players: " + BotRegistry.count() + " bots");
            leave(x, a);
            await(() -> BotRegistry.count() == seats - 4 - (x.maxPlayers() - 1), 5);
            check(BotRegistry.count() == seats - 4 - (x.maxPlayers() - 1), "one game is left by its player, its bots go: " + BotRegistry.count());
            await(() -> y.gameState().equals("PLAYING") && z.gameState().equals("PLAYING"), 40);
            check(y.gamePlayerCount() == y.maxPlayers() && z.gamePlayerCount() == z.maxPlayers(), "both others start full: "
                    + y.gamePlayerCount() + "/" + y.maxPlayers() + ", " + z.gamePlayerCount() + "/" + z.maxPlayers());
            for (LatticeGame g : new LatticeGame[]{x, y, z}) onTick(() -> { g.shutdown(); return null; });
            await(() -> BotRegistry.count() == 0, 25);
            check(BotRegistry.count() == 0, "no bot is left: " + BotRegistry.count());

            // a map picked in the menu keeps the mode and is filled like any other
            for (String id : new String[]{"bedwars_four_four", "teams_normal"}) {
                GameModes.Mode mode = GameModes.byId(id);
                onTick(() -> GameStart.byMap(Games.current(), a, catalog.arenas(mode).getFirst(), mode));
                await(() -> Games.current().gameAt(a.getInstance()) != null, 10);
                LatticeGame g = (LatticeGame) Games.current().gameAt(a.getInstance());
                await(() -> full(g, 1), 10);
                check(id.equals(g.gameModeId()) && full(g, 1) && !g.gameState().equals("PLAYING"), "a picked map: " + g.gameModeId()
                        + " on " + g.gameMap() + ", " + g.gamePlayerCount() + "/" + g.maxPlayers() + ", " + g.gameState());
                onTick(() -> { g.shutdown(); return null; });
                await(() -> BotRegistry.count() == 0, 25);
            }
        }
    }

    /**
     * The default speed, a countdown that begins with two players, and {@code amount: minimum} in the config, which means
     * nothing any more. A player leaves in the last seconds. Also {@code lobby-bots}, which is an own setting.
     */
    private static void pace(MapCatalog catalog) throws Exception {
        await(() -> LobbyBots.countIn(Lobby.instance()) == 3 && BotRegistry.count() >= 9, 15);
        check(LobbyBots.countIn(Lobby.instance()) == 3, "lobby-bots: 3 puts 3 in the main lobby");
        LatticeConfig.get().lobbyBots = 0;
        LobbyBots.reloadTarget();
        await(() -> BotRegistry.count() == 0, 5);
        check(BotRegistry.count() == 0, "lobby-bots: 0 sends them away while the server runs");
        try (LegacyTestClient one = new LegacyTestClient("FillOne"); LegacyTestClient two = new LegacyTestClient("FillTwo")) {
            Player a = player("FillOne"), b = player("FillTwo");
            for (String id : new String[]{"bedwars_eight_one", "solo_normal", "bedwars_four_four"}) {
                LatticeGame g = queue(catalog, a, id);
                long since = System.currentTimeMillis();
                StringBuilder seen = new StringBuilder();
                int seats = g.maxPlayers(), last = 0;
                boolean came = false, left = false;
                while (!g.gameState().equals("PLAYING") && System.currentTimeMillis() - since < 90_000) {
                    int n = g.gamePlayerCount();
                    if (n != last) seen.append(' ').append(last = n).append('@').append((System.currentTimeMillis() - since) / 1000);
                    int in = g.startsIn();
                    if (!came && in >= 0 && in < 140) { came = true; queue(catalog, b, id); }
                    if (came && !left && in >= 0 && in <= 22) { left = true; leave(g, b); }
                    Thread.sleep(20);
                }
                check(g.gamePlayerCount() == seats, id + ": starts with " + g.gamePlayerCount() + "/" + seats + " after "
                        + (System.currentTimeMillis() - since) / 1000 + " s, a player left " + (left ? "in the last second" : "not at all") + ", players@second:" + seen);
                onTick(() -> { g.shutdown(); return null; });
                await(() -> BotRegistry.count() == 0, 25);
            }
        }
    }

    /** Every seat is taken, by this many real players and otherwise by all the bots there are. */
    private static boolean full(LatticeGame g, int real) {
        return g.gamePlayerCount() == g.maxPlayers() && BotRegistry.count() == g.maxPlayers() - real;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); }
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
