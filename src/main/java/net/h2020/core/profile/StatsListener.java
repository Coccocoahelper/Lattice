package net.h2020.core.profile;

import net.h2020.api.game.Game;
import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameState;
import net.h2020.api.game.events.GameKillEvent;
import net.h2020.api.game.events.GameStateChangeEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPickupItemEvent;

/** Keeps the lobby scoreboard stats moving: kills, final kills, wins, coins, Bed Wars XP, SkyWars progress. */
public final class StatsListener implements Listener {
    private final ProfileServiceImpl profiles;

    public StatsListener(ProfileServiceImpl profiles) { this.profiles = profiles; }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(GameKillEvent e) {
        Player k = e.killer();
        if (k == null || k.equals(e.victim()) || e.game() == null) return;
        ProfileData d = profiles.data(k);
        if (e.game().type().family() == GameFamily.BEDWARS) {
            d.bwKills++;
            if (e.finalKill()) { d.bwFinalKills++; d.bwCoins += 20; d.addBedwarsExp(10); }
            else { d.bwCoins += 10; d.addBedwarsExp(5); }
        } else {
            d.swKills++;
            d.swCoins += e.game().type().insane() ? 25 : 10;
            // tokens were only ever randomised at creation and never awarded, so that counter never moved
            d.swTokens += e.finalKill() ? 12 : 5;
            addSkywarsExp(d, 2);
        }
        d.addNetworkExp(e.finalKill() ? 50 : 15);
        profiles.statsChanged(k);
    }

    /**
     * Picking a diamond or emerald out of a generator pays XP, as it does on Hypixel: +2 for a diamond, +3 for
     * an emerald. These are small on their own but they are the steady drip that makes a long game worth
     * playing, and they were the two rows of Hypixel's table the server had no source for at all.
     *
     * <p>Matched on the item the player picked up rather than on generator bookkeeping, because a diamond is a
     * diamond however it reached the floor. Bots are skipped for the same reason as everywhere else.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPickup(PlayerPickupItemEvent e) {
        if (e.isCancelled()) return;
        Player p = e.getPlayer();
        Game g = profiles.gameOf(p);
        if (g == null || g.type().family() != GameFamily.BEDWARS) return;
        int id = e.getItem().getItemStack().getTypeId();
        int xp = id == 264 ? 2 : id == 388 ? 3 : 0;      // diamond, emerald
        if (xp == 0) return;
        ProfileData d = profiles.data(p);
        d.addBedwarsExp(xp);
        profiles.statsChanged(p);
    }

    /** A bed destroyed: the lifetime count lives on the profile, not just in the match summary. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBed(net.h2020.api.game.events.GameBedBreakEvent e) {
        Player k = e.breaker();
        if (k == null || e.game() == null) return;
        if (e.game().type().family() != GameFamily.BEDWARS) return;
        ProfileData d = profiles.data(k);
        d.bwBedsBroken++;
        d.bwCoins += 20;
        d.addBedwarsExp(15);
        profiles.statsChanged(k);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onState(GameStateChangeEvent e) {
        if (e.to() != GameState.ENDING || e.from() != GameState.PLAYING) return;
        Game g = e.game();
        if (g == null) return;
        // only a real win counts: every survivor on one team (draws, time-outs and forced shutdowns award nothing)
        java.util.List<Player> alive = g.alivePlayers();
        java.util.Set<Object> teams = new java.util.HashSet<>();
        for (Player p : alive) {
            Object t = null;
            try { t = g.teamOf(p); } catch (Throwable ignored) {}
            teams.add(t == null ? p.getUniqueId() : t);
        }
        if (teams.size() != 1) return;
        for (Player p : alive) {
            ProfileData d = profiles.data(p);
            if (g.type().family() == GameFamily.BEDWARS) {
                d.bwWins++;
                d.bwCoins += 100;
                // Hypixel pays a win by mode, not a flat rate: solo/doubles 100 XP, 3s and 4s 50, 4v4 25
                d.addBedwarsExp(net.h2020.core.HypixelFormat.bedwarsWinExp(g.type().teamSize()));
                if (Math.random() < 0.15) d.bwLootChests++;
            } else {
                d.swWins++;
                d.swCoins += g.type().insane() ? 100 : 50;
                d.swTokens += g.type().insane() ? 60 : 30;
                addSkywarsExp(d, 10);
            }
            d.addNetworkExp(250);
            profiles.statsChanged(p);
        }
    }

    /**
     * SkyWars XP, using Hypixel's own awards: +2 a kill, +10 a win.
     *
     * <p>The previous version counted a made-up "percentage" toward the next level - a progress bar with no
     * relation to anything on Hypixel, where a level costs a specific amount of XP (10 for level 2, rising to
     * 5,000 from level 20). XP is now accumulated as a total and the level is derived from it.
     */
    private static void addSkywarsExp(ProfileData d, int xp) {
        d.swExp += Math.max(0, xp);
        d.swLevel = Math.max(1, net.h2020.core.HypixelFormat.skywarsLevelForExp(d.swExp));
        d.swExpProgressPct = (int) Math.round(100.0
                * net.h2020.core.HypixelFormat.skywarsProgressInto(d.swExp)
                / Math.max(1, net.h2020.core.HypixelFormat.skywarsExpForLevel(d.swLevel)));
    }
}
