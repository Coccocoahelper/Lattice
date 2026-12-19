package net.h2020.api.bot;

import net.minestom.server.entity.Player;

/** A server-side fake player driven by the bot runtime. */
public interface Bot {
    Player player();
    BotProfile profile();
    BotController controller();
    BotBrain brain();
    void setBrain(BotBrain brain);
    boolean isRemoved();
    void remove();
}
