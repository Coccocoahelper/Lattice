package net.h2020.replay;

/** Counters: the replay module bumps both the public API counter and the ported bot AI counter. */
final class ReplayStats {
    private ReplayStats() {}

    static void inc(String key) {
        try { net.h2020.api.stats.CombatStats.inc(key); } catch (Throwable ignored) { }
        try { net.h2020.minestom.ai.api.stats.CombatStats.inc(key); } catch (Throwable ignored) { }
    }

    static void add(String key, double n) {
        try { net.h2020.api.stats.CombatStats.add(key, n); } catch (Throwable ignored) { }
        try { net.h2020.minestom.ai.api.stats.CombatStats.add(key, n); } catch (Throwable ignored) { }
    }

    static double total(String key) {
        return net.h2020.minestom.ai.api.stats.CombatStats.total(key);
    }

    static long totalLong(String key) { return (long) total(key); }
}
