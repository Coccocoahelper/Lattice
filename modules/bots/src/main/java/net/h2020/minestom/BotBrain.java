package net.h2020.minestom;

/** One behaviour of a bot, the same shape as the Bukkit BotBrain: start, tick, stop. */
public interface BotBrain {
    default void start(Bot bot) { }
    void tick(Bot bot);
    default void stop(Bot bot) { }
}
