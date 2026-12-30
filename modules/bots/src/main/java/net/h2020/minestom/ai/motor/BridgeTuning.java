package net.h2020.minestom.ai.motor;

/** Operator switches for bridging, read at the start of every bridge. */
public final class BridgeTuning {
    private BridgeTuning() {}

    /** Every diagonal bridge is a ninja bridge (S and one strafe key, shift tapped) whatever the bot's own style. */
    public static volatile boolean diagonalStance = false;

    /** One technique for every bridge, or null for each bot's own: to look at a technique on its own. */
    public static volatile Bridger.Tech forceTech = null;
}
