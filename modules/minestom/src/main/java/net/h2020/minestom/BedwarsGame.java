package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A Bed Wars game on Minestom: an {@link Arena} plus one {@link TeamForge} per team, ticking together.
 *
 * <p>This is the first piece of the game loop that runs. What it does today: build the arena from map.yml, put a
 * forge on every team's generator point, and tick them at the map's authored speed. What it does not do yet: the
 * countdown, the shop, bed destruction, win detection. Those are the next steps and none of them change the shape
 * of this class - they add phases around the same tick.
 */
public final class BedwarsGame {

    private final Arena arena;
    private final GeneratorSpeed speed;
    private final List<TeamForge> forges = new ArrayList<TeamForge>();
    private Task task;
    private int ticks;

    public BedwarsGame(Arena arena) {
        this.arena = arena;
        this.speed = GeneratorSpeed.parse(arena.map().generatorSpeed());
        buildForges();
    }

    /** One forge per team that declares a generator, or just behind its spawn when it does not. */
    private void buildForges() {
        Set<String> teams = new LinkedHashSet<String>();
        for (String key : arena.map().points().keySet()) {
            if (key.startsWith("team.") && key.contains(".")) teams.add(key.split("\\.")[1]);
        }
        for (String team : teams) {
            double[] g = arena.map().point("team." + team + ".generator");
            if (g == null) {
                double[] spawn = arena.map().point("team." + team + ".spawn");
                if (spawn == null) continue;
                g = new double[]{spawn[0] + 3, spawn[1], spawn[2] + 3, 0};
            }
            forges.add(new TeamForge(arena.instance(), team,
                    new Pos(g[0], g[1], g[2]), speed, false));
        }
    }

    public Arena arena() { return arena; }
    public GeneratorSpeed speed() { return speed; }
    public List<TeamForge> forges() { return forges; }
    public int ticks() { return ticks; }

    /** Begin ticking; safe to call once. */
    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager()
                .buildTask(this::tick)
                .repeat(TaskSchedule.tick(1))
                .schedule();
    }

    /** One server tick: advance every forge. */
    public void tick() {
        ticks++;
        for (TeamForge f : forges) f.tick();
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }

    /** A single line for /lattice games and the log. */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(arena.map().name()).append(" [").append(speed == null ? "default" : speed.label())
          .append("] ticks=").append(ticks).append(" forges=").append(forges.size());
        for (TeamForge f : forges) sb.append("  ").append(f.team()).append("=").append(f.ironProduced());
        return sb.toString();
    }
}
