package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.client.play.ClientPlayerActionPacket;
import net.minestom.server.network.packet.client.play.ClientUseItemPacket;
import net.minestom.server.network.player.GameProfile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Throws and shoots everything that flies, as a client's packets do, at the ground, into the void, at the sky and at a
 * player, and prints how long each one stays: {@code -Dlattice.projectiletest=true -Dlattice.manualticks=true}.
 */
final class ProjectileTest {

    /** After this many ticks something that flies has to be gone; arrows lie in the ground for a minute. */
    private static final int MOST = 420, MOST_ARROW = 1300;

    private ProjectileTest() { }

    static boolean run(MapCatalog catalog) {
        if (!Boolean.getBoolean("lattice.projectiletest")) return false;
        int bad = 0;
        for (String map : new String[]{"skywars/Aegis", "bedwars/Airshow"}) {
            MapInfo info = catalog.resolve(map);
            for (Material item : new Material[]{Material.SNOWBALL, Material.EGG, Material.ENDER_PEARL, Material.BOW,
                    Material.FIRE_CHARGE, Material.SPLASH_POTION, Material.FISHING_ROD})
                for (String aim : new String[]{"ground", "void", "sky", "player"}) bad += shoot(info, item, aim) ? 0 : 1;
        }
        bad += bowDuel(catalog.resolve("duels/Fractal")) ? 0 : 1;
        System.out.println("[projectile] " + (bad == 0 ? "PASSED" : "FAILED: " + bad));
        return true;
    }

    private static Player player(String name, Arena arena, Pos at) {
        Player p = new Player(new FakeConnection(), new GameProfile(UUID.randomUUID(), name));
        MinecraftServerPlayers.trackBot(p);
        p.setInstance(arena.instance(), at).join();
        return p;
    }

