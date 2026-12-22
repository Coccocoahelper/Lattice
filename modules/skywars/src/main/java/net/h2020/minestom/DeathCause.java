package net.h2020.minestom;

/** How a SkyWars player was eliminated; drives the 2020 default death messages. */
public enum DeathCause {
    MELEE, BOW, PROJECTILE, VOID, FALL, FIRE, EXPLOSION, DRAGON, DISCONNECT, OTHER;

    /** Hypixel SkyWars 2020 default kill messages. v / k are already-coloured names. */
    public String message(String v, String k) {
        String e = "\u00a7e";
        return switch (this) {
            case MELEE -> k != null ? v + e + " was slain by " + k + e + "." : v + e + " died.";
            case BOW -> k != null ? v + e + " was shot by " + k + e + "." : v + e + " was shot.";
            case PROJECTILE -> k != null ? v + e + " was hit by " + k + e + "." : v + e + " died.";
            case VOID -> k != null ? v + e + " was thrown into the void by " + k + e + "." : v + e + " fell into the void.";
            case FALL -> k != null ? v + e + " was knocked off a cliff by " + k + e + "." : v + e + " fell to their death.";
            case FIRE -> k != null ? v + e + " was burned to death while fighting " + k + e + "." : v + e + " burned to death.";
            case EXPLOSION -> k != null ? v + e + " was blown up by " + k + e + "." : v + e + " exploded.";
            case DRAGON -> v + e + " was killed by the \u00a75Ender Dragon" + e + ".";
            case DISCONNECT -> k != null ? v + e + " disconnected while fighting " + k + e + "." : null;
            default -> k != null ? v + e + " was killed by " + k + e + "." : v + e + " died.";
        };
    }
}
