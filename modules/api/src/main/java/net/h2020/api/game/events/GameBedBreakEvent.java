package net.h2020.api.game.events;

import net.h2020.api.game.Game;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired by games when a player destroys another team's bed.
 *
 * <p>Exists so per-player records can count beds broken. The game already tracks this per match (a {@code BwPlayer}
 * field, used for the end-of-game summary), but nothing carried it out to the profile that persists — so a player's
 * lifetime bed count was only ever whatever the profile invented at creation.
 *
 * <p>{@code breaker} is null when a bed is removed without a player behind it (a team emptying out, an arena reset
 * before the game starts), which is why the listener has to tolerate it.
 */
public class GameBedBreakEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final Game game;
    private final Player breaker;
    private final Object owner;

    public GameBedBreakEvent(Game game, Player breaker, Object owner) {
        this.game = game; this.breaker = breaker; this.owner = owner;
    }

    public Game game() { return game; }
    public Player breaker() { return breaker; }
    /** The team whose bed it was, as the game's own team object; opaque to the api. */
    public Object owner() { return owner; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
