package net.h2020.minestom.ai.motor;

/**
 * Bridging switches, read live every tick so a change takes effect on the next block rather than at the next restart.
 * <p>
 * {@code diagonalStance} selects {@link DiagonalBridge} (back-down-the-bridge stance, S-key travel, two cells per
 * stance) for true diagonals. Off by default: that stance is still being brought up, and the straight bridge's
 * proven diagonal handling is what the bots use until this is turned on.
 */
public final class BridgeTuning {

    /**
     * A/B knob: set false to make every technique walk its bridge, for measuring the cost of the sprint-jump.
     *
     * <p>Off is the pre-change behaviour. A sprint-jump bridge is faster and looks like a real player, but it is also
     * strictly harder - a click landed mid-arc goes into the wrong cell - so the fall rate has to be measured with it on
     * and off rather than assumed to be acceptable.
     */
    public static boolean sprintJump = true;
    private BridgeTuning() {}

    public static volatile boolean diagonalStance = false;

    /**
     * SHIFT ("sneak") and SPEED bridging stay in the code but stop being selected: they are the weakest of the techs
     * (a held shift is slow, and the straight-line speed bridge has no answer to being knocked off). Flip this to true
     * to bring them back for testing; nothing else changes.
     */
    public static volatile boolean shiftSpeedEnabled = false;

    /**
     * Forces one technique for every bridge until it is cleared, or null to let the persona choose. This exists to
     * measure a method on its own (/h2020 bridgetech ninja2): a technique that only appears in a fifth of bridges is
     * impossible to judge from mixed statistics.
     */
    public static volatile Bridger.Tech forceTech = null;
    /** A/B knob: skip the per-block reaction delay, to measure what it costs. */
    public static volatile boolean instantClick; 

    /** While a diagonal stance keeps failing, diagonals go back to the straight bridge instead of retrying forever. */
    private static volatile long diagonalBlockedUntil = 0;
    private static volatile int diagonalFails = 0;
    private static volatile int parkStep = 0;
    private static final long[] PARK_MS = { 60_000L, 300_000L, 900_000L, Long.MAX_VALUE };

    public static boolean diagonalAllowed() {
        return diagonalStance && System.currentTimeMillis() >= diagonalBlockedUntil;
    }

    /** Two failures in a row parks the stance for a minute: a bad stance must not cost a whole game of bridging. */
    public static void noteDiagonalFailure() {
        if (++diagonalFails >= 2) {
            long park = PARK_MS[Math.min(parkStep, PARK_MS.length - 1)];
            diagonalBlockedUntil = park == Long.MAX_VALUE ? Long.MAX_VALUE : System.currentTimeMillis() + park;
            if (parkStep < PARK_MS.length - 1) parkStep++;
            diagonalFails = 0;
        }
    }

    public static void noteDiagonalSuccess() { diagonalFails = 0; parkStep = 0; diagonalBlockedUntil = 0; }

    /** Operator action (the /bot diag switch): clears any parked stance so it gets a fresh run. */
    public static void resetParked() { diagonalFails = 0; parkStep = 0; diagonalBlockedUntil = 0; }
}
