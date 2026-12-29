package net.h2020.minestom.ai.brain.bedwars;

import net.h2020.minestom.ai.api.game.GameTeam;
import net.h2020.minestom.ai.api.game.TeamColor;
import net.h2020.minestom.ai.BotAI;
import net.h2020.minestom.ai.brain.BaseBrain;
import net.h2020.minestom.ai.brain.BedwarsBrain;
import net.h2020.minestom.ai.inv.Inv;
import net.h2020.minestom.ai.compat.Bukkit;
import net.h2020.minestom.ai.compat.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The team's job board.
 * <p>
 * Delegation used to be per bot: everyone scored its own options and the team ended up with four rushers and no bed
 * defence, or three bots on the same diamond generator. This class decides the <b>jobs</b> for the whole team first -
 * one defender while the bed is soft, one diamond runner, one emerald runner when the team is big enough, the rest on
 * beds - and then each bot's own utility only has to pick the details of the job it was given.
 * <p>
 * Assignments are re-made once a second and are sticky for as long as they stay valid, so a bot never has to abandon
 * a bridge because the board shuffled; a dead or cornered owner frees the job immediately.
 */
public final class TeamJobs {
    public static final int NONE = -1, DEFEND = 0, DIAMONDS = 1, EMERALDS = 2, RUSH = 3, IRON = 4, SHOP = 5,
            UPGRADE = 6;

    /** world|team -> player uuid -> job. */
    private static final Map<String, Map<java.util.UUID, Integer>> BOARD = new HashMap<String, Map<java.util.UUID, Integer>>();
    private static final Map<String, Long> BOARD_AT = new HashMap<String, Long>();
    private static long remakes;

    private TeamJobs() {}

    public static int jobOf(BedwarsBrain b) {
        if (b == null || b.color() == null || b.context() == null || b.context().player == null) return NONE;
        String key = key(b);
        long now = net.h2020.minestom.ai.BotAI.gameMillis();
        Long at = BOARD_AT.get(key);
        if (at == null || now - at > 1200) remade(b, key, now);
        Map<java.util.UUID, Integer> m = BOARD.get(key);
        if (m == null) return NONE;
        Integer j = m.get(b.context().player.getUniqueId());
        return j == null ? NONE : j;
    }

    public static void clear(net.h2020.minestom.ai.compat.World w) {
        String prefix = w.getName() + "|";
        BOARD.keySet().removeIf(k -> k.startsWith(prefix));
        BOARD_AT.keySet().removeIf(k -> k.startsWith(prefix));
    }

    /** The score index in BedwarsBrain.decide() this job maps to, or -1. */
    public static int scoreIndex(int job) {
        switch (job) {
            case DEFEND: return 3;
            case DIAMONDS: return 5;
            case EMERALDS: return 6;
            case RUSH: return 4;
            case IRON: return 2;
            case SHOP: return 0;
            case UPGRADE: return 1;
            default: return -1;
        }
    }

    public static String name(int job) {
        switch (job) {
            case DEFEND: return "defend";
            case DIAMONDS: return "diamonds";
            case EMERALDS: return "emeralds";
            case RUSH: return "rush";
            case IRON: return "iron";
            case SHOP: return "shop";
            default: return "-";
        }
    }

    private static String key(BedwarsBrain b) {
        return b.context().player.getWorld().getName() + "|" + b.color();
    }

