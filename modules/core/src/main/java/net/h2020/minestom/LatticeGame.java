package net.h2020.minestom;

import java.util.UUID;

/** The core's view of any running game: a status line and a way for a player to leave. */
public interface LatticeGame {

    /** One line describing the running game, for /lattice games. */
    String report();

    /** Take a player out of the game. */
    void leave(UUID player);
}
