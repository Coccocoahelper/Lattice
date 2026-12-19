package net.h2020.api.core;

import net.h2020.minestom.FakeConnection;
import net.minestom.server.entity.Player;

/** Identity helpers: is this a bot, and is it still on a real socket. */
public final class Players {
    private Players() {}

    public static boolean isBot(Player p) {
        if (p == null) return false;
        return p.getPlayerConnection() instanceof FakeConnection;
    }

    /** The connection behind a player, or null for a bot whose connection is virtual. */
    public static Object realChannel(Player p) {
        if (p == null) return null;
        Object c = p.getPlayerConnection();
        return c instanceof FakeConnection ? null : c;
    }
}
