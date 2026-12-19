package net.h2020.minestom.ai.api.game.events;

import net.h2020.minestom.ai.api.game.Game;
import net.h2020.minestom.ai.api.game.GameState;
import net.h2020.minestom.ai.compat.event.Event;

public class GameStateChangeEvent extends Event {
    private final Game game;
    private final GameState from, to;
    public GameStateChangeEvent(Game game, GameState from, GameState to) { this.game = game; this.from = from; this.to = to; }
    public Game game() { return game; }
    public GameState from() { return from; }
    public GameState to() { return to; }
}
