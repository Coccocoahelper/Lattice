package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.List;

public interface BedwarsView extends Game {
    boolean bedAlive(TeamColor team);
    boolean isPlaced(Location at);
    Location bedLocation(TeamColor team);
    Location teamSpawn(TeamColor team);
    Location teamGenerator(TeamColor team);
    Location shopNpc(TeamColor team);
    Location upgradesNpc(TeamColor team);
    List<Location> diamondGenerators();
    List<Location> emeraldGenerators();
    Location mid();
    boolean isRespawning(Player p);
    boolean purchase(Player p, BedwarsShopItem item);
    boolean canAfford(Player p, BedwarsShopItem item);
    boolean purchaseUpgrade(Player p, String upgradeId);
    int upgradeLevel(TeamColor team, String upgradeId);
    String nextEventName();
    int nextEventSeconds();
}