    private static boolean shoot(MapInfo map, Material item, String aim) {
        Arena arena = new Arena(map, MinecraftServer.getInstanceManager().createInstanceContainer(),
                Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        LatticeGame game = map.family().equals("SKYWARS") ? new SkywarsGame(arena) : new BedwarsGame(arena);
        Player thrower = player("Thrower", arena, new Pos(0, 100, 0)), target = player("Target", arena, new Pos(0, 100, 0));
        game.addPlayer(thrower);
        game.addPlayer(target);
        for (int i = 0; i < 40; i++) BotGameTrace.step();
        if (game instanceof SkywarsGame sw) sw.forceStart(); else ((BedwarsGame) game).forceStart();
        for (int i = 0; i < 5; i++) BotGameTrace.step();
        // both on one small platform over the middle, clear of the map
        int y = 200;
        for (int x = -3; x <= 9; x++) for (int z = -3; z <= 3; z++) arena.instance().setBlock(x, y - 1, z, net.minestom.server.instance.block.Block.STONE);
        float pitch = switch (aim) { case "ground" -> 50f; case "sky" -> -89f; case "void" -> -20f; default -> 5f; };
        float yaw = aim.equals("void") ? 90f : -90f;
        thrower.setGameMode(GameMode.SURVIVAL);
        thrower.teleport(new Pos(0.5, y, 0.5, yaw, pitch)).join();
        target.teleport(new Pos(6.5, y, aim.equals("player") ? 0.5 : 3.5, 90f, 0f)).join();
        for (int i = 0; i < 10; i++) BotGameTrace.step();
        Map<Entity, int[]> flying = new java.util.concurrent.ConcurrentHashMap<>();
        net.minestom.server.event.EventListener<net.minestom.server.event.entity.EntitySpawnEvent> seen =
                net.minestom.server.event.EventListener.of(net.minestom.server.event.entity.EntitySpawnEvent.class, e -> {
                    if (e.getInstance() == arena.instance() && flies(e.getEntity().getEntityType()))
                        flying.putIfAbsent(e.getEntity(), new int[]{-1});
                });
        MinecraftServer.getGlobalEventHandler().addListener(seen);
        thrower.getInventory().clear();
        thrower.setHeldItemSlot((byte) 0);
        thrower.getInventory().setItemStack(0, ItemStack.of(item, item == Material.BOW || item == Material.FISHING_ROD ? 1 : 2));
        if (item == Material.BOW) thrower.getInventory().setItemStack(9, ItemStack.of(Material.ARROW, 8));
        net.minestom.server.listener.UseItemListener.useItemListener(new ClientUseItemPacket(PlayerHand.MAIN, 0, yaw, pitch), thrower);
        for (int i = 0; i < (item == Material.BOW ? 25 : 0); i++) BotGameTrace.step();
        if (item == Material.BOW)
            net.minestom.server.listener.PlayerActionListener.playerActionListener(new ClientPlayerActionPacket(ClientPlayerActionPacket.Status.UPDATE_ITEM_STATE, BlockVec.ZERO, BlockFace.BOTTOM, 1), thrower);
        int limit = item == Material.BOW ? MOST_ARROW : MOST;
        int stillThere = 0;
        for (int tick = 0; tick <= limit; tick++) {
            BotGameTrace.step();
            stillThere = 0;
            for (Map.Entry<Entity, int[]> e : flying.entrySet()) {
                if (e.getValue()[0] >= 0) continue;
                if (e.getKey().isRemoved()) e.getValue()[0] = tick; else stillThere++;
            }
            if (tick > 5 && stillThere == 0) break;
        }
        MinecraftServer.getGlobalEventHandler().removeListener(seen);
        List<String> all = new ArrayList<>();
        flying.forEach((e, t) -> all.add(e.getEntityType().key().value() + (t[0] < 0 ? " STILL THERE at " + e.getPosition().blockX() + " " + e.getPosition().blockY() + " " + e.getPosition().blockZ() : " gone after " + t[0])
                + " (" + e.getClass().getSimpleName() + ")"));
        int expected = 1;
        // a cast rod keeps its hook until it is pulled in or too far away
        boolean ok = (stillThere == 0 || item == Material.FISHING_ROD && !aim.equals("void")) && flying.size() == expected;
        Pos end = thrower.getPosition();
        double moved = end.distance(new Pos(0.5, y, 0.5));
        // a pearl takes its thrower along, once; it is used up like everything that is thrown
        if (item == Material.ENDER_PEARL && !aim.equals("void")) ok &= moved > 0.8 && end.y() > y - 1;
        if (item != Material.BOW && item != Material.FISHING_ROD && expected == 1)
            ok &= thrower.getInventory().getItemStack(0).amount() == 1;
        System.out.println("[projectile] " + (ok ? "ok     " : "NOT OK ") + map.family() + " " + item.key().value() + " at " + aim + ": " + all
                + (item == Material.ENDER_PEARL ? " thrower moved " + Math.round(moved * 10) / 10.0 : ""));
        game.shutdown();
        thrower.remove();
        target.remove();
        MinecraftServer.getInstanceManager().unregisterInstance(arena.instance());
        return ok;
    }

    /** Bow duel: an arrow costs health, a blow with the bow does not; with the sword of Classic the blow does. */
    private static boolean bowDuel(MapInfo map) {
        boolean ok = true;
        for (String mode : new String[]{"duels_bow", "duels_classic"}) {
            DuelsGame game = (DuelsGame) GameStart.create(Games.current(), map, GameModes.byId(mode));
            Player one = player("Thrower", game.arena(), new Pos(0, 100, 0)), two = player("Target", game.arena(), new Pos(0, 100, 0));
            game.addPlayer(one);
            game.addPlayer(two);
            for (int i = 0; i < 20; i++) BotGameTrace.step();
            if (game.state() != DuelsGame.State.PLAYING) game.forceStart();
            for (int i = 0; i < 20; i++) BotGameTrace.step();
            Pos at = game.spawnA();
            one.teleport(at.withView(-90f, 0f)).join();
            two.teleport(at.add(2.5, 0, 0).withView(90f, 0f)).join();
            for (int i = 0; i < 30; i++) BotGameTrace.step();
            float before = two.getHealth();
            net.minestom.server.listener.UseEntityListener.attackEntityListener(new net.minestom.server.network.packet.client.play.ClientAttackPacket(two.getEntityId()), one);
            for (int i = 0; i < 5; i++) BotGameTrace.step();
            float blow = before - two.getHealth();
            for (int i = 0; i < 30; i++) BotGameTrace.step();
            two.teleport(at.add(6, 0, 0).withView(90f, 0f)).join();
            for (int i = 0; i < 5; i++) BotGameTrace.step();
            before = two.getHealth();
            byte slot = 0;
            for (byte i = 0; i < 9; i++) if (one.getInventory().getItemStack(i).material() == Material.BOW) slot = i;
            one.setHeldItemSlot(slot);
            net.minestom.server.listener.UseItemListener.useItemListener(new ClientUseItemPacket(PlayerHand.MAIN, 0, -90f, 0f), one);
            for (int i = 0; i < 25; i++) BotGameTrace.step();
            net.minestom.server.listener.PlayerActionListener.playerActionListener(new ClientPlayerActionPacket(ClientPlayerActionPacket.Status.UPDATE_ITEM_STATE, BlockVec.ZERO, BlockFace.BOTTOM, 1), one);
            for (int i = 0; i < 20; i++) BotGameTrace.step();
            float arrow = before - two.getHealth();
            boolean good = arrow > 0 && (blow > 0) == mode.equals("duels_classic")
                    && two.getLastDamageSource().getType().equals(net.minestom.server.entity.damage.DamageType.ARROW);
            ok &= good;
            System.out.println("[projectile] " + (good ? "ok     " : "NOT OK ") + mode + ": a blow costs " + blow + " health, an arrow " + arrow);
            game.stop();
            one.remove();
            two.remove();
            for (int i = 0; i < 5; i++) BotGameTrace.step();
        }
        return ok;
    }

    private static boolean flies(EntityType t) {
        return t == EntityType.SNOWBALL || t == EntityType.EGG || t == EntityType.ENDER_PEARL || t == EntityType.ARROW || t == EntityType.FIREBALL
                || t == EntityType.SPLASH_POTION || t == EntityType.FISHING_BOBBER || t == EntityType.SMALL_FIREBALL;
    }
}
