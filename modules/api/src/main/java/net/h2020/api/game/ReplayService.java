package net.h2020.api.game;

import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;

/** Owned by the bots module: lets lobby menus offer the replay browser without depending on it. */
public interface ReplayService {
    void openBrowser(Player p);

    /** A line the game itself put in front of its players. Defaulted to a no-op. */
    default void serverLine(Instance w, String text) { }

    /** Chat or a shout a player sent during a game, with the speaker's name. */
    default void chatLine(Instance w, String speaker, String text, String kind) { }
}
