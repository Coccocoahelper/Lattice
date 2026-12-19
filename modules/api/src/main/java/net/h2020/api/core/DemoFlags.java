package net.h2020.api.core;

/**
 * Switches that change how the bots behave and that commands need to flip without depending on the bots module.
 */
public final class DemoFlags {
    public static volatile boolean sparMode;
    public static volatile boolean resistanceOn;
    public static volatile int resistanceAmp = 2;
    public static volatile boolean zestEnabled = true;
    private DemoFlags() {}
}
