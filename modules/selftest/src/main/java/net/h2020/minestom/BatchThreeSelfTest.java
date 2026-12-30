package net.h2020.minestom;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandManager;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.ConsoleSender;
import net.minestom.server.command.builder.CommandResult;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityProjectile;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventDispatcher;
import net.minestom.server.event.entity.EntityShootEvent;
import net.minestom.server.event.entity.EntitySpawnEvent;
import net.minestom.server.event.inventory.InventoryOpenEvent;
import net.minestom.server.event.item.PlayerFinishItemUseEvent;
import net.minestom.server.event.player.PlayerUseItemOnBlockEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.SystemChatPacket;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;
import net.minestom.server.potion.PotionEffect;
import net.minestom.server.potion.PotionType;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Self-tests for batch 3: bot parity (AIListener bridges, subcommands, config, churn) and gameplay gaps. */
final class BatchThreeSelfTest {

    private BatchThreeSelfTest() { }

    static void run(MapCatalog catalog, CommandManager cm, ConsoleSender console) {
        botParity(catalog, cm, console);
        botConfigAndChurn(cm);
        gameplay(catalog);
    }

    private static Arena arena(MapInfo map) {
        return new Arena(map, MinecraftServer.getInstanceManager().createInstanceContainer(),
                Path.of(System.getProperty("lattice.slime", "slime_worlds")));
    }

    private static final class CapConn extends PlayerConnection {
        final List<SendablePacket> packets = new java.util.concurrent.CopyOnWriteArrayList<SendablePacket>();
        @Override public void sendPacket(SendablePacket packet) { packets.add(packet); }
        @Override public SocketAddress getRemoteAddress() { return new InetSocketAddress("127.0.0.1", 0); }
    }

    private static String chatText(CapConn cap) {
        StringBuilder sb = new StringBuilder();
        for (SendablePacket pkt : cap.packets) {
            if (pkt instanceof SystemChatPacket sc)
                sb.append(LegacyComponentSerializer.legacySection().serialize(sc.message())).append('\n');
        }
        return sb.toString();
    }

    private static Player rawPlayer(String name, CapConn cap, Instance inst, Pos at, boolean track) {
        Player p = new Player(cap, new GameProfile(UUID.randomUUID(), name));
        if (track) MinecraftServerPlayers.trackBot(p);
        p.setInstance(inst, at).join();
        if (p.getInstance() != inst) p.setInstance(inst, at).join();
        return p;
    }

