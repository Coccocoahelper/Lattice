package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.TaskSchedule;

/** +15 Bed Wars XP per minute while playing a running Bed Wars game (main's PlaytimeAwarder). */
public final class PlaytimeAwarder {

    private static boolean started;

    private PlaytimeAwarder() { }

    public static synchronized void start(Games games) {
        if (started) return;
        started = true;
        MinecraftServer.getSchedulerManager().buildTask(() -> award(games))
                .delay(TaskSchedule.tick(1200)).repeat(TaskSchedule.tick(1200)).schedule();
    }

    /** One minute tick; also callable directly from the selftest. */
    public static int award(Games games) {
        if (games == null) return 0;
        int paid = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
            if (Lobby.isBot(p)) continue;
            Object raw = p.getInstance() == null ? null : games.gameAt(p.getInstance());
            if (!(raw instanceof LatticeGame lg)) continue;
            if (!"PLAYING".equalsIgnoreCase(lg.gameState()) || !"BEDWARS".equalsIgnoreCase(lg.family())) continue;
            Profiles.Profile pr = Profiles.get(p);
            pr.addBedwarsExp(15);
            paid++;
        }
        if (paid > 0) Profiles.save();
        return paid;
    }
}
