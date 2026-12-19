package net.h2020.minestom.ai.api.core;

import net.h2020.minestom.ai.compat.entity.Player;

public final class Players {
    private Players() {}
    public static boolean isBot(Player p) {
        if (p == null) return false;
        return p.bot() != null;
    }
}
