package net.h2020.minestom.ai.api.core;

public final class TrainSignals {
    public static volatile Runnable onDeath, onKill;
    private TrainSignals() {}
    public static void death() { Runnable r = onDeath; if (r != null) r.run(); }
    public static void kill() { Runnable r = onKill; if (r != null) r.run(); }
}
