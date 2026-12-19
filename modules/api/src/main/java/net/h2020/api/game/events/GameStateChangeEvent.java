package net.h2020.api.game.events;

import net.h2020.api.game.Game;
import net.h2020.api.game.GameState;

/** Fired by games on every state transition (main thread), and once with from == null right after creation. */
public class GameStateChangeEvent {
    private final Game game;
    private final GameState from, to;

    public GameStateChangeEvent(Game game, GameState from, GameState to) { this.game = game; this.from = from; this.to = to; }

    public Game game() { return game; }
    public GameState from() { return from; }
    public GameState to() { return to; }
}