    private static boolean waitInstance(Player p, Instance target, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (p.getInstance() == target) return true;
            try { Thread.sleep(10); } catch (InterruptedException ignored) { return p.getInstance() == target; }
        }
        return p.getInstance() == target;
    }

    /** Right-click with a rod as a client's packet does it; the hook that is out afterwards, or null. */
    private static Entity castRod(Bot b) {
        b.entity().setItemInMainHand(ItemStack.of(Material.FISHING_ROD));
        castAgain(b);
        for (Entity e : b.entity().getInstance().getEntities())
            if (e instanceof io.github.term4.polyp.mechanics.projectile.entities.FishingBobberEntity hook
                    && hook.getShooter() == b.entity()) return e;
        return null;
    }

    /** One more right-click with it: casts, or pulls the hook in. True when a hook is out afterwards. */
    private static boolean castAgain(Bot b) {
        EventDispatcher.call(new net.minestom.server.event.player.PlayerUseItemEvent(b.entity(),
                net.minestom.server.entity.PlayerHand.MAIN, b.entity().getItemInMainHand(), 0));
        return net.h2020.minestom.ai.FishingBridge.hasHook(b.entity());
    }

    private static boolean ok(CommandResult.Type t) { return t == CommandResult.Type.SUCCESS; }

    private static boolean hasCheckpoint(String name) {
        for (String line : net.h2020.minestom.ai.ml.Checkpoints.list())
            if (line.contains(name)) return true;
        return false;
    }

    private static final class StubGame implements LatticeGame {
        final InstanceContainer instance;
        StubGame(InstanceContainer i) { instance = i; }
        @Override public String report() { return "Stub"; }
        @Override public String family() { return "BEDWARS"; }
        @Override public Instance instance() { return instance; }
        @Override public void leave(UUID player) { }
    }

    // ---------------------------------------------------------------- bot parity

    private static void botParity(MapCatalog catalog, CommandManager cm, ConsoleSender console) {
        try {
            Bot bridge = new Bot("B3Bridge");
            bridge.spawn(Lobby.instance(), Lobby.spawn());
            Instance lobbyInst = Lobby.instance();
            // pickup
            ItemEntity gem = new ItemEntity(ItemStack.of(Material.EMERALD, 1));
            EventDispatcher.call(new net.minestom.server.event.item.PickupItemEvent(bridge.entity(), gem));
            // eat (finish use)
            EventDispatcher.call(new PlayerFinishItemUseEvent(bridge.entity(),
                    net.minestom.server.entity.PlayerHand.MAIN, ItemStack.of(Material.GOLDEN_APPLE), 32L));
            // bow shot
            Entity arrow = new Entity(EntityType.ARROW);
            EventDispatcher.call(new EntityShootEvent(bridge.entity(), arrow, bridge.entity().getPosition(), 1.0, 0.0));
            // projectile launch (ender pearl)
            EntityProjectile pearl = new EntityProjectile(bridge.entity(), EntityType.ENDER_PEARL);
            pearl.setInstance(lobbyInst, bridge.entity().getPosition()).join();
            EventDispatcher.call(new EntitySpawnEvent(pearl, lobbyInst));
            pearl.remove();
            // teleport
            bridge.entity().teleport(bridge.entity().getPosition().add(10, 0, 0)).join();
            // explosion
            InstanceContainer boomInst = MinecraftServer.getInstanceManager().createInstanceContainer();
            var explosionSystem = io.github.term4.polyp.Polyp.getInstance()
                    .module(io.github.term4.polyp.mechanics.explosion.ExplosionSystem.class);
            if (explosionSystem != null)
                explosionSystem.explode(boomInst, new Vec(0, 64, 0), 1.0f, null, null);
            // world change
            InstanceContainer other = MinecraftServer.getInstanceManager().createInstanceContainer();
            bridge.entity().setInstance(other, new Pos(0.5, 64, 0.5)).join();
            // inventory open (non-bot player)
            CapConn invCap = new CapConn();
            Player invP = rawPlayer("B3InvPlayer", invCap, lobbyInst, Lobby.spawn(), false);
            EventDispatcher.call(new InventoryOpenEvent(ShopMenu.home(), invP));
            invP.remove();

            boolean bridges = net.h2020.minestom.ai.BotEvents.bridgeCount("pickup") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("eat") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("bow") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("projectile") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("teleport") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("explode") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("world") > 0
                    && net.h2020.minestom.ai.BotEvents.bridgeCount("inventory") > 0;
            System.out.println("[selftest] batch3 ai bridges: " + bridges
                    + " (pickup=" + net.h2020.minestom.ai.BotEvents.bridgeCount("pickup")
                    + " inventory=" + net.h2020.minestom.ai.BotEvents.bridgeCount("inventory")
                    + " launch=" + net.h2020.minestom.ai.BotEvents.bridgeCount("projectile")
                    + " explode=" + net.h2020.minestom.ai.BotEvents.bridgeCount("explode")
                    + " eat=" + net.h2020.minestom.ai.BotEvents.bridgeCount("eat")
                    + " bow=" + net.h2020.minestom.ai.BotEvents.bridgeCount("bow")
                    + " teleport=" + net.h2020.minestom.ai.BotEvents.bridgeCount("teleport")
                    + " world=" + net.h2020.minestom.ai.BotEvents.bridgeCount("world") + ")");
            // fishing bridge: a cast spawns a bobber, an entity hit dispatches CAUGHT_ENTITY, a block hit IN_GROUND
            Bot fishOwner = new Bot("B3Fish");
            fishOwner.spawn(Lobby.instance(), Lobby.spawn());
            Bot fishTarget = new Bot("B3FishT");
            fishTarget.spawn(Lobby.instance(), Lobby.spawn());
            Entity bob = castRod(fishOwner);
            boolean bobSpawned = bob != null && bob.getEntityType() == EntityType.FISHING_BOBBER;
            EventDispatcher.call(new net.minestom.server.event.entity.projectile.ProjectileCollideWithEntityEvent(
                    bob, bob == null ? Lobby.spawn() : bob.getPosition(), fishTarget.entity()));
            int caughtCount = net.h2020.minestom.ai.BotEvents.bridgeCount("fishing");
            net.h2020.minestom.ai.FishingBridge.clearFor(fishOwner.entity());
            boolean bobGone = bob != null && bob.isRemoved();
            boolean hookCleared = !net.h2020.minestom.ai.FishingBridge.hasHook(fishOwner.entity());
            Entity bob2 = castRod(fishOwner);
            EventDispatcher.call(new net.minestom.server.event.entity.projectile.ProjectileCollideWithBlockEvent(
                    bob2, bob2 == null ? Lobby.spawn() : bob2.getPosition(),
                    net.minestom.server.instance.block.Block.STONE));
            int groundCount = net.h2020.minestom.ai.BotEvents.bridgeCount("fishing_ground");
            Thread.sleep(150);   // a second click in the tick of the cast does not count
            boolean reeled = bob2 != null && !castAgain(fishOwner) && bob2.isRemoved();
            boolean fishingOk = bobSpawned && caughtCount > 0 && bobGone && hookCleared
                    && groundCount > 0 && reeled;
            System.out.println("[selftest] batch3 fishing bridge: " + fishingOk + " (bobber=" + bobSpawned
                    + " caught=" + caughtCount + " bobberGone=" + bobGone + " hookCleared=" + hookCleared
                    + " ground=" + groundCount + " reeled=" + reeled + ")");
            fishTarget.remove();
            fishOwner.remove();
            bridge.remove();

            // subcommands behave (state changes / real work), not just parse
            CapConn probeCap = new CapConn();
            Player probe = rawPlayer("B3Probe", probeCap, Lobby.instance(), Lobby.spawn(), true);
            probe.setPermissionLevel(4);
            Bot helper = BotRegistry.spawn(Lobby.instance(), Lobby.spawn());
            String prevMode = net.h2020.minestom.ai.api.stats.CombatStats.mode();
            boolean pvp = ok(cm.execute(console, "bot pvp v1").getType())
                    && "v1".equals(net.h2020.minestom.ai.api.stats.CombatStats.mode());
            boolean pvpDebug = ok(cm.execute(console, "bot pvp debug").getType())
                    && net.h2020.minestom.ai.api.stats.CombatStats.debug;
            cm.execute(console, "bot pvp debug");
            cm.execute(console, "bot pvp " + ("v2".equals(prevMode) ? "v2" : prevMode));

            boolean prevZest = net.h2020.minestom.ai.combat.ZestTap.enabled();
            int prevBurst = net.h2020.minestom.ai.combat.ZestTap.burstBefore;
            boolean zest = ok(cm.execute(console, "bot zest burstbefore 7").getType())
                    && net.h2020.minestom.ai.combat.ZestTap.burstBefore == 7
                    && ok(cm.execute(console, "bot zest off").getType())
                    && !net.h2020.minestom.ai.combat.ZestTap.enabled();
            cm.execute(console, "bot zest burstbefore " + prevBurst);
            cm.execute(console, "bot zest " + (prevZest ? "on" : "off"));

            probeCap.packets.clear();
            boolean neo = ok(cm.execute(probe, "bot neo").getType()) && chatText(probeCap).contains("neo probe");
            probeCap.packets.clear();
            String prevTrace = net.h2020.minestom.ai.nav.NavStats.trace;
            boolean navtrace = ok(cm.execute(console, "bot navtrace B3Probe").getType())
                    && "B3Probe".equals(net.h2020.minestom.ai.nav.NavStats.trace)
                    && ok(cm.execute(console, "bot navtrace off").getType())
                    && net.h2020.minestom.ai.nav.NavStats.trace == null;
            int prevFix = net.h2020.minestom.ai.nav.NavStats.fix;
            boolean navfix = ok(cm.execute(console, "bot navfix 42").getType())
                    && net.h2020.minestom.ai.nav.NavStats.fix == 42;
            cm.execute(console, "bot navfix 255");
            boolean prevDebug = net.h2020.minestom.ai.nav.NavStats.debug;
            boolean navdebug = ok(cm.execute(console, "bot navdebug on").getType())
                    && net.h2020.minestom.ai.nav.NavStats.debug
                    && ok(cm.execute(console, "bot navdebug off").getType())
                    && !net.h2020.minestom.ai.nav.NavStats.debug;
            if (prevDebug) cm.execute(console, "bot navdebug on");
            if (prevTrace != null) cm.execute(console, "bot navtrace " + prevTrace);
            if (prevFix != 255) cm.execute(console, "bot navfix " + prevFix);
            boolean fps = ok(cm.execute(console, "bot fps 4").getType()) && BotsModule.mouseFramesPerTick == 4;
            cm.execute(console, "bot fps 6");

            probeCap.packets.clear();
            boolean menu = ok(cm.execute(probe, "bot menutest").getType())
                    && !chatText(probeCap).contains("failed");
            probeCap.packets.clear();
            boolean pl = ok(cm.execute(probe, "bot pltest").getType())
                    && !chatText(probeCap).contains("failed");
            probeCap.packets.clear();
            boolean shop = ok(cm.execute(probe, "bot shoptest B3Probe").getType())
                    && !chatText(probeCap).contains("failed");

            probeCap.packets.clear();
            boolean placeoutcome = ok(cm.execute(probe, "bot ml placeoutcome").getType())
                    && chatText(probeCap).contains("placement outcome selftest");
            probeCap.packets.clear();
            boolean probeMl = ok(cm.execute(probe, "bot ml probe B3Probe").getType())
                    && chatText(probeCap).length() > 0;
            String ck = "b3ck" + (System.nanoTime() & 0xffff);
            boolean ckSave = ok(cm.execute(probe, "bot ml checkpoint save " + ck).getType())
                    && hasCheckpoint(ck);
            boolean ckLoad = ok(cm.execute(probe, "bot ml checkpoint load " + ck).getType());
            boolean ckDel = ok(cm.execute(probe, "bot ml checkpoint delete " + ck).getType())
                    && !hasCheckpoint(ck);

            boolean subs = pvp && pvpDebug && zest && neo && navtrace && navfix && navdebug && fps
                    && menu && pl && shop && placeoutcome && probeMl && ckSave && ckLoad && ckDel;
            System.out.println("[selftest] batch3 bot subcommands: " + subs
                    + " (pvp=" + pvp + " zest=" + zest + " neo=" + neo + " nav=" + (navtrace && navfix && navdebug)
                    + " fps=" + fps + " menu=" + (menu && pl && shop) + " ml="
                    + (placeoutcome && probeMl && ckSave && ckLoad && ckDel)
                    + "(" + placeoutcome + "," + probeMl + "," + ckSave + "," + ckLoad + "," + ckDel + "))");

            // diagonal stance defaults off; applying settings drives BridgeTuning
            Path diagCfg = Files.createTempFile("lattice-b3-bots-", ".yml");
            try {
                Files.writeString(diagCfg, "bots:\n  diagonal-stance: false\n");
                net.h2020.minestom.BotSettings bs = new BotSettings(diagCfg);
                boolean offDefault = !bs.diagonalStance && !net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance;
                Files.writeString(diagCfg, "bots:\n  diagonal-stance: true\n");
                bs.setFile(diagCfg);
                boolean onApplied = bs.diagonalStance && net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance;
                bs.reset();
                net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance = false;
                System.out.println("[selftest] batch3 bot settings: diagonalOff=" + offDefault
                        + " diagonalOn=" + onApplied + " (expect true true)");
            } finally {
                try { Files.deleteIfExists(diagCfg); } catch (Throwable ignored) { }
            }
            BotRegistry.remove(helper);
            probe.remove();
            MinecraftServerPlayers.untrackBot(probe);
        } catch (Throwable t) {
            System.out.println("[selftest] batch3 bot parity FAILED: " + t);
            t.printStackTrace();
        }
    }

    // ---------------------------------------------------------------- config + churn

    private static void botConfigAndChurn(CommandManager cm) {
        String oldProp = System.getProperty("lattice.config");
        try {
            Path dir = Files.createTempDirectory("lattice-b3-cfg-");
            Path cfg = dir.resolve("config.yml");
            Files.writeString(cfg, "maps:\n  main-lobby-world: swofty_lobby_main\n"
                    + "core:\n  date: 07/14/20\n"
                    + "  bot-churn:\n    requeue-chance: 0.11\n    lobby-chance: 0.22\n"
                    + "    leave-after-elimination: 0.33\n"
                    + "bots:\n  fetchSkins: false\n  skinSources: [Alpha, Beta]\n"
                    + "bots-ai:\n  path-budget-micros: 1234\n  raycasts-per-tick: 111\n");
            System.setProperty("lattice.config", cfg.toString());
            LatticeConfig.reload();
            boolean effective = net.h2020.minestom.ai.nav.PathService.budgetMicros() == 1234
                    && net.h2020.minestom.ai.world.Raycast.perTick() == 111
                    && BotSkins.sources().equals(List.of("Alpha", "Beta"))
                    && !BotSkins.fetchEnabled();
            boolean actions = "requeue".equals(BotsModule.churnAction(0.05, 0.9))
                    && "lobby".equals(BotsModule.churnAction(0.20, 0.9))
                    && "leave".equals(BotsModule.churnAction(0.90, 0.20))
                    && "stay".equals(BotsModule.churnAction(0.90, 0.50));

            // end-to-end churn: lobby send on a lobby roll, roster removal on a leave roll
            GameModes.Mode mode = GameModes.byId("bedwars_eight_one");
            Bot lobbyBot = new Bot("B3ChurnLobby");
            lobbyBot.spawn(Lobby.instance(), Lobby.spawn());
            String a1 = BotsModule.churnExecute(lobbyBot, mode, 0.20, 0.9);
            boolean sentLobby = "lobby".equals(a1)
                    && waitInstance(lobbyBot.entity(), Lobby.instanceFor(Lobby.BEDWARS), 800);
            lobbyBot.remove();
            Bot leaveBot = new Bot("B3ChurnLeave");
            leaveBot.spawn(Lobby.instance(), Lobby.spawn());
            int beforeRoster = BotRegistry.count();
            BotRegistry.adopt(leaveBot);
            String a2 = BotsModule.churnExecute(leaveBot, mode, 0.90, 0.20);
            boolean removed = "leave".equals(a2) && leaveBot.isRemoved()
                    && BotRegistry.count() == beforeRoster;
            System.out.println("[selftest] batch3 bots config/churn: config=" + effective
                    + " actions=" + actions + " lobbySend=" + sentLobby + " leave=" + removed
                    + " (expect all true)");
        } catch (Throwable t) {
            System.out.println("[selftest] batch3 bots config/churn FAILED: " + t);
            t.printStackTrace();
        } finally {
            if (oldProp == null) System.clearProperty("lattice.config");
            else System.setProperty("lattice.config", oldProp);
            LatticeConfig.reload();
        }
    }

    // ---------------------------------------------------------------- gameplay

    private static java.util.Map<String, double[]> flatPoints() {
        java.util.Map<String, double[]> p = new java.util.LinkedHashMap<>();
        p.put("team.red.spawn", new double[]{2, 100, 2, 0});
        p.put("team.blue.spawn", new double[]{10, 100, 10, 0});
        p.put("waiting.lobby", new double[]{6, 104, 6, 0});
        return p;
    }

    private static java.util.Map<String, List<double[]>> flatAllPoints() {
        java.util.Map<String, List<double[]>> all = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, double[]> e : flatPoints().entrySet())
            all.put(e.getKey(), List.of(e.getValue()));
        return all;
    }

    private static void gameplay(MapCatalog catalog) {
        try {
            MapInfo map = catalog.resolve("bedwars/Lighthouse");
            if (map == null) map = catalog.arenas("BEDWARS").get(0);

            // explosion direct damage through Polyp's DamageSystem/Bedwars damage listener
            Arena ea = arena(map);
            BedwarsGame eg = new BedwarsGame(ea);
            Bot ev = new Bot("B3ExpVic");
            ev.spawn(ea.instance(), ea.defaultSpawn());
            eg.join(ev.uuid());
            eg.forceStart();
            ev.entity().setHealth(20f);
            Pos ep = ev.entity().getPosition();
            ev.entity().teleport(ep);
            var explosions = io.github.term4.polyp.Polyp.getInstance()
                    .module(io.github.term4.polyp.mechanics.explosion.ExplosionSystem.class);
            float hp0 = ev.entity().getHealth();
            if (explosions != null)
                explosions.explode(ea.instance(), new Vec(ep.x() + 1.0, ep.y() + 0.5, ep.z()), 2.0f, null, null);
            float hp1 = ev.entity().getHealth();
            boolean expDmg = hp1 < hp0;
            System.out.println("[selftest] bedwars explosion damage: hp=" + hp0 + "->" + hp1
                    + " ok=" + expDmg + " (expect hp drop)");
            ev.remove();
            eg.shutdown();

            // fire spread / decay, water douse and lava flow/ignite simulation
            Arena fa = arena(map);
            BedwarsGame fg = new BedwarsGame(fa);
            Bot fb = new Bot("B3Fire");
            fb.spawn(fa.instance(), fa.defaultSpawn());
            fg.join(fb.uuid());
            fg.forceStart();
            Instance fi = fa.instance();
            Pos base = fa.defaultSpawn();
            int bx = base.blockX() + 4, by = base.blockY() + 3, bz = base.blockZ() + 4;
            Block fireB = Block.fromKey("minecraft:fire");
            Block woolB = Block.fromKey("minecraft:white_wool");
            Block waterB = Block.fromKey("minecraft:water");
            Block lavaB = Block.fromKey("minecraft:lava");
            Block stoneB = Block.STONE;
            BlockVec fpos = new BlockVec(bx, by, bz);
            BlockVec wpos = new BlockVec(bx + 1, by, bz);
            fi.setBlock(fpos, fireB);
            fi.setBlock(wpos, woolB);
            fg.onBlockPlaced(fb.entity(), fpos, fireB);
            for (int i = 0; i < 4; i++) fg.tickElements();
            boolean spread = fi.getBlock(wpos).name().contains("fire");
            for (int i = 0; i < 25; i++) fg.tickElements();
            boolean decayed = fi.getBlock(fpos).air() && fi.getBlock(wpos).air();
            BlockVec dpos = new BlockVec(bx + 6, by, bz);
            BlockVec wpos2 = new BlockVec(bx + 6, by, bz + 1);
            fi.setBlock(dpos, fireB);
            fi.setBlock(wpos2, waterB);
            fg.onBlockPlaced(fb.entity(), dpos, fireB);
            fg.onBlockPlaced(fb.entity(), wpos2, waterB);
            fg.tickElements();
            boolean doused = fi.getBlock(dpos).air();
            BlockVec lpos = new BlockVec(bx + 8, by, bz);
            BlockVec lnb = new BlockVec(bx + 9, by, bz);
            BlockVec lw = new BlockVec(bx + 8, by, bz - 1);
            fi.setBlock(new BlockVec(bx + 8, by - 1, bz), stoneB);
            fi.setBlock(new BlockVec(bx + 9, by - 1, bz), stoneB);
            fi.setBlock(new BlockVec(bx + 8, by, bz - 1), woolB);
            fi.setBlock(lpos, lavaB);
            fg.onBlockPlaced(fb.entity(), lpos, lavaB);
            fg.tickElements();
            boolean lavaFlowed = fi.getBlock(lnb).name().contains("lava");
            boolean lavaIgnited = fi.getBlock(lw).name().contains("fire");
            System.out.println("[selftest] batch3 element sim: spread=" + spread + " decay=" + decayed
                    + " douse=" + doused + " lavaFlow=" + lavaFlowed + " lavaIgnite=" + lavaIgnited
                    + " (expect all true)");
            fb.remove();
            fg.shutdown();

            // bucket fill workaround, flint, lava bucket and ender pearl use via core handlers/controller
            InstanceContainer ii = MinecraftServer.getInstanceManager().createInstanceContainer();
            StubGame stub = new StubGame(ii);
            Games.current().add(ii, stub);
            for (int x = 0; x <= 12; x++)
                for (int z = 0; z <= 12; z++) {
                    ii.setBlock(x, 99, z, Block.STONE);
                    ii.setBlock(x, 100, z, Block.AIR);
                    ii.setBlock(x, 101, z, Block.AIR);
                    ii.setBlock(x, 102, z, Block.AIR);
                }
            Bot ib = new Bot("B3Item");
            ib.spawn(ii, new Pos(5.5, 100, 5.5, 0f, 0f));
            ib.entity().teleport(new Pos(5.5, 100, 5.5, 0f, 0f)).join();
            ib.controller().tickBody();
            // direct core fill: empty bucket on a water source
            ii.setBlock(new BlockVec(8, 100, 8), waterB);
            ib.entity().getInventory().setItemStack(0, ItemStack.of(Material.BUCKET));
            ib.entity().setHeldItemSlot((byte) 0);
            EventDispatcher.call(new PlayerUseItemOnBlockEvent(ib.entity(),
                    net.minestom.server.entity.PlayerHand.MAIN, ItemStack.of(Material.BUCKET),
                    new BlockVec(8, 100, 8), new Vec(8.5, 100.5, 8.5), BlockFace.TOP));
            boolean filled = ii.getBlock(8, 100, 8).air()
                    && ib.entity().getInventory().getItemStack(0).material() == Material.WATER_BUCKET;
            // bot controller flint & steel on a targeted stone block
            ii.setBlock(new BlockVec(5, 100, 6), Block.STONE);
            ib.entity().getInventory().setItemStack(0, ItemStack.of(Material.FLINT_AND_STEEL));
            ib.entity().setHeldItemSlot((byte) 0);
            ib.controller().aimAt(new net.h2020.minestom.ai.compat.Location(
                    net.h2020.minestom.ai.compat.World.of(ii), 5.5, 100.8, 6.0),
                    net.h2020.minestom.ai.api.bot.AimIntent.PRECISE);
            for (int i = 0; i < 20; i++) ib.controller().tickBody();
            ib.controller().rightClick();
            boolean flint = false;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
                if (ii.getBlock(5 + dx, 100 + dy, 6 + dz).name().contains("fire")) flint = true;
            // lava bucket via controller
            ib.entity().getInventory().setItemStack(0, ItemStack.of(Material.LAVA_BUCKET));
            ib.entity().setHeldItemSlot((byte) 0);
            ib.controller().aimAt(new net.h2020.minestom.ai.compat.Location(
                    net.h2020.minestom.ai.compat.World.of(ii), 5.5, 100.8, 6.0),
                    net.h2020.minestom.ai.api.bot.AimIntent.PRECISE);
            for (int i = 0; i < 20; i++) ib.controller().tickBody();
            ib.controller().rightClick();
            boolean lavaBucket = false;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
                if (ii.getBlock(5 + dx, 100 + dy, 6 + dz).name().contains("lava")) lavaBucket = true;
            // ender pearl: launch, consume (ProjectileTest looks at the landing)
            ib.entity().getInventory().setItemStack(0, ItemStack.of(Material.ENDER_PEARL, 1));
            ib.controller().aimRotation(0f, -60f, net.h2020.minestom.ai.api.bot.AimIntent.NAVIGATE);
            for (int i = 0; i < 5; i++) ib.controller().tickBody();
            ib.controller().rightClick();
            boolean pearlLaunched = false;
            for (Entity e : ii.getEntities())
                if (e.getEntityType() == EntityType.ENDER_PEARL) pearlLaunched = true;
            boolean pearlUsed = ib.entity().getInventory().getItemStack(0).isAir();
            System.out.println("[selftest] batch3 item use: fill=" + filled + " flint=" + flint
                    + " lavaBucket=" + lavaBucket + " pearl=" + (pearlLaunched && pearlUsed)
                    + " (expect all true)");
            ib.remove();
            Games.current().remove(stub);
            MinecraftServer.getInstanceManager().unregisterInstance(ii);

            // SkyWars potion amplifiers preserved by the custom effect
            ItemStack swift2 = SkywarsPotions.potion(PotionType.SWIFTNESS, 2, false);
            Bot potBot = new Bot("B3Pot");
            potBot.spawn(Lobby.instance(), Lobby.spawn());
            potBot.entity().clearEffects();
            ItemEffects.use(potBot.entity(), swift2);
            boolean potionAmp = false;
            for (net.minestom.server.potion.TimedPotion tp : potBot.entity().getActiveEffects())
                if (tp.potion().effect() == PotionEffect.SPEED && tp.potion().amplifier() == 1
                        && tp.potion().duration() == 1800) potionAmp = true;
            potBot.entity().clearEffects();
            ItemStack kitPot = null;
            for (SkywarsKits k : SkywarsKits.values())
                for (ItemStack st : k.contents(false))
                    if (st.material() == Material.POTION || st.material() == Material.SPLASH_POTION) {
                        var pc = st.get(net.minestom.server.component.DataComponents.POTION_CONTENTS);
                        if (pc != null && pc.customEffects() != null && !pc.customEffects().isEmpty()) kitPot = st;
                    }
            boolean kitAmp = kitPot != null;
            potBot.remove();
            System.out.println("[selftest] batch3 skywars potions: amp2=" + potionAmp + " kitAmp=" + kitAmp
                    + " (expect true true)");

            // Bedbug/Dream Defender own tick AI: path around a wall, then attack in reach
            MapInfo flatMap = new MapInfo("B3 Flat", "BEDWARS", List.of(4), null, 100, 0,
                    new double[]{-20, 90, -20}, new double[]{20, 110, 20},
                    flatPoints(), flatAllPoints(), List.of());
            Arena ma = new Arena(flatMap, MinecraftServer.getInstanceManager().createInstanceContainer(), null);
            for (int x = 0; x <= 14; x++)
                for (int z = 0; z <= 14; z++) ma.instance().setBlock(x, 99, z, Block.STONE);
            BedwarsGame mg = new BedwarsGame(ma);
            Bot enemy = new Bot("B3MobEnemy");
            enemy.spawn(ma.instance(), new Pos(9.5, 100, 5.5));
            mg.join(enemy.uuid());
            Bot ally = new Bot("B3MobAlly");
            ally.spawn(ma.instance(), new Pos(2.5, 100, 5.5));
            String allyTeam = mg.join(ally.uuid());
            String enemyTeam = mg.teamOf(enemy.uuid());
            mg.forceStart();
            enemy.entity().setHealth(20f);
            assert allyTeam != null && enemyTeam != null;
            ma.instance().setBlock(6, 100, 5, Block.STONE);
            ma.instance().setBlock(6, 101, 5, Block.STONE);
            Entity bug = MobGadgets.spawnBedbug(ma.instance(), new Pos(5.5, 100, 5.5), mg, allyTeam);
            Pos startPos = bug.getPosition();
            double bestDist = bug.getPosition().distance(enemy.entity().getPosition());
            for (int i = 0; i < 30; i++) {
                MobGadgets.chaseTick(ma.instance(), bug, mg, allyTeam, 12.0, false, 1.5, 1.0f, (i + 1) * 5);
                bestDist = Math.min(bestDist, bug.getPosition().distance(enemy.entity().getPosition()));
            }
            boolean mobMoved = bug.getPosition().distance(startPos) > 0.5;
            boolean mobPath = bestDist < 4.0 || bug.getPosition().distance(enemy.entity().getPosition()) < 4.0;
            bug.teleport(enemy.entity().getPosition().add(0.8, 0, 0));
            float mhp0 = enemy.entity().getHealth();
            MobGadgets.chaseTick(ma.instance(), bug, mg, allyTeam, 12.0, false, 1.5, 1.0f, 20);
            float mhp1 = enemy.entity().getHealth();
            boolean mobAttack = mhp1 < mhp0;
            MobGadgets.chaseTick(ma.instance(), bug, mg, allyTeam, 12.0, false, 1.5, 1.0f, 20);
            System.out.println("[selftest] batch3 mob AI: moved=" + mobMoved + " path=" + mobPath
                    + " attack=" + mobAttack + " hp=" + mhp0 + "->" + mhp1 + " (expect true true true, drop)");
            bug.remove();
            enemy.remove();
            ally.remove();
            mg.shutdown();

            // WorldView stair entry height from Minestom collision boxes
            InstanceContainer wi = MinecraftServer.getInstanceManager().createInstanceContainer();
            Block stairs = Block.fromKey("minecraft:oak_stairs").withProperty("facing", "east");
            wi.setBlock(2, 100, 2, stairs);
            net.h2020.minestom.ai.world.WorldView wv =
                    new net.h2020.minestom.ai.world.WorldView(net.h2020.minestom.ai.compat.World.of(wi), false);
            double low = wv.entryTop(2, 100, 2, 1, 0);
            double high = wv.entryTop(2, 100, 2, -1, 0);
            boolean stairsOk = !Double.isNaN(low) && !Double.isNaN(high) && low < high;
            System.out.println("[selftest] batch3 worldview stairs: low=" + low + " high=" + high
                    + " ok=" + stairsOk + " (expect low<high)");
            MinecraftServer.getInstanceManager().unregisterInstance(wi);
        } catch (Throwable t) {
            System.out.println("[selftest] batch3 gameplay FAILED: " + t);
            t.printStackTrace();
        }
    }
}
