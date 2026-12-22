package net.h2020.api.bot;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;

import java.util.Collection;
import java.util.List;

/** Owned by bots. */
public interface BotService {
    BotProfile randomProfile();
    BotProfile randomProfile(CheatProfile cheat);
    Bot spawn(BotProfile profile, Pos at);
    default Bot spawnAt(BotProfile profile, net.minestom.server.instance.Instance instance, Pos at) {
        return spawn(profile, at);
    }
    Collection<Bot> bots();
    boolean isBot(Player p);
    Bot bot(Player p);

    default BotBrain bridgeBrain(int dx, int dz, int maxBlocks, String technique) { return BrainFactory.none(); }
    default BotBrain bedDefenceBrain(int[][] cells, int bedX, int bedY, int bedZ) {
        return bedDefenceBrain(cells, bedX, bedY, bedZ, false);
    }
    default BotBrain bedDefenceBrain(int[][] cells, int bedX, int bedY, int bedZ, boolean indoor) { return BrainFactory.none(); }
    default BotBrain blockInBrain(List<int[][]> holes) { return BrainFactory.none(); }
    default BotBrain clutchBrain(Pos home) { return BrainFactory.none(); }
    default BotBrain arenaBrain() { return BrainFactory.none(); }
    default BotBrain rangedBrain() { return BrainFactory.none(); }
}
