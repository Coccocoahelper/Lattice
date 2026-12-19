package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;

/** Small online-player counters used by the lobby menus, board and join messages. */
public final class MinecraftServerPlayers {

    private MinecraftServerPlayers() { }

    public static int online() {
        return MinecraftServer.getConnectionManager().getOnlinePlayers().size();
    }

    /** Real (non-bot) players standing in the main lobby. */
    public static int lobby() {
        int n = 0;
        for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (Lobby.isInLobby(p) && !Lobby.isBot(p)) n++;
        return n;
    }
}
