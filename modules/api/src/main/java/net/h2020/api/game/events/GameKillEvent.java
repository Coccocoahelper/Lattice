package net.h2020.api.game.events;

import net.h2020.api.game.Game;
import net.minestom.server.entity.Player;

/** Fired by games when a player dies in-game. killer may be null (void/fall with no recent attacker). */
public class GameKillEvent {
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
