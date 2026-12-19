package net.h2020.minestom.ai.api.game;

import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.block.Chest;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.List;

public interface SkywarsView extends Game {
    int islandOf(Player p);
    int islandCount();
    Location cage(int island);
    List<Location> islandChests(int island);
    List<Location> midChests();
    Location mid();
    Location islandCenter(int island);
    boolean cagesOpen();
    int refillSeconds();
    boolean chestLooted(Chest chest);
}
