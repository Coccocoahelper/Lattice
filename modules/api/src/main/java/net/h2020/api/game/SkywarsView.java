package net.h2020.api.game;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.inventory.Inventory;

import java.util.List;

/** Skywars-specific read surface. */
public interface SkywarsView extends Game {
    int islandOf(Player p);
    int islandCount();
    Pos cage(int island);
    List<Pos> islandChests(int island);
    List<Pos> midChests();
    Pos mid();
    Pos islandCenter(int island);
    boolean cagesOpen();
    int refillSeconds();
    boolean chestLooted(Inventory chest);
}
