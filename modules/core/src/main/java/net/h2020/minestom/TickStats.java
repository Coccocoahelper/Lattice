package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.timer.TaskSchedule;

import java.util.Locale;

/**
 * Rolling tick timing sampled from the Minestom scheduler: one sample per server tick, and TPS over the 1s, 5s and
 * 15s windows plus the last tick's duration in milliseconds. Used by /tps; all the maths is wall-clock independent
 * once a sample is recorded.
 */
public final class TickStats {

    private static final int CAPACITY = 400;
    private static final long[] SAMPLES = new long[CAPACITY];
    private static int head;
    private static int count;
    private static long lastSampleNanos;
    private static volatile double lastTickMs;
    private static boolean installed;

    private TickStats() { }

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        MinecraftServer.getSchedulerManager().buildTask(TickStats::record)
                .repeat(TaskSchedule.tick(1)).schedule();
    }

    /** Record one server tick at the current clock. */
    public static synchronized void record() {
        recordAt(System.nanoTime());
    }

    /** Record a tick at an explicit nanoTime, for deterministic tests. */
    public static synchronized void recordAt(long nanos) {
        if (lastSampleNanos > 0 && nanos > lastSampleNanos)
            lastTickMs = (nanos - lastSampleNanos) / 1_000_000.0;
        lastSampleNanos = nanos;
        SAMPLES[head] = nanos;
        head = (head + 1) % CAPACITY;
        if (count < CAPACITY) count++;
    }

    public static synchronized double lastTickMs() { return lastTickMs; }

    /** TPS over the last {@code seconds}, clamped to the 20 tps server clock; 20.0 until a window has two samples. */
    public static synchronized double tps(double seconds) {
        long now = System.nanoTime();
        return tpsAt(now, (long) (Math.max(0.05, seconds) * 1_000_000_000L));
    }

    private static double tpsAt(long now, long windowNanos) {
        if (count < 2) return 20.0;
        long cutoff = now - windowNanos;
        int oldestIndex = -1;
        int inWindow = 0;
        // SAMPLES is a ring: walk from oldest to newest
        for (int i = 0; i < count; i++) {
            int idx = (head - count + i + CAPACITY) % CAPACITY;
            long sample = SAMPLES[idx];
            if (sample >= cutoff) {
                if (oldestIndex < 0) oldestIndex = idx;
                inWindow++;
            }
        }
        if (oldestIndex < 0 || inWindow < 2) return 20.0;
        double spanSeconds = (now - SAMPLES[oldestIndex]) / 1_000_000_000.0;
        if (spanSeconds <= 0) return 20.0;
        double tps = (inWindow - 1) / spanSeconds;
        return Math.max(0.0, Math.min(20.0, tps));
    }

    /** Format a tps value for chat. */
    public static String format(double tps) {
        return String.format(Locale.ROOT, "%.1f", tps);
    }

    /** The /tps line: 1s, 5s, 15s windows and the previous tick's MSPT. */
    public static String report() {
        double t1 = tps(1.0), t5 = tps(5.0), t15 = tps(15.0);
        return "\u00a76TPS: \u00a7a" + format(t1) + " \u00a77(1s) \u00a7e" + format(t5)
                + " \u00a77(5s) \u00a7c" + format(t15) + " \u00a77(15s) \u00a7f| \u00a7bMSPT: "
                + String.format(Locale.ROOT, "%.2f", lastTickMs);
    }
}
