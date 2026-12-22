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
    private static final java.util.Map<java.util.UUID, net.minestom.server.instance.Instance> LAST_INSTANCE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, java.util.concurrent.atomic.AtomicInteger> BRIDGE_COUNTS =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static void count(String key) {
        BRIDGE_COUNTS.computeIfAbsent(key, k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
    }

    /** Increment a bridge counter from a helper outside this class (e.g. FishingBridge). */
    public static void noteBridge(String key) { count(key); }

    /** Count of Minestom event bridges that reached the AIListener for a key (pickup/inv/launch/explode/eat/bow/teleport/world/fishing). */
    public static int bridgeCount(String key) {
        java.util.concurrent.atomic.AtomicInteger n = BRIDGE_COUNTS.get(key);
        return n == null ? 0 : n.get();
    }

    private BotEvents() {}

    private static boolean trackInstance(net.minestom.server.entity.Player p,
                                         net.minestom.server.instance.Instance inst, boolean notify) {
        if (p == null || inst == null) return false;
        net.minestom.server.instance.Instance prev = LAST_INSTANCE.put(p.getUuid(), inst);
        return notify && prev != null && prev != inst;
    }

    private static boolean evMenu(net.minestom.server.inventory.AbstractInventory inv) {
        if (!(inv instanceof net.minestom.server.inventory.Inventory mi)) return false;
        try {
            return net.h2020.minestom.ShopMenu.pageOf(mi) != null
                    || net.h2020.minestom.UpgradeShopMenu.isMenu(mi);
        } catch (Throwable t) { return false; }
    }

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
            LAST_INSTANCE.remove(e.getPlayer().getUuid());
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onQuit(new PlayerQuitEvent(Player.of(e.getPlayer()))); } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerSpawnEvent.class, e -> {
            trackInstance(e.getPlayer(), e.getSpawnInstance(), false);
            if (!e.isFirstSpawn()) return;
            AIListener l = BotAI.listener();
            if (l == null) return;
            try { l.onJoin(new PlayerJoinEvent(Player.of(e.getPlayer()))); } catch (Throwable ignored) { }
        });

        // pickup: enemy gem pickups feed the BedwarsBrain scout memory and PlayerStats
        events.addListener(net.minestom.server.event.item.PickupItemEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            if (!(e.getLivingEntity() instanceof net.minestom.server.entity.Player picker)) return;
            try {
                net.h2020.minestom.ai.compat.entity.Item it = new net.h2020.minestom.ai.compat.entity.Item(
                        net.h2020.minestom.ai.compat.inventory.ItemStack.fromMinestom(e.getItemStack()));
                l.onPickup(new net.h2020.minestom.ai.compat.event.player.PlayerPickupItemEvent(
                        Player.of(picker), it));
                count("pickup");
            } catch (Throwable ignored) { }
        });
        // inventory open: a real player opening a shop/upgrades menu is a ShopWatch label
        events.addListener(net.minestom.server.event.inventory.InventoryOpenEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            try {
                net.minestom.server.inventory.AbstractInventory inv = e.getInventory();
                boolean menu = evMenu(inv);
                if (!menu) return;
                net.h2020.minestom.ai.compat.inventory.Inventory ci =
                        new net.h2020.minestom.ai.compat.inventory.Inventory(inv.getSize());
                ci.setHolder(new net.h2020.minestom.ai.api.gui.Menu());
                l.onShopOpen(new net.h2020.minestom.ai.compat.event.inventory.InventoryOpenEvent(
                        Player.of(e.getPlayer()), ci));
                count("inventory");
            } catch (Throwable ignored) { }
        });
        // projectile launch: ender pearl throw sound for the bots' sound perception
        events.addListener(net.minestom.server.event.entity.EntitySpawnEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            if (!(e.getEntity() instanceof net.minestom.server.entity.EntityProjectile raw)) return;
            if (raw.getEntityType() != net.minestom.server.entity.EntityType.ENDER_PEARL) return;
            try {
                net.h2020.minestom.ai.compat.entity.EnderPearl pearl =
                        new net.h2020.minestom.ai.compat.entity.EnderPearl(raw);
                Object sh = raw.getShooter();
                if (sh instanceof net.minestom.server.entity.Player sp) pearl.setShooter(Player.of(sp));
                l.onLaunch(new net.h2020.minestom.ai.compat.event.entity.ProjectileLaunchEvent(pearl));
                count("projectile");
            } catch (Throwable ignored) { }
        });
        // bow shot: Minestom's EntityShootEvent (arrow spawned from a drawn bow)
        events.addListener(net.minestom.server.event.entity.EntityShootEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null || !(e.getEntity() instanceof net.minestom.server.entity.Player)) return;
            try {
                l.onBow(new net.h2020.minestom.ai.compat.event.entity.EntityShootBowEvent(
                        Player.of(e.getEntity())));
                count("bow");
            } catch (Throwable ignored) { }
        });
        // explosion: Polyp's explosion event carries the centre; bots hear it
        events.addListener(io.github.term4.polyp.api.event.explosion.ExplosionEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null || e.instance() == null) return;
            try {
                net.h2020.minestom.ai.compat.Location at = new net.h2020.minestom.ai.compat.Location(
                        World.of(e.instance()), e.center().x(), e.center().y(), e.center().z());
                l.onExplode(new net.h2020.minestom.ai.compat.event.entity.EntityExplodeEvent(at));
                count("explode");
            } catch (Throwable ignored) { }
        });
        // item consume: finish-use covers real clients, use-item covers bot fast consumables
        events.addListener(net.minestom.server.event.item.PlayerFinishItemUseEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            try {
                l.onEat(new net.h2020.minestom.ai.compat.event.player.PlayerItemConsumeEvent(
                        Player.of(e.getPlayer()),
                        net.h2020.minestom.ai.compat.inventory.ItemStack.fromMinestom(e.getItemStack())));
                count("eat");
            } catch (Throwable ignored) { }
        });
        events.addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (l == null) return;
            net.minestom.server.item.Material m = e.getItemStack().material();
            if (m != net.minestom.server.item.Material.GOLDEN_APPLE
                    && m != net.minestom.server.item.Material.POTION
                    && m != net.minestom.server.item.Material.SPLASH_POTION) return;
            try {
                l.onEat(new net.h2020.minestom.ai.compat.event.player.PlayerItemConsumeEvent(
                        Player.of(e.getPlayer()),
                        net.h2020.minestom.ai.compat.inventory.ItemStack.fromMinestom(e.getItemStack())));
                count("eat");
            } catch (Throwable ignored) { }
        });
        // teleport / world change: reconcile and notify brains (large teleports reset nav; world changes re-home)
        events.addListener(net.minestom.server.event.entity.EntityTeleportEvent.class, e -> {
            AIListener l = BotAI.listener();
            if (!(e.getEntity() instanceof net.minestom.server.entity.Player tp)) return;
            // a teleport/world change drops any fishing bobber still out
            FishingBridge.clearFor(tp);
            if (l == null) return;
            try {
                net.h2020.minestom.ai.compat.entity.Player cp = Player.of(tp);
                if (cp == null) return;
                net.h2020.minestom.ai.compat.Location from = cp.getLocation();
                net.h2020.minestom.ai.compat.Location to = new net.h2020.minestom.ai.compat.Location(
                        World.of(tp.getInstance()), e.getNewPosition().x(), e.getNewPosition().y(),
                        e.getNewPosition().z(), e.getNewPosition().yaw(), e.getNewPosition().pitch());
                l.onTeleport(new net.h2020.minestom.ai.compat.event.player.PlayerTeleportEvent(cp, from, to));
                count("teleport");
            } catch (Throwable ignored) { }
        });
        // fishing rod: cast/reel dispatches PlayerFishEvent; bobber hits bridge CAUGHT_ENTITY / IN_GROUND
        events.addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, e -> {
            if (!FishingBridge.isRod(e.getItemStack())) return;
            FishingBridge.onUse(e.getPlayer());
        });
        events.addListener(net.minestom.server.event.player.PlayerUseItemOnBlockEvent.class, e -> {
            if (!FishingBridge.isRod(e.getItemStack())) return;
            FishingBridge.onUse(e.getPlayer());
        });
        events.addListener(net.minestom.server.event.entity.projectile.ProjectileCollideWithEntityEvent.class, e -> {
            if (!(e.getEntity() instanceof net.minestom.server.entity.EntityProjectile bobber)) return;
            if (!(e.getTarget() instanceof net.minestom.server.entity.LivingEntity target)) return;
            if (FishingBridge.caughtEntity(bobber, target)) e.setCancelled(true);
        });
        events.addListener(net.minestom.server.event.entity.projectile.ProjectileCollideWithBlockEvent.class, e -> {
            if (!(e.getEntity() instanceof net.minestom.server.entity.EntityProjectile bobber)) return;
            FishingBridge.hitGround(bobber);
        });
        events.addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, e -> {
            FishingBridge.clearFor(e.getPlayer());
        });
        FishingBridge.install();
        events.addListener(net.minestom.server.event.instance.AddEntityToInstanceEvent.class, e -> {
            if (!(e.getEntity() instanceof net.minestom.server.entity.Player p)) return;
            FishingBridge.clearFor(p);
            if (trackInstance(p, e.getInstance(), true)) {
                AIListener l = BotAI.listener();
                if (l == null) return;
                try {
                    l.onWorld(new net.h2020.minestom.ai.compat.event.player.PlayerChangedWorldEvent(Player.of(p)));
                    count("world");
                } catch (Throwable ignored) { }
            }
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
