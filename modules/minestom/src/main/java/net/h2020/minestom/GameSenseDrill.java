package net.h2020.minestom;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.PlayerInventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The game-sense practice drill, from the Bukkit {@code GameSenseDrill}: a situation every 12 seconds (240
 * ticks) with three calls, graded with the reason. The ten scenarios are the Bukkit drill's own.
 *
 * <p>Options are numbered in chat; the player answers with {@code /lattice answer <1-3>}.
 */
public final class GameSenseDrill {

    private static final Object[][] SCENARIOS = {
            {"Your bed is gone. You are at 4 hearts, an enemy at full health is bridging to your island 12 blocks away.\n"
                    + "You have 12 iron and a wooden sword.",
                    new String[]{"Meet them on the bridge and knock them off",
                            "Buy iron armour and a stone sword first, then fight at your base",
                            "Pillar up three blocks and wait"},
                    1, "With no bed, a lost fight is the game. Twelve iron is a stone sword and armour - the fight you "
                    + "want is the one where you have gear and they have to cross to you."},

            {"You are at mid with 6 diamonds and an enemy is 20 blocks away, also at mid.\n"
                    + "Your bed is alive but both teammates are down.",
                    new String[]{"Take the diamonds and run home",
                            "Fight them for the rest of mid",
                            "Drop the diamonds and rush their base"},
                    0, "Diamonds already in your inventory are worth more than mid. Dying at mid hands them over and "
                    + "leaves your bed undefended - the trade is never worth it with a bed to protect."},

            {"An enemy is above you on their pillar, 4 blocks up, and you are both full health.",
                    new String[]{"Jump and hit them",
                            "Build up beside them so you fight at the same height",
                            "Break their pillar from below"},
                    1, "Hitting up costs you reach and knockback. One block beside them removes the advantage "
                    + "entirely; breaking from below drops them onto you and usually means a trade."},

            {"You are 3 blocks from their bed, they are respawning with 2 seconds left, and you have 3 blocks.",
                    new String[]{"Keep breaking the bed",
                            "Place two blocks of cover and finish the bed from behind it",
                            "Fall back and come back with more blocks"},
                    1, "The bed is worth more than the fight. Cover costs two blocks and buys the last second; "
                    + "breaking in the open is how a clean break turns into a death."},

            {"First 30 seconds: your team has no one at mid, and the enemy team across from you has already sent two.",
                    new String[]{"Go to mid yourself",
                            "Hold your base and take your generator",
                            "Rush the enemy base immediately"},
                    1, "Their two at mid are two not defending. A rushed attack on an empty base is worth more than a "
                    + "diamond race you are already losing, and your generator pays for it."},

            {"You are being fireballed from 20 blocks while bridging to mid. Two fireballs, both missing so far.",
                    new String[]{"Keep bridging and hope",
                            "Stop, turn, and knock the next one back with your sword",
                            "Jump into the void to reset"},
                    1, "The third one is aimed at your feet. Turning to deflect is the only answer that does not "
                    + "gamble the bridge - and a deflected fireball usually hits them or their bridge."},

            {"Your teammate is fighting 2v1 at your base and you are 15 blocks away with a bow.",
                    new String[]{"Shoot into the fight",
                            "Bridge over and join the melee",
                            "Stay and keep collecting resources"},
                    0, "At 15 blocks with a bow you add damage without giving them a second target to hit, and a bow "
                    + "shot does not knock your teammate off their own bridge."},

            {"You have 24 gold, no bed, and the enemy has full diamond armour.",
                    new String[]{"Buy diamond armour",
                            "Buy a bow and hold your island",
                            "Buy potions and a pearl and take the fight to their bed"},
                    2, "With no bed, time is losing. Armour defends a base you no longer have; speed, jump and a pearl "
                    + "are the only way to reach a geared team and end it."},

            {"An enemy is 8 blocks away, on the same bridge, both of you at full health, no blocks in your hotbar.",
                    new String[]{"Fight them on the bridge",
                            "Turn and run back to your base",
                            "Jump to the side and fight on the island"},
                    0, "You are both committed and they have to come to you. Turning your back on a bridge fight gives "
                    + "them the first hit and the knockback angle."},

            {"Your bed is alive. You die to a 2v1 at mid with 8 diamonds in your inventory.",
                    new String[]{"That trade was fine",
                            "You should have banked the diamonds and gone back for the fight",
                            "You should have gone mid alone earlier"},
                    1, "A death costs the diamonds, the position and the respawn time. Banking first turns the same "
                    + "fight into one you can afford to lose."},
    };

