package net.h2020.api.game.events;

import net.h2020.api.game.Game;
import net.minestom.server.entity.Player;

/** Fired by games when a player destroys another team's bed. */
public class GameBedBreakEvent {
    private final Game game;
    private final Player breaker;
    private final Object owner;

    public GameBedBreakEvent(Game game, Player breaker, Object owner) {
        this.game = game; this.breaker = breaker; this.owner = owner;
    }

    public Game game() { return game; }
    public Player breaker() { return breaker; }
    public Object owner() { return owner; }
}
