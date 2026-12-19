package net.h2020.minestom;

/**
 * The four Bed Wars base traps, ported from the Bukkit {@code Trap} enum. At most three are queued per team and they
 * trigger one at a time.
 */
public enum Traps {

    IT_IS_A_TRAP("trap_it_is_a_trap", "It's a Trap!",
            "Inflicts Blindness and Slowness for 8 seconds."),
    COUNTER_OFFENSIVE("trap_counter_offensive", "Counter-Offensive Trap",
            "Grants Speed I and Jump Boost II for 15 seconds to allied players near your base."),
    ALARM("trap_alarm", "Alarm Trap", "Reveals invisible players as well as their name and team."),
    MINER_FATIGUE("trap_miner_fatigue", "Miner Fatigue Trap", "Inflict Mining Fatigue for 10 seconds.");

    public static final int MAX_QUEUE = 3;

    public final String id;
    public final String displayName;
    public final String description;

    Traps(String id, String displayName, String description) {
        this.id = id; this.displayName = displayName; this.description = description;
    }

    /** 2020 pricing: 1, 2, 4 diamonds depending on how many traps are already queued. */
    public static int cost(int queued) {
        return queued <= 0 ? 1 : queued == 1 ? 2 : 4;
    }

    public static Traps byId(String id) {
        for (Traps t : values()) if (t.id.equalsIgnoreCase(id)) return t;
        return null;
    }
}
