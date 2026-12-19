package net.h2020.minestom.ai;

import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.block.Block;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.block.BlockBreakEvent;
import net.h2020.minestom.ai.compat.event.block.BlockPlaceEvent;
import net.h2020.minestom.ai.compat.event.entity.EntityDamageByEntityEvent;
import net.h2020.minestom.ai.compat.event.entity.EntityDamageEvent;
import net.h2020.minestom.ai.compat.event.player.AsyncPlayerChatEvent;
import net.h2020.minestom.ai.compat.event.player.PlayerAnimationEvent;
import net.h2020.minestom.ai.compat.event.player.PlayerJoinEvent;
import net.h2020.minestom.ai.compat.event.player.PlayerQuitEvent;
import net.h2020.minestom.ai.compat.event.player.PlayerRespawnEvent;
import net.h2020.minestom.ai.inv.Items;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.event.GlobalEventHandler;

/** Bridges Minestom server events into the ported AIListener's handlers. */
public final class BotEvents {

    private static final java.util.concurrent.atomic.AtomicInteger BRIDGED_KILLS =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger BRIDGED_STATES =
            new java.util.concurrent.atomic.AtomicInteger();
    private static volatile Object lastBridgedKillGame;

    private BotEvents() {}

    /** Counts of shared GameEvents translated into the bot AI's event copy (selftest instrumentation). */
    public static int bridgedKills() { return BRIDGED_KILLS.get(); }
    public static int bridgedStates() { return BRIDGED_STATES.get(); }
    public static Object lastBridgedKillGame() { return lastBridgedKillGame; }

    private static net.h2020.minestom.ai.api.game.GameState aiState(
            net.h2020.api.game.GameState s) {
        if (s == null) return null;
        try { return net.h2020.minestom.ai.api.game.GameState.valueOf(s.name()); }
        catch (Throwable e) { return net.h2020.minestom.ai.api.game.GameState.WAITING; }
    }

    public static void install(GlobalEventHandler events) {
        events.addListener(net.minestom.server.event.player.PlayerBlockPlaceEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            World w = World.of(e.getInstance());
            BlockVec pos = e.getBlockPosition();
            Block b = new Block(w, pos.blockX(), pos.blockY(), pos.blockZ());
            try { l.onPlace(new BlockPlaceEvent(Player.of(e.getPlayer()), b)); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerBlockBreakEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            World w = World.of(e.getInstance());
            BlockVec pos = e.getBlockPosition();
            Block b = new Block(w, pos.blockX(), pos.blockY(), pos.blockZ());
            try { l.onBreak(new BlockBreakEvent(Player.of(e.getPlayer()), b)); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.entity.EntityAttackEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            if (!(e.getEntity() instanceof net.minestom.server.entity.Player attacker)) return;
            if (!(e.getTarget() instanceof net.minestom.server.entity.Player victim)) return;
            Player ap = Player.of(attacker);
            Player vp = Player.of(victim);
            double dmg = 1;
            if (ap != null && ap.getItemInHand() != null) dmg = Math.min(8, Math.max(1, Items.meleeValue(ap.getItemInHand())));
            try { l.onDamage(new EntityDamageByEntityEvent(ap, vp, dmg)); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.entity.EntityDamageEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            if (!(e.getEntity() instanceof net.minestom.server.entity.Player victim)) return;
            EntityDamageEvent compat = new EntityDamageEvent(Player.of(victim), EntityDamageEvent.DamageCause.CUSTOM, 1);
            try { l.onAnyDamage(compat); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerChatEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onChat(new AsyncPlayerChatEvent(Player.of(e.getPlayer()), e.getRawMessage())); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerHandAnimationEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onSwing(new PlayerAnimationEvent(Player.of(e.getPlayer()))); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerRespawnEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onRespawn(new PlayerRespawnEvent(Player.of(e.getPlayer()), null)); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onQuit(new PlayerQuitEvent(Player.of(e.getPlayer()))); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerSpawnEvent.class, e -> {
            if (!e.isFirstSpawn()) return;
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onJoin(new PlayerJoinEvent(Player.of(e.getPlayer()))); } catch (Throwable ignored) { }
        });

        // shared GameEvents -> the bot AI's own event copy (kills and state changes)
        net.h2020.api.game.events.GameEvents.register(
                net.h2020.api.game.events.GameKillEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            net.h2020.minestom.ai.api.game.Game ag = net.h2020.minestom.AiGames.forShared(e.game());
            if (ag == null) return;
            try {
                l.onKill(new net.h2020.minestom.ai.api.game.events.GameKillEvent(ag,
                        Player.of(e.victim()), Player.of(e.killer()), e.finalKill()));
                lastBridgedKillGame = ag;
                BRIDGED_KILLS.incrementAndGet();
            } catch (Throwable ignored) { }
        });
        net.h2020.api.game.events.GameEvents.register(
                net.h2020.api.game.events.GameStateChangeEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            net.h2020.minestom.ai.api.game.Game ag = net.h2020.minestom.AiGames.forShared(e.game());
            if (ag == null) return;
            try {
                l.onState(new net.h2020.minestom.ai.api.game.events.GameStateChangeEvent(ag,
                        aiState(e.from()), aiState(e.to())));
                BRIDGED_STATES.incrementAndGet();
            } catch (Throwable ignored) { }
        });
    }
}
