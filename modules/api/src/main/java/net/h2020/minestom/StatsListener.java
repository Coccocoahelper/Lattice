package net.h2020.minestom;

import net.h2020.api.game.Game;
import net.h2020.api.game.GameFamily;
import net.h2020.api.game.GameState;
import net.h2020.api.game.events.GameBedBreakEvent;
import net.h2020.api.game.events.GameEvents;
import net.h2020.api.game.events.GameKillEvent;
import net.h2020.api.game.events.GameStateChangeEvent;
import net.minestom.server.entity.Player;
import net.minestom.server.item.Material;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps profiles moving from the shared game events, ported from main's {@code StatsListener}: kills, final
 * kills, bed breaks, wins, coins, Bed Wars XP and the diamond/emerald pickup drip. Games emit events instead of
 * writing profile counters themselves.
 */
public final class StatsListener {

    private StatsListener() { }

    public static void install() {
        GameEvents.register(GameKillEvent.class, StatsListener::onKill);
        GameEvents.register(GameBedBreakEvent.class, StatsListener::onBed);
        GameEvents.register(GameStateChangeEvent.class, StatsListener::onState);
        ItemPickupHook.set(StatsListener::onPickup);
    }

    static void onKill(GameKillEvent e) {
        if (e.game() == null) return;
        boolean bedwars = e.game().type().family() == GameFamily.BEDWARS;
        if (bedwars && e.victim() != null) {
            Profiles.Profile vd = Profiles.get(e.victim());
            vd.recordBwDeath(e.game().type().id(), e.finalKill());
            Profiles.save();
        }
        Player k = e.killer();
        if (k == null || k.equals(e.victim())) return;
        Profiles.Profile d = Profiles.get(k);
        if (bedwars) {
            d.recordBwKill(e.game().type().id(), e.finalKill());
            if (e.finalKill()) { d.bwCoins += 20; d.addBedwarsExp(10); }
            else { d.bwCoins += 10; d.addBedwarsExp(5); }
        } else if (e.game().type().family() == GameFamily.SKYWARS) {
            d.swKills++;
            d.swCoins += e.game().type().insane() ? 25 : 10;
            d.swTokens += e.finalKill() ? 12 : 5;
            d.addSkywarsExp(2);
        } else {
            return;
        }
        d.addNetworkExp(e.finalKill() ? 50 : 15);
        Profiles.save();
    }

    static void onBed(GameBedBreakEvent e) {
        Player k = e.breaker();
        if (k == null || e.game() == null) return;
        if (e.game().type().family() != GameFamily.BEDWARS) return;
        String modeId = e.game().type().id();
        Profiles.Profile d = Profiles.get(k);
        d.recordBwBedBreak(modeId);
        d.bwCoins += 20;
        d.addBedwarsExp(15);
        // the owning team's players take a bed loss
        String owner = e.owner() == null ? null : String.valueOf(e.owner());
        if (owner != null) {
            for (Player p : e.game().players()) {
                try {
                    Object t = e.game().teamOf(p);
                    if (t != null && t instanceof net.h2020.api.game.GameTeam gt)
                        if (gt.color().name().equalsIgnoreCase(owner)) Profiles.get(p).recordBwBedLost(modeId);
                } catch (Throwable ignored) { }
            }
        }
        Profiles.save();
    }

    static void onState(GameStateChangeEvent e) {
        if (e.to() != GameState.ENDING || e.from() != GameState.PLAYING) return;
        Game g = e.game();
        if (g == null) return;
        List<Player> alive = g.alivePlayers();
        Set<Object> teams = new HashSet<Object>();
        for (Player p : alive) {
            Object t = null;
            try { t = g.teamOf(p); } catch (Throwable ignored) { }
            teams.add(t == null ? p.getUuid() : t);
        }
        if (teams.size() != 1) return;
        if (g.type().family() == GameFamily.BEDWARS) {
            String modeId = g.type().id();
            Object winTeam = alive.isEmpty() ? null : g.teamOf(alive.get(0));
            for (Player p : g.players()) {
                Profiles.Profile d = Profiles.get(p);
                Object t = null;
                try { t = g.teamOf(p); } catch (Throwable ignored) { }
                boolean won = winTeam != null && (t == winTeam || winTeam.equals(t));
                if (won) {
                    d.recordBwWin(modeId);
                    d.bwCoins += 100;
                    d.addBedwarsExp(Profiles.bedwarsWinExp(g.type().teamSize()));
                    if (Math.random() < 0.15) d.bwLootChests++;
                    d.addNetworkExp(250);
                } else {
                    d.recordBwLoss(modeId);
                }
            }
            Profiles.save();
            return;
        }
        if (g.type().family() != GameFamily.SKYWARS) return;
        for (Player p : alive) {
            Profiles.Profile d = Profiles.get(p);
            d.swWins++;
            d.swCoins += g.type().insane() ? 100 : 50;
            d.swTokens += g.type().insane() ? 60 : 30;
            d.addSkywarsExp(10);
            d.addNetworkExp(250);
            Profiles.save();
        }
    }

    /** A Bed Wars generator pickup: +2 XP for a diamond, +3 for an emerald, as on Hypixel. */
    public static void onPickup(Player p, Material m, Object runningGame) {
        if (p == null || m == null || runningGame == null) return;
        String family = runningGame instanceof LatticeGame game ? game.family() : "";
        if (!GameFamily.BEDWARS.name().equalsIgnoreCase(family)) return;
        int xp = m == Material.DIAMOND ? 2 : m == Material.EMERALD ? 3 : 0;
        if (xp == 0) return;
        Profiles.Profile d = Profiles.get(p);
        d.addBedwarsExp(xp);
        Profiles.save();
    }
}
