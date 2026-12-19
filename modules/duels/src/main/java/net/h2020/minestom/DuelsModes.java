package net.h2020.minestom;

import java.util.List;

/**
 * The eight Duels modes with the rules the Bukkit {@code DuelsMode} carries: how the duel is won, the hit
 * targets for Boxing, when a border starts closing, and the round length.
 */
public final class DuelsModes {

    public enum Win {
        /** Kill the opponent. */
        KILL,
        /** Knock them off the platform; falling is the only loss. */
        KNOCKBACK,
        /** First to the hit target, or a lead of `mercy` hits. */
        HITS,
        /** Like KILL, but the border closes in after `borderAt` seconds. */
        BORDER
    }

    public record Mode(String id, String display, Win win, int hitTarget, int mercy,
                       int borderAt, int roundSeconds, boolean uhc, boolean rangedOnly, boolean sumo) { }

    public static final Mode CLASSIC = new Mode("duels_classic", "Classic", Win.KILL, 0, 0, 120, 480, false, false, false);
    public static final Mode SUMO = new Mode("duels_sumo", "Sumo", Win.KNOCKBACK, 0, 0, 0, 120, false, false, true);
    public static final Mode BOXING = new Mode("duels_boxing", "Boxing", Win.HITS, 100, 50, 0, 600, false, false, false);
    public static final Mode NODEBUFF = new Mode("duels_nodebuff", "NoDebuff", Win.BORDER, 0, 0, 120, 900, false, false, false);
    public static final Mode COMBO = new Mode("duels_combo", "Combo", Win.KILL, 0, 0, 0, 900, false, false, false);
    public static final Mode UHC = new Mode("duels_uhc", "UHC", Win.KILL, 0, 0, 0, 480, true, false, false);
    public static final Mode OP = new Mode("duels_op", "OP", Win.KILL, 0, 0, 0, 480, false, false, false);
    public static final Mode BOW = new Mode("duels_bow", "Bow", Win.KILL, 0, 0, 0, 480, false, true, false);

    public static final List<Mode> ALL = List.of(CLASSIC, SUMO, BOXING, NODEBUFF, COMBO, UHC, OP, BOW);

    private DuelsModes() { }

    public static Mode byId(String id) {
        if (id == null) return null;
        for (Mode m : ALL)
            if (m.id().equalsIgnoreCase(id) || m.id().equalsIgnoreCase("duels_" + id)
                    || m.display().equalsIgnoreCase(id)) return m;
        return null;
    }
}
