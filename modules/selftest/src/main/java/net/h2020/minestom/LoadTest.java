package net.h2020.minestom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Many full bot games in one server at once: {@code -Dlattice.loadtest=8 -Dlattice.loadtest.seconds=180
 * -Dlattice.manualticks=true}. Bed Wars and SkyWars in turn on different maps; prints how long the ticks took (50 ms is
 * a full server), the heap after a collection and how many games ended. A game that ends is followed by a new one.
 */
final class LoadTest {

    private LoadTest() { }

    static boolean run(MapCatalog catalog) {
        int count = Integer.getInteger("lattice.loadtest", 0);
        if (count <= 0) return false;
        int limit = Integer.getInteger("lattice.loadtest.seconds", 180) * 20;
        List<MapInfo> bed = maps(catalog, "BEDWARS"), sky = maps(catalog, "SKYWARS");
        List<LatticeGame> games = new ArrayList<>();
        List<List<Bot>> bots = new ArrayList<>();
        int made = 0, ended = 0, most = 0;
        long[] took = new long[limit];
        int measured = 0;
        for (int t = 0; t < limit; t++) {
            // one new game every two seconds until all are there
            if (t % 40 == 0 && games.size() < count) {
                boolean b = made % 2 == 0;
                List<MapInfo> from = b ? bed : sky;
                LatticeGame g = (LatticeGame) GameStart.create(Games.current(), from.get(made / 2 % from.size()),
                        GameModes.byId(b ? "bedwars_eight_one" : "solo_normal"));
                games.add(g);
                bots.add(BotQueueFiller.fillNow(g, g.maxPlayers()));
                g.forceStart();
                made++;
            }
            long gc = collecting(), from = System.nanoTime();
            BotGameTrace.step();
            long ns = System.nanoTime() - from;
            if (ns > 50_000_000L && games.size() == count)
                System.out.println("[load] slow tick " + t + ": " + ns / 1_000_000 + " ms, of it the garbage collector " + (collecting() - gc) + " ms");
            if (games.size() == count) took[measured++] = ns;
            most = Math.max(most, BotRegistry.all().size());
            for (int i = games.size() - 1; i >= 0 && t % 20 == 0; i--) {
                if (!games.get(i).gameState().equals("ENDING")) continue;
                ended++;
                for (Bot b : bots.remove(i)) BotRegistry.remove(b);
                if (games.remove(i) instanceof SkywarsGame sw) sw.stop();
            }
        }
        long[] all = Arrays.copyOf(took, measured);
        Arrays.sort(all);
        long sum = 0;
        int late = 0;
        for (long ns : all) { sum += ns; if (ns > 50_000_000L) late++; }
        System.gc();
        Runtime rt = Runtime.getRuntime();
        System.out.printf(java.util.Locale.ROOT, "[load] %d games, up to %d bots, %d ticks | mean %.1f ms | half under %.1f | 99%% under %.1f | longest %.1f | over 50 ms: %d (%.2f%%) | heap %d MB | %d games ended, %d started%n",
                count, most, measured, sum / 1e6 / Math.max(1, measured), at(all, 0.5), at(all, 0.99), at(all, 1), late,
                100.0 * late / Math.max(1, measured), (rt.totalMemory() - rt.freeMemory()) >> 20, ended, made);
        return true;
    }

    private static long collecting() {
        long ms = 0;
        for (var b : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) ms += b.getCollectionTime();
        return ms;
    }

    private static double at(long[] sorted, double share) {
        return sorted.length == 0 ? 0 : sorted[(int) Math.min(sorted.length - 1, sorted.length * share)] / 1e6;
    }

    private static List<MapInfo> maps(MapCatalog catalog, String family) {
        List<MapInfo> out = new ArrayList<>();
        for (MapInfo m : catalog.all()) if (m.family().equals(family)) out.add(m);
        java.util.Collections.shuffle(out, new java.util.Random(Long.getLong("lattice.loadtest.seed", 1)));
        return out;
    }
}
