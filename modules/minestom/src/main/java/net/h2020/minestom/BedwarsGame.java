package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A Bed Wars game on Minestom: an {@link Arena}, one {@link TeamForge} per team, and the phases around them.
 *
 * <p>What runs today: the phases (waiting → countdown → playing), balanced team assignment, and the forge tick.
 * What is still missing: the shop, bed destruction, respawn and win detection. Those slot into {@link #tick()}
 * without changing this shape.
 */
public final class BedwarsGame {

    public enum State { WAITING, COUNTDOWN, PLAYING, ENDING }

    /** Players needed before the countdown starts on its own. */
    public static final int MIN_PLAYERS = 2;
    /** Countdown length, in ticks. */
    public static final int COUNTDOWN_TICKS = 15 * 20;

    private final Arena arena;
    private final GeneratorSpeed speed;
    private final List<TeamForge> forges = new ArrayList<TeamForge>();
    /** Team name -> the players on it. Insertion ordered so the map's own team order is kept. */
    private final Map<String, List<UUID>> teams = new LinkedHashMap<String, List<UUID>>();

    private State state = State.WAITING;
    private int countdown;
    private Task task;
    private int ticks;

    public BedwarsGame(Arena arena) {
        this.arena = arena;
        this.speed = GeneratorSpeed.parse(arena.map().generatorSpeed());
        buildTeamsAndForges();
    }

    /** One team per colour the map declares, and one forge per team. */
    private void buildTeamsAndForges() {
        Set<String> colours = new LinkedHashSet<String>();
        for (String key : arena.map().points().keySet()) {
            if (key.startsWith("team.") && key.indexOf('.') > 0) colours.add(key.split("\\.")[1]);
        }
        for (String team : colours) {
            teams.put(team, new ArrayList<UUID>());
            double[] g = arena.map().point("team." + team + ".generator");
            if (g == null) {
                double[] spawn = arena.map().point("team." + team + ".spawn");
                if (spawn == null) continue;
                g = new double[]{spawn[0] + 3, spawn[1], spawn[2] + 3, 0};
            }
            forges.add(new TeamForge(arena.instance(), team, new Pos(g[0], g[1], g[2]), speed, false));
        }
    }

    public Arena arena() { return arena; }
    public GeneratorSpeed speed() { return speed; }
    public List<TeamForge> forges() { return forges; }
    public Map<String, List<UUID>> teams() { return teams; }
    public State state() { return state; }
    public int countdown() { return countdown; }
    public int ticks() { return ticks; }

    /** The team with the fewest players, first in map order on a tie. */
    public String nextTeam() {
        String best = null;
        int fewest = Integer.MAX_VALUE;
        for (Map.Entry<String, List<UUID>> e : teams.entrySet()) {
            if (e.getKey().equals("spectator")) continue;
            int n = e.getValue().size();
            if (n < fewest) { fewest = n; best = e.getKey(); }
        }
        return best;
    }

    /** Put a player on the emptiest team. Returns the team, or null when there is no team to join. */
    public String join(UUID player) {
        String team = nextTeam();
        if (team == null) return null;
        teams.get(team).add(player);
        if (state == State.WAITING && totalPlayers() >= MIN_PLAYERS) beginCountdown();
        return team;
    }

    /** Put a player on a team and stand them on its spawn, facing the map's authored yaw. */
    public String join(Player player) {
        String team = join(player.getUuid());
        if (team == null) return null;
        Pos spawn = teamSpawn(team);
        if (spawn != null) player.setInstance(arena.instance(), spawn);
        return team;
    }

    /** The map's spawn for a team, or the arena default. */
    public Pos teamSpawn(String team) {
        double[] p = arena.map().point("team." + team + ".spawn");
        if (p == null) return arena.defaultSpawn();
        return new Pos(p[0], p[1], p[2], (float) p[3], 0f);
    }

    public void leave(UUID player) {
        for (List<UUID> list : teams.values()) list.remove(player);
    }

    public int totalPlayers() {
        int n = 0;
        for (List<UUID> list : teams.values()) n += list.size();
        return n;
    }

    private void beginCountdown() {
        state = State.COUNTDOWN;
        countdown = COUNTDOWN_TICKS;
    }

    /** Skip the countdown (used by /lattice start and by the headless test). */
    public void forceStart() {
        state = State.PLAYING;
        countdown = 0;
    }

    public void start() {
        if (task != null) return;
        task = MinecraftServer.getSchedulerManager()
                .buildTask(this::tick)
                .repeat(TaskSchedule.tick(1))
                .schedule();
    }

    /** One server tick: advance the phase, then the forges. */
    public void tick() {
        ticks++;
        if (state == State.COUNTDOWN) {
            if (--countdown <= 0) forceStart();
        }
        if (state == State.PLAYING) for (TeamForge f : forges) f.tick();
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }

    /** A single line for /lattice games and the log. */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(arena.map().name()).append(" [").append(speed == null ? "default" : speed.label())
          .append("] ").append(state).append(" ticks=").append(ticks)
          .append(" players=").append(totalPlayers()).append(" forges=").append(forges.size());
        for (TeamForge f : forges) sb.append("  ").append(f.team()).append("=").append(f.ironProduced());
        return sb.toString();
    }
}