    /** Rebuild the board for this bot's team: pick the coverage the team is missing, then hand out the rest. */
    private static void remade(BedwarsBrain b, String key, long now) {
        TeamColor color = b.color();
        List<BedwarsBrain> crew = new ArrayList<BedwarsBrain>();
        for (BaseBrain bb : BotAI.brains()) {
            if (!(bb instanceof BedwarsBrain)) continue;
            BedwarsBrain m = (BedwarsBrain) bb;
            if (m.color() != color || m.context() == null || m.context().player == null) continue;
            if (m.context().player.getWorld() != b.context().player.getWorld()) continue;
            if (m.context().player.isDead()) continue;
            crew.add(m);
        }
        Map<java.util.UUID, Integer> board = new HashMap<java.util.UUID, Integer>();
        if (crew.isEmpty()) { BOARD.put(key, board); BOARD_AT.put(key, now); return; }

        boolean bedAlive = b.bedAliveNow();
        int n = crew.size();
        // Two players cannot give one job each to the bed and the diamonds and still have somebody who attacks: after
        // the opening both are on beds. A bigger team stops farming a little later and keeps its defender.
        int seconds = b.gameSeconds();
        boolean holdBed = n >= 3 || seconds < 90, farm = seconds < (n >= 3 ? 300 : 150);

        // keep the previous board where it is still sensible (sticky jobs, no churn mid-bridge)
        Map<java.util.UUID, Integer> prev = BOARD.get(key);
        if (prev != null) {
            for (BedwarsBrain m : crew) {
                Integer j = prev.get(m.context().player.getUniqueId());
                if (j == null) continue;
                if (j == DEFEND && !(bedAlive && holdBed)) continue;
                if ((j == DIAMONDS || j == EMERALDS) && !farm) continue;
                // a job that needs blocks but has none is not sticky
                if ((j == RUSH || j == DIAMONDS || j == EMERALDS) && Inv.count(m.context().player, Inv.BLOCK) < 8 && m.task() == null)
                    continue;
                board.put(m.context().player.getUniqueId(), j);
            }
        }

        boolean hasDefender = board.containsValue(DEFEND);
        boolean hasDiamonds = board.containsValue(DIAMONDS);
        boolean hasEmeralds = board.containsValue(EMERALDS);
        boolean hasRusher = board.containsValue(RUSH);
        boolean hasUpgrader = board.containsValue(UPGRADE);

        // 1. somebody must hold the bed while it is still standing and the team is more than two
        if (bedAlive && holdBed && !hasDefender && n >= 2) {
            BedwarsBrain pick = weakestFree(crew, board);
            if (pick != null) board.put(pick.context().player.getUniqueId(), DEFEND);
        }
        // 2b. somebody should be turning diamonds into the team's permanent advantage. Without an owner this never
        // happens: the action existed, but it depended on one bot's own score, which needs diamonds in hand at a moment
        // they have usually already been banked - measured 5 upgrade visits in 844 tasks and zero purchases.
        //
        // Upgrades are paid from the bag (UpgradeShop.pay counts the player's diamonds), so the owner is somebody who
        // already has some, or who can fetch them from the team chest. It is worth a dedicated body because Protection
        // and Sharpness apply to every teammate for the rest of the game: one bot spending twenty seconds there is
        // worth more than the same bot mining.
        // only when there is actually a purchase to make, and never repeatedly: the board re-makes every 1.2 s and an
        // unconditional UPGRADE job held 21% of all decisions and starved the diamond runs that fund it.
        boolean upgradeWorthIt = b.needsUpgradeJob();
        if (!hasUpgrader && upgradeWorthIt && n >= 2 && b.bedAliveNow()) {
            // whoever is holding the most diamonds, even if they already hold a job: the job is not a leftover, it is
            // what the diamonds are for. Ties go to the weakest, who loses least by stepping off their job.
            BedwarsBrain pick = null;
            double bestHold = -1;
            for (BedwarsBrain m : crew) {
                double held = net.h2020.minestom.ai.brain.bedwars.ShopPlanner.diamonds(m.context().player);
                if (held > bestHold || (held == bestHold && pick != null
                        && m.context().persona.skill.overall < pick.context().persona.skill.overall)) {
                    bestHold = held;
                    pick = m;
                }
            }
            if (pick != null) {
                board.put(pick.context().player.getUniqueId(), UPGRADE);
                hasUpgrader = true;
                net.h2020.minestom.ai.api.stats.CombatStats.inc("jobs.upgrade");
            }
        }
        // 2. one diamond runner and, when there are enough bots, one emerald runner (emeralds need confidence)
        if (n >= 2 && farm && !hasDiamonds) {
            BedwarsBrain pick = strongestFree(crew, board);
            if (pick != null) board.put(pick.context().player.getUniqueId(), DIAMONDS);
        }
        if (n >= 3 && farm && !hasEmeralds) {
            BedwarsBrain pick = strongestFree(crew, board);
            if (pick != null) board.put(pick.context().player.getUniqueId(), EMERALDS);
        }
        // 3. at least one rusher, at most two in a team of four; the leftovers stay on beds as well
        int rushers = 0;
        for (Integer j : board.values()) if (j == RUSH) rushers++;
        int wantRushers = n >= 4 ? 2 : (n >= 2 ? 1 : 1);
        for (BedwarsBrain m : crew) {
            if (rushers >= wantRushers) break;
            java.util.UUID id = m.context().player.getUniqueId();
            if (board.containsKey(id)) continue;
            board.put(id, RUSH);
            rushers++;
        }
        for (BedwarsBrain m : crew) {
            java.util.UUID id = m.context().player.getUniqueId();
            if (!board.containsKey(id)) board.put(id, RUSH);
        }
        BOARD.put(key, board);
        BOARD_AT.put(key, now);
        remakes++;
    }

    private static BedwarsBrain weakestFree(List<BedwarsBrain> crew, Map<java.util.UUID, Integer> board) {
        BedwarsBrain best = null;
        double bv = 2;
        for (BedwarsBrain m : crew) {
            if (board.containsKey(m.context().player.getUniqueId())) continue;
            double v = m.context().persona.skill.aggression;
            if (v < bv) { bv = v; best = m; }
        }
        return best;
    }

    private static BedwarsBrain strongestFree(List<BedwarsBrain> crew, Map<java.util.UUID, Integer> board) {
        BedwarsBrain best = null;
        double bv = -1;
        for (BedwarsBrain m : crew) {
            if (board.containsKey(m.context().player.getUniqueId())) continue;
            double v = m.context().persona.skill.overall;
            if (v > bv) { bv = v; best = m; }
        }
        return best;
    }

    public static String report(BedwarsBrain b) {
        return "job=" + name(jobOf(b)) + " (board remakes " + remakes + ")";
    }

    public static void clear() { BOARD.clear(); BOARD_AT.clear(); }
}
