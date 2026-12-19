package net.h2020.minestom.ai.api.game.events;

import net.h2020.minestom.ai.api.game.Game;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class GameKillEvent extends Event {
    private final Game game;
    private final Player victim, killer;
    private final boolean finalKill;
    public GameKillEvent(Game game, Player victim, Player killer, boolean finalKill) {
        this.game = game; this.victim = victim; this.killer = killer; this.finalKill = finalKill;
    }
    public Game game() { return game; }
    public Player victim() { return victim; }
    public Player killer() { return killer; }
    public boolean finalKill() { return finalKill; }
}