    public static final int ROUND_TICKS = 240;
    public static final int PAD_RADIUS = 4;

    public Pos spawn() { return new Pos(0.5, 65, 0.5, 0f, 0f); }

    /** Sandstone platform (radius 4) with a two-high stone-brick rim around it. */
    public void build(Instance instance) {
        for (int y = 63; y <= 64; y++)
            for (int x = -PAD_RADIUS; x <= PAD_RADIUS; x++)
                for (int z = -PAD_RADIUS; z <= PAD_RADIUS; z++)
                    instance.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        for (int d = -PAD_RADIUS; d <= PAD_RADIUS; d++)
            for (int y = 65; y <= 66; y++) {
                instance.setBlock(d, y, -PAD_RADIUS, Block.fromKey("minecraft:stone_bricks"));
                instance.setBlock(d, y, PAD_RADIUS, Block.fromKey("minecraft:stone_bricks"));
                instance.setBlock(-PAD_RADIUS, y, d, Block.fromKey("minecraft:stone_bricks"));
                instance.setBlock(PAD_RADIUS, y, d, Block.fromKey("minecraft:stone_bricks"));
            }
    }

    /** A book in slot 4. */
    public void applyKit(PlayerInventory inv) {
        inv.setItemStack(4, ItemStack.of(Material.BOOK));
    }

    /** {right, wrong, streak, best} per player, the question they were served, and its deadline tick. */
    private final Map<UUID, int[]> score = new LinkedHashMap<UUID, int[]>();
    private final Map<UUID, Integer> question = new LinkedHashMap<UUID, Integer>();
    private final Map<UUID, Integer> deadline = new LinkedHashMap<UUID, Integer>();
    private int served;

    public int served() { return served; }
    public int questionCount() { return SCENARIOS.length; }
    public int[] score(UUID id) { return score.computeIfAbsent(id, k -> new int[4]); }
    public Integer currentQuestion(UUID id) { return question.get(id); }

    /** One tick: ask a question if none is pending, otherwise time out the current one when its deadline passes. */
    public void tick(Player p, int nowTick) {
        Integer due = deadline.get(p.getUuid());
        if (due == null) { ask(p, nowTick); return; }
        if (nowTick >= due) {
            Integer idx = question.get(p.getUuid());
            if (idx == null) { ask(p, nowTick); return; }
            Object[] sc = SCENARIOS[idx];
            int[] s = score(p.getUuid());
            s[1]++;
            s[2] = 0;
            p.sendMessage("Time! The call was [" + ((int) sc[2] + 1) + "].");
            p.sendMessage((String) sc[3]);
            ask(p, nowTick);
        }
    }

    /** Serve a random scenario: the prompt lines then the three numbered options. */
    public void ask(Player p, int nowTick) {
        served++;
        int idx = (int) (Math.random() * SCENARIOS.length);
        question.put(p.getUuid(), idx);
        deadline.put(p.getUuid(), nowTick + ROUND_TICKS);
        Object[] sc = SCENARIOS[idx];
        p.sendMessage("");
        p.sendMessage("Scenario:");
        for (String line : ((String) sc[0]).split("\n")) p.sendMessage(line);
        String[] opts = (String[]) sc[1];
        for (int i = 0; i < opts.length; i++) p.sendMessage(" [" + (i + 1) + "] " + opts[i]);
        p.sendMessage("Answer with /lattice answer <1-3>");
    }

    /**
     * Grade an answer: a right call counts and extends the streak, a wrong one counts against and resets it; the
     * reason is always shown, then the next question is served.
     *
     * @return false when this player has no question pending
     */
    public boolean answer(Player p, int choice, int nowTick) {
        Integer idx = question.get(p.getUuid());
        if (idx == null) return false;
        Object[] sc = SCENARIOS[idx];
        int correct = (Integer) sc[2];
        int[] s = score(p.getUuid());
        if (choice == correct + 1) {
            s[0]++;
            s[2]++;
            if (s[2] > s[3]) s[3] = s[2];
            p.sendMessage("Correct. " + sc[3]);
        } else {
            s[1]++;
            s[2] = 0;
            p.sendMessage("Wrong - the call was [" + (correct + 1) + "]. " + sc[3]);
        }
        ask(p, nowTick);
        return true;
    }

    public String hud(UUID id) {
        int[] s = score(id);
        return "Game sense | right " + s[0] + " | wrong " + s[1] + " | streak " + s[2] + " (best " + s[3] + ")";
    }
}
