package net.h2020.minestom.ai;

import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.player.PlayerFishEvent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.LivingEntity;
import net.minestom.server.timer.TaskSchedule;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells the bots what a fishing rod does. Polyp casts, pulls and reels; this dispatches the compat
 * {@code PlayerFishEvent} for its hook: FISHING on a cast, CAUGHT_ENTITY when it hits somebody (AIListener arms the
 * bots' combo memory with it), IN_GROUND when it lands. Hooks left out for too long are taken away.
 */
public final class FishingBridge {

    private static final long HOOK_LIFE_MS = 30_000L;

    private static final class Hook {
        final UUID owner;
        final net.minestom.server.entity.Entity bobber;
        final long castTick;
        boolean inGround;

        Hook(UUID owner, net.minestom.server.entity.Entity bobber, long castTick) {
            this.owner = owner;
            this.bobber = bobber;
            this.castTick = castTick;
        }
    }

    private static final Map<UUID, Hook> ACTIVE = new ConcurrentHashMap<UUID, Hook>();
    private static volatile boolean installed;

    private FishingBridge() { }

    public static void install() {
        if (installed) return;
        installed = true;
        // expire abandoned bobbers even if the owner never reels in or disconnects
        MinecraftServer.getSchedulerManager().buildTask(FishingBridge::expire).repeat(TaskSchedule.tick(20)).schedule();
    }

    /** True while this player has a hook out. */
    public static boolean hasHook(net.minestom.server.entity.Player p) {
        Hook hook = p == null ? null : ACTIVE.get(p.getUuid());
        return hook != null && !hook.bobber.isRemoved();
    }

    /** A player's hook was cast. */
    public static void cast(net.minestom.server.entity.Player p, net.minestom.server.entity.Entity bobber) {
        ACTIVE.put(p.getUuid(), new Hook(p.getUuid(), bobber, System.currentTimeMillis()));
        emit(p, null, PlayerFishEvent.State.FISHING);
        BotEvents.noteBridge("fishing_cast");
    }

    /** Handle a bobber hitting a living entity (called from the projectile collision bridge). */
    public static boolean caughtEntity(net.minestom.server.entity.Entity bobber, LivingEntity target) {
        if (bobber == null || target == null) return false;
        Hook hook = hookFor(bobber);
        if (hook == null) return false;
        net.minestom.server.entity.Player owner =
                MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(hook.owner);
        if (owner == null || target == owner || target.isRemoved()) return true;
        Entity compatTarget = target instanceof net.minestom.server.entity.Player tp
                ? Player.of(tp) : Entity.of(target);
        emit(owner, compatTarget, PlayerFishEvent.State.CAUGHT_ENTITY);
        BotEvents.noteBridge("fishing");
        return true;
    }

    /** Handle a bobber hitting a block: report IN_GROUND once. */
    public static boolean hitGround(net.minestom.server.entity.Entity bobber) {
        if (bobber == null) return false;
        Hook hook = hookFor(bobber);
        if (hook == null) return false;
        if (!hook.inGround) {
            hook.inGround = true;
            net.minestom.server.entity.Player owner =
                    MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(hook.owner);
            if (owner != null) emit(owner, null, PlayerFishEvent.State.IN_GROUND);
            BotEvents.noteBridge("fishing_ground");
        }
        return true;
    }

    /** Remove any hook owned by this player (disconnect / teleport / world change cleanup). */
    public static void clearFor(net.minestom.server.entity.Player p) {
        if (p != null) removeHook(p.getUuid(), true);
    }

    private static Hook hookFor(net.minestom.server.entity.Entity bobber) {
        for (Hook h : ACTIVE.values()) if (h.bobber == bobber) return h;
        return null;
    }

    private static boolean removeHook(UUID owner, boolean removeEntity) {
        Hook hook = ACTIVE.remove(owner);
        if (hook == null) return false;
        if (removeEntity) {
            try {
                if (!hook.bobber.isRemoved()) hook.bobber.remove();
            } catch (Throwable ignored) { }
        }
        return true;
    }

    private static void expire() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Hook> e : ACTIVE.entrySet()) {
            Hook h = e.getValue();
            net.minestom.server.entity.Player owner =
                    MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(e.getKey());
            if (owner == null || h.bobber.isRemoved() || now - h.castTick > HOOK_LIFE_MS) {
                ACTIVE.remove(e.getKey(), h);
                try {
                    if (!h.bobber.isRemoved()) h.bobber.remove();
                } catch (Throwable ignored) { }
            }
        }
    }

    private static void emit(net.minestom.server.entity.Player owner, Entity caught, PlayerFishEvent.State state) {
        AIListener l = BotAI.listener();
        if (l == null) return;
        Player compatOwner = Player.of(owner);
        if (compatOwner == null) return;
        try {
            l.onFish(new PlayerFishEvent(compatOwner, caught, state));
        } catch (Throwable ignored) { }
    }
}
