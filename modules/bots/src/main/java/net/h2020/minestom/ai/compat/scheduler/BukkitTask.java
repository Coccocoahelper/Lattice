package net.h2020.minestom.ai.compat.scheduler;

public class BukkitTask {
    private final Runnable runnable;
    private long delay;
    private final long period;
    private boolean cancelled;

    public BukkitTask(Runnable r, long delay, long period) {
        this.runnable = r; this.delay = delay; this.period = period;
    }

    public void cancel() { cancelled = true; }
    public boolean isCancelled() { return cancelled; }
    public boolean tick() {
        if (cancelled) return false;
        if (delay > 0) { delay--; return !cancelled; }
        runnable.run();
        if (period > 0) delay = period;
        else cancelled = true;
        return !cancelled;
    }
}
