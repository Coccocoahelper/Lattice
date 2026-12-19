package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class PlayerFishEvent extends Event {
    public enum State { FISHING, CAUGHT_FISH, CAUGHT_ENTITY, IN_GROUND, FAILED_ATTEMPT, FAILED_ATTEMPT_NO_LOOT, FAILED_ATTEMPT_NO_LURES, FAILED_ATTEMPT_INVALID_ENTITY, BITE }
    private Player player;
    private Entity caught;
    private State state = State.FISHING;
    public PlayerFishEvent() {}
    public PlayerFishEvent(Player p, Entity caught, State s) { player = p; this.caught = caught; state = s; }
    public Player getPlayer() { return player; }
    public Entity getCaught() { return caught; }
    public State getState() { return state; }
}
