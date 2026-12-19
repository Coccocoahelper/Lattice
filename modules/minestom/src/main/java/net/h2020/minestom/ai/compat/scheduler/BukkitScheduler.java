package net.h2020.minestom.ai.compat.scheduler;

import java.util.ArrayList;
import java.util.List;

/** A tiny tick-driven scheduler replacing Bukkit's scheduler inside the port. */
public final class BukkitScheduler {

    private static final List<BukkitTask> TASKS = new ArrayList<>();

    public BukkitTask runTaskTimer(Object plugin, Runnable r, long delay, long period) {
        BukkitTask t = new BukkitTask(r, Math.max(0, delay), Math.max(1, period));
        TASKS.add(t);
        return t;
    }

    public BukkitTask runTaskTimerAsynchronously(Object plugin, Runnable r, long delay, long period) {
        return runTaskTimer(plugin, r, delay, period);
    }

    public BukkitTask runTaskLater(Object plugin, Runnable r, long delay) {
        BukkitTask t = new BukkitTask(r, Math.max(0, delay), -1);
        TASKS.add(t);
        return t;
    }

    public BukkitTask runTask(Object plugin, Runnable r) {
        return runTaskLater(plugin, r, 0);
    }

    public static void tick() {
        for (BukkitTask t : new ArrayList<>(TASKS)) {
            if (!t.tick()) TASKS.remove(t);
        }
    }

    public static void clear() { TASKS.clear(); }
}
