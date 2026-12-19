package net.h2020.minestom.ai.api.bot;

import net.h2020.minestom.Bot;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.Collection;

public interface BotService {
    Collection<Bot> bots();
    boolean isBot(Player p);
    Bot bot(Player p);
}
