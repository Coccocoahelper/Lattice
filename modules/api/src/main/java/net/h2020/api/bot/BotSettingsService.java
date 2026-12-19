package net.h2020.api.bot;

import net.minestom.server.entity.Player;

/** Owned by the bots module: lets other menus open the bot settings screen. */
public interface BotSettingsService {
    void open(Player p);
}
