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

    private BotEvents() {}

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
    }
}
