package net.h2020.minestom;

import net.minestom.server.MinecraftServer;

/**
 * Headless check of the ported game loop: build an arena for a map, tick it a known number of times and report what
 * the forges produced.
 *
 * <p>Needed because a forge is measured in ticks, not seconds: wall-clock sleeps are useless on a loaded host (a
 * tick was 800 ticks behind during one earlier measurement), while ticking the loop directly is exact. Run with
 * {@code -Dlattice.selftest=<map> -Dlattice.selftest.ticks=<n>}.
 */
public final class SelfTest {

    public static void run(MapCatalog catalog) {
        String mapName = System.getProperty("lattice.selftest");
        if (mapName == null || mapName.isBlank()) return;
        int ticks = Integer.parseInt(System.getProperty("lattice.selftest.ticks", "800"));

        MapInfo map = catalog.resolve(mapName);
        if (map == null) { System.out.println("[selftest] no map " + mapName); return; }

        Arena arena = new Arena(map, MinecraftServer.getInstanceManager().createInstanceContainer());
        BedwarsGame game = new BedwarsGame(arena);
        for (int i = 0; i < ticks; i++) game.tick();

        System.out.println("[selftest] map=" + map.family() + "/" + map.name()
                + " category=" + (game.speed() == null ? "default" : game.speed().label())
                + " ticks=" + ticks + " teams=" + arena.teamSpawns().size()
                + " forges=" + game.forges().size());
        int total = 0;
        for (TeamForge f : game.forges()) total += f.ironProduced();
        System.out.println("[selftest] report: " + game.report());
        System.out.println("[selftest] ingots in " + ticks + " ticks = " + total
                + (arena.teamSpawns().isEmpty() ? "" : " over " + arena.teamSpawns().size() + " team(s)"));

        // and once more on the real server clock: start the task and let the server tick it for a second
        int before = game.ticks();
        game.start();
        try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
        System.out.println("[selftest] scheduler ticked " + (game.ticks() - before)
                + " times in one second (server clock)");
        System.exit(0);
    }
}
