package net.h2020.minestom.ai;

import net.h2020.minestom.ai.compat.entity.Entity;
import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.player.PlayerFishEvent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.LivingEntity;
import net.minestom.server.entity.metadata.other.FishingHookMeta;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.timer.TaskSchedule;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minestom has no fishing-rod behaviour, so this bridge supplies the missing hook: a cast spawns a 1.8-style
 * FISHING_BOBBER projectile, a collision with a living entity dispatches the compat {@code PlayerFishEvent}
 * (CAUGHT_ENTITY) that AIListener arms bots' combo memory with, and the hooked entity gets the usual rod pull.
 * A bobber landing on a block reports IN_GROUND; reeling in removes it.
 */
public final class FishingBridge {

    private static final long HOOK_LIFE_MS = 30_000L;

    private static final class Hook {
        final UUID owner;
        final EntityProjectile bobber;
        final long castTick;
        boolean inGround;

        Hook(UUID owner, EntityProjectile bobber, long castTick) {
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
        return p != null && ACTIVE.containsKey(p.getUuid());
    }

    /** Right-click with a fishing rod: first use casts, a second use reels the bobber back in. */
    public static void onUse(net.minestom.server.entity.Player p) {
        if (p == null || p.isRemoved() || p.getInstance() == null) return;
        if (ACTIVE.containsKey(p.getUuid())) {
            reelIn(p);
        } else {
            cast(p);
        }
    }

    /** Spawn a 1.8-style bobber from the player's eyes along their look direction. */
    public static EntityProjectile cast(net.minestom.server.entity.Player p) {
        if (p == null || p.isRemoved() || p.getInstance() == null) return null;
        removeHook(p.getUuid(), true);
        Pos pos = p.getPosition();
        Vec dir = pos.direction();
        if (dir.length() < 1.0E-4) return null;
        Pos eye = new Pos(pos.x(), pos.y() + p.getEyeHeight(), pos.z(), pos.yaw(), pos.pitch());
        EntityProjectile bobber = new EntityProjectile(p, EntityType.FISHING_BOBBER);
        if (bobber.getEntityMeta() instanceof FishingHookMeta meta) {
            try {
                meta.setOwnerEntity(p);
                meta.setHookedEntity(null);
                meta.setCatchable(true);
            } catch (Throwable ignored) { }
        }
        bobber.setInstance(p.getInstance(), eye);
        bobber.setVelocity(dir.mul(1.2));
        Hook hook = new Hook(p.getUuid(), bobber, System.currentTimeMillis());
        ACTIVE.put(p.getUuid(), hook);
        emit(p, null, PlayerFishEvent.State.FISHING);
        BotEvents.noteBridge("fishing_cast");
        return bobber;
    }

    /** Reel in the active bobber, if any. */
    public static boolean reelIn(net.minestom.server.entity.Player p) {
        if (p == null) return false;
        return removeHook(p.getUuid(), true);
    }

    /** Handle a bobber hitting a living entity (called from the projectile collision bridge). */
    public static boolean caughtEntity(EntityProjectile bobber, LivingEntity target) {
        if (bobber == null || target == null) return false;
        Hook hook = hookFor(bobber);
        if (hook == null) return false;
        net.minestom.server.entity.Player owner =
                MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(hook.owner);
        removeHook(hook.owner, true);
        if (owner == null || target == owner || target.isRemoved()) return true;
        Entity compatTarget = target instanceof net.minestom.server.entity.Player tp
                ? Player.of(tp) : Entity.of(target);
        emit(owner, compatTarget, PlayerFishEvent.State.CAUGHT_ENTITY);
        BotEvents.noteBridge("fishing");
        // 1.8 rod pull: drag the hooked entity back toward the caster, with a small upward kick.
        try {
            Pos me = owner.getPosition();
            Vec to = me.asVec().sub(target.getPosition().asVec());
            Vec horizontal = new Vec(to.x(), 0, to.z());
            double len = horizontal.length();
            if (len > 1.0E-4) horizontal = horizontal.div(len);
            // Minestom velocity is per second: ~0.35 blocks/tick horizontally plus 0.12 up.
            target.setVelocity(target.getVelocity().add(horizontal.mul(7.0).withY(2.4)));
        } catch (Throwable ignored) { }
        return true;
    }

    /** Handle a bobber hitting a block: report IN_GROUND once. */
    public static boolean hitGround(EntityProjectile bobber) {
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

    private static Hook hookFor(EntityProjectile bobber) {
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

    /** True when the stack is a fishing rod (helper for event bridges). */
    public static boolean isRod(ItemStack stack) {
        return stack != null && !stack.isAir() && stack.material() == Material.FISHING_ROD;
    }
}
