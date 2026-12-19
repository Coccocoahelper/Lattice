package net.h2020.api.game;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;

import java.util.List;

/** Bedwars-specific read/act surface. All positions are in game world(). */
public interface BedwarsView extends Game {
    boolean bedAlive(TeamColor team);
    boolean isPlaced(Pos at);
    Pos bedLocation(TeamColor team);
    Pos teamSpawn(TeamColor team);
    Pos teamGenerator(TeamColor team);
    Pos shopNpc(TeamColor team);
    Pos upgradesNpc(TeamColor team);
    List<Pos> diamondGenerators();
    List<Pos> emeraldGenerators();
    Pos mid();
    boolean isRespawning(Player p);
    boolean purchase(Player p, BedwarsShopItem item);
    boolean canAfford(Player p, BedwarsShopItem item);
    boolean purchaseUpgrade(Player p, String upgradeId);
    int upgradeLevel(TeamColor team, String upgradeId);
    String nextEventName();
    int nextEventSeconds();
}
