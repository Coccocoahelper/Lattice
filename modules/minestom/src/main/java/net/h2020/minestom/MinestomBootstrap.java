package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;

import java.nio.file.Path;
import java.util.List;

/**
 * Entry point for the Minestom server.
 *
 * <p>This is the start of the port: a server that boots on Minestom, reads the existing {@code maps/**&#47;map.yml}
 * metadata, puts a joining player on a platform and answers {@code /lattice} queries about what it loaded. It
 * intentionally does none of the game yet - the point of the first milestone is a process that runs, not a
 * reimplementation that does not.
 *
 * <p>Run it with {@code ./gradlew :minestom:runServer}. Memory is pinned low in the run task on purpose: this is
 * meant to run beside other processes rather than take the machine.
 */
public final class MinestomBootstrap {

    private static final int DEFAULT_PORT = 25565;
    private static final double[] DEFAULT_SPAWN = {0.5, 64, 0.5, 0};
    /** The main hub's spawn, from the hub the server shipped with (swofty_lobby_main). */
    private static final double[] HUB_SPAWN = {-52.5, 97, 0.5, -90};

    public static void main(String[] args) {
        MinecraftServer server = MinecraftServer.init();

        Path mapsDir = Path.of(System.getProperty("lattice.maps", "maps"));
        MapCatalog catalog = new MapCatalog(mapsDir);
        System.out.println("[lattice] maps loaded: " + catalog.size() + " from " + mapsDir.toAbsolutePath());

        InstanceContainer lobby = MinecraftServer.getInstanceManager().createInstanceContainer();
        java.nio.file.Path slimeRoot = java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds"));

        // The main lobby is the real hub world when its slime capture is present; a flat floor is the fallback.
        boolean lobbyWorld = false;
        java.nio.file.Path lobbyFile = slimeRoot.resolve("swofty_lobby_main.swofty");
        if (java.nio.file.Files.isRegularFile(lobbyFile)) {
            try {
                List<SlimeReader.Section> sections = SlimeReader.read(lobbyFile);
                // the whole hub is 38x38 chunks (61 MB); the join view is what matters, so load around the spawn
                SlimeWorldBuilder.Stats st = SlimeWorldBuilder.placeWithin(lobby, sections,
                        Math.floorDiv(-53, 16), Math.floorDiv(1, 16), 3);
                System.out.println("[lattice] main lobby: " + st.sections() + " of " + sections.size()
                        + " sections around spawn, " + st.blocks() + " blocks");
                lobbyWorld = true;
            } catch (Exception e) {
                System.out.println("[lattice] main lobby load failed: " + e);
            }
        }
        if (!lobbyWorld) {
            for (int x = -8; x <= 8; x++)
                for (int z = -8; z <= 8; z++)
                    lobby.setBlock(x, 63, z, Block.STONE);
        }

        double[] sp = spawnPoint(lobbyWorld);
        if (lobbyWorld) {
            // the hub's authored spawn floats a few blocks above the floor it was written for; stand on the floor
            int bx = (int) Math.floor(sp[0]), bz = (int) Math.floor(sp[2]);
            for (int yy = (int) Math.floor(sp[1]); yy > (int) Math.floor(sp[1]) - 12; yy--) {
                if (!lobby.getBlock(bx, yy - 1, bz).air()) { sp[1] = yy; break; }
            }
        }
        Pos spawn = new Pos(sp[0], sp[1], sp[2], (float) sp[3], 0f);
        if (lobbyWorld)
            System.out.println("[lattice] lobby spawn " + spawn.blockX() + "," + spawn.blockY() + "," + spawn.blockZ()
                    + " standing on " + lobby.getBlock(spawn.blockX(), spawn.blockY() - 1, spawn.blockZ()).name());

        GlobalEventHandler events = MinecraftServer.getGlobalEventHandler();

        // bot AI: install the ported brain stack and tick the roster plus its scheduler every server tick
        BotRegistry.installService();
        net.h2020.minestom.ai.BotAI.install(new net.h2020.minestom.ai.compat.plugin.java.JavaPlugin());
        net.h2020.minestom.ai.BotEvents.install(events);
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
            BotRegistry.tickAll();
        }).repeat(net.minestom.server.timer.TaskSchedule.tick(1)).schedule();

        // item pickup: Minestom never puts a walked-over ItemEntity into an inventory, so the server does
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            for (net.minestom.server.entity.Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) {
                if (p.getInstance() == null) continue;
                for (net.minestom.server.entity.Entity e
                        : p.getInstance().getNearbyEntities(p.getPosition(), 1.5)) {
                    if (!(e instanceof net.minestom.server.entity.ItemEntity item) || item.isRemoved()) continue;
                    if (item.getTimeSinceSpawn() < item.getPickupDelay()) continue;   // the forge's 500 ms delay
                    net.minestom.server.item.ItemStack st = item.getItemStack();
                    if (st == null || st.isAir() || st.amount() <= 0) continue;
                    if (p.getInventory().addItemStack(st)) item.remove();
                }
            }
        }).repeat(net.minestom.server.timer.TaskSchedule.tick(4)).schedule();

        // MinestomPvP: legacy (1.8) combat - weapons, armour, bows, projectiles, knockback, fall damage
        io.github.togar2.pvp.MinestomPvP.init();
        events.addChild(io.github.togar2.pvp.feature.CombatFeatures.legacyVanilla().createNode());

        events.addListener(AsyncPlayerConfigurationEvent.class, event -> event.setSpawningInstance(lobby));
        events.addListener(PlayerSpawnEvent.class, event -> {
            if (!event.isFirstSpawn()) return;
            event.getPlayer().teleport(spawn);
            event.getPlayer().sendMessage(Component.text(
                    "Lattice (Minestom port). " + catalog.size() + " maps loaded. Try /lattice maps bedwars"));
        });

        // the hub's own NPCs (lobby-npcs.yml); a click says how to start a game for now
        LobbyNpcs npcs = LobbyNpcs.spawn(lobby, Path.of(System.getProperty("lattice.npcs",
                "run/plugins/Lattice/lobby-npcs.yml")),
                LobbyNpcs.readSkinNames(Path.of(System.getProperty("lattice.config",
                        "run/plugins/Lattice/config.yml"))));
        System.out.println("[lattice] lobby NPCs: " + npcs.count());
        events.addListener(net.minestom.server.event.player.PlayerEntityInteractEvent.class, event -> {
            String portal = npcs.portalOf(event.getTarget());
            if (portal == null) return;
            event.getPlayer().openInventory(ModeMenu.build(portal.toUpperCase(java.util.Locale.ROOT)));
        });

        Games games = new Games(java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        AiGames.install(games);
        MinecraftServer.getCommandManager().register(new LatticeCommand(catalog, games, lobby, spawn));

        // death: with a bed you respawn on your team spawn, without one you are out
        events.addListener(net.minestom.server.event.player.PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof BedwarsGame bw) bw.playerDied(event.getPlayer().getUuid());
            else if (game instanceof SkywarsGame sw) sw.playerDied(event.getPlayer().getUuid());
            else if (game instanceof DuelsGame dg) dg.playerDied(event.getPlayer().getUuid());
        });
        events.addListener(net.minestom.server.event.player.PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            net.minestom.server.entity.Player p = event.getPlayer();

            if (any instanceof BedwarsGame game) {
                String team = game.teamOf(p.getUuid());
                if (team == null) return;
                if (game.isOut(p.getUuid())) p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
                else event.setRespawnPosition(game.teamSpawn(team));
            } else if (any instanceof SkywarsGame sw) {
                // alive -> back on their island; out -> spectator
                if (sw.alive().contains(p.getUuid()) && sw.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(sw.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            } else if (any instanceof DuelsGame dg) {
                if (dg.state() != DuelsGame.State.ENDING && dg.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(dg.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            }
        });

        // fireball-deflect drill: hitting one of the lane's fireballs sends it back and scores the deflect
        events.addListener(net.minestom.server.event.entity.EntityAttackEvent.class, event -> {
            if (!(event.getEntity() instanceof net.minestom.server.entity.Player attacker)) return;
            if (games.gameAt(attacker.getInstance()) instanceof PracticeGame pg && pg.fireballDrill() != null
                    && pg.fireballDrill().deflect(attacker, event.getTarget())) {
                attacker.sendMessage(Component.text("Deflected! " + pg.fireballDrill().hud(attacker.getUuid())));
            }
        });

        // melee damage and knockback now come from MinestomPvP's legacy (1.8) combat features
        // melee hit: Boxing counts hits, and the hit that reaches the target or the mercy lead ends the duel
        events.addListener(net.minestom.server.event.entity.EntityAttackEvent.class, event -> {
            if (!(event.getEntity() instanceof net.minestom.server.entity.Player attacker)) return;
            if (!(event.getTarget() instanceof net.minestom.server.entity.Player victim)) return;
            Object game = games.gameAt(attacker.getInstance());
            if (!(game instanceof DuelsGame dg)) return;
            if (dg.onHit(attacker.getUuid(), victim.getUuid()))
                attacker.sendMessage(Component.text("You won the duel on hits."));
        });

        // trap menu: a click queues the trap for the team and re-opens the refreshed menu
        events.addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof net.minestom.server.inventory.Inventory inv)) return;
            TrapMenu.Entry entry = TrapMenu.entryAt(inv, event.getSlot());
            if (entry == null) return;
            int trapCost = entry.game().trapCost(entry.team());
            net.minestom.server.item.Material gem = net.minestom.server.item.Material.DIAMOND;
            event.getPlayer().closeInventory();
            if (Shop.count(event.getPlayer().getInventory(), gem) < trapCost) {
                event.getPlayer().sendMessage(Component.text("Not enough diamonds (" + trapCost + ")."));
                return;
            }
            if (!entry.game().queueTrap(entry.team(), entry.trap())) {
                event.getPlayer().sendMessage(Component.text("Trap queue is full."));
                return;
            }
            Shop.remove(event.getPlayer().getInventory(), gem, trapCost);
            event.getPlayer().openInventory(TrapMenu.build(entry.game(), entry.team()));
        });

        // team-upgrade menu: a click buys the next tier and shows the refreshed menu
        events.addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof net.minestom.server.inventory.Inventory inv)) return;
            UpgradeMenu.Entry entry = UpgradeMenu.entryAt(inv, event.getSlot());
            if (entry == null) return;
            int cost = entry.game().nextUpgradeCost(entry.team(), entry.upgrade(), false);
            net.minestom.server.item.Material diamond = net.minestom.server.item.Material.DIAMOND;
            event.getPlayer().closeInventory();
            if (cost < 0) { event.getPlayer().sendMessage(Component.text("Already maxed.")); return; }
            if (Shop.count(event.getPlayer().getInventory(), diamond) < cost) {
                event.getPlayer().sendMessage(Component.text("Not enough diamonds (" + cost + ")."));
                return;
            }
            Shop.remove(event.getPlayer().getInventory(), diamond, cost);
            entry.game().buyUpgrade(entry.team(), entry.upgrade());
            event.getPlayer().openInventory(UpgradeMenu.build(entry.game(), entry.team()));
        });

        // a mode picked from a hub NPC's menu starts a game on a fitting arena
        events.addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof net.minestom.server.inventory.Inventory inv)) return;
            GameModes.Mode mode = ModeMenu.modeAt(inv, event.getSlot());
            if (mode == null) return;
            event.getPlayer().closeInventory();
            event.getPlayer().sendMessage(Component.text(
                    GameStart.byMode(games, catalog, event.getPlayer(), mode)));
        });

        // the shop menu: a click on a category opens it; a click on an item buys it and the slot is put back
        events.addListener(net.minestom.server.event.inventory.InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof net.minestom.server.inventory.Inventory inv)) return;
            ShopMenu.Page page = ShopMenu.pageOf(inv);
            if (page == null) return;
            int slot = event.getSlot();
            ShopMenu.restore(page, slot);
            ShopCategory cat = page.categories.get(slot);
            if (cat != null) { event.getPlayer().openInventory(ShopMenu.category(cat)); return; }
            ShopItem item = page.items.get(slot);
            if (item == null) return;
            if (item == ShopItem.PICKAXE || item == ShopItem.AXE) { buyToolStep(games, event.getPlayer(), item); return; }
            boolean ok = Shop.buy(event.getPlayer().getInventory(), item);
            event.getPlayer().sendMessage(Component.text(ok
                    ? "Bought " + ShopMenu.pretty(item)
                    : "Not enough " + item.currency.name().toLowerCase() + " for " + ShopMenu.pretty(item)));
        });

        // bows: MinestomPvP's legacy combat fires the arrow
        // a sword swing at a fireball in front of the crosshair sends it back (Bed Wars fireball deflection)
        events.addListener(net.minestom.server.event.player.PlayerHandAnimationEvent.class, event ->
                FireballGadget.deflect(event.getPlayer()));

        // fall damage: MinestomPvP's legacy combat tracks it
        // consumables: potions and the golden apple apply their effect when used; Magic Milk gives trap immunity
        events.addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, event -> {
            if (event.getItemStack().material() == net.minestom.server.item.Material.MILK_BUCKET) {
                Object g = games.gameAt(event.getPlayer().getInstance());
                if (g instanceof BedwarsGame bw) {
                    net.minestom.server.entity.Player p = event.getPlayer();
                    bw.giveTrapImmunity(p.getUuid(), 20 * 30);
                    int slot = p.getHeldSlot();
                    net.minestom.server.item.ItemStack st = p.getInventory().getItemStack(slot);
                    p.getInventory().setItemStack(slot, st.amount() > 1
                            ? st.withAmount(st.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                    p.sendMessage(Component.text("Magic Milk: traps ignore you for 30 seconds."));
                }
                return;
            }
            if (event.getItemStack().material() == net.minestom.server.item.Material.FIRE_CHARGE
                    && games.gameAt(event.getPlayer().getInstance()) != null) {
                FireballGadget.launch(event.getPlayer());
                if (games.gameAt(event.getPlayer().getInstance()) instanceof PracticeGame fpg
                        && fpg.fireballJump() != null)
                    fpg.fireballJump().onThrow(event.getPlayer().getUuid(), fpg.ticks());
                int fslot = event.getPlayer().getHeldSlot();
                net.minestom.server.item.ItemStack fst = event.getPlayer().getInventory().getItemStack(fslot);
                event.getPlayer().getInventory().setItemStack(fslot, fst.amount() > 1
                        ? fst.withAmount(fst.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                return;
            }
            if (event.getItemStack().material() == net.minestom.server.item.Material.EGG) {
                net.minestom.server.entity.Player ep = event.getPlayer();
                Object eg = games.gameAt(ep.getInstance());
                if (eg instanceof BedwarsGame ebw && ebw.teamOf(ep.getUuid()) != null) {
                    BridgeEggGadget.launch(ep, ebw.teamOf(ep.getUuid()));
                    int eslot = ep.getHeldSlot();
                    net.minestom.server.item.ItemStack est = ep.getInventory().getItemStack(eslot);
                    ep.getInventory().setItemStack(eslot, est.amount() > 1
                            ? est.withAmount(est.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                    return;
                }
            }
            if (event.getItemStack().material() == net.minestom.server.item.Material.SNOWBALL) {
                net.minestom.server.entity.Player sp2 = event.getPlayer();
                Object sg = games.gameAt(sp2.getInstance());
                if (sg instanceof BedwarsGame sbw && sbw.teamOf(sp2.getUuid()) != null) {
                    net.minestom.server.coordinate.Pos spp = sp2.getPosition();
                    net.minestom.server.coordinate.Pos seye = new net.minestom.server.coordinate.Pos(
                            spp.x(), spp.y() + sp2.getEyeHeight(), spp.z(), spp.yaw(), spp.pitch());
                    MobGadgets.throwBedbug(sp2.getInstance(), seye, spp.direction(), sp2, sbw,
                            sbw.teamOf(sp2.getUuid()));
                    int sslot = sp2.getHeldSlot();
                    net.minestom.server.item.ItemStack sst = sp2.getInventory().getItemStack(sslot);
                    sp2.getInventory().setItemStack(sslot, sst.amount() > 1
                            ? sst.withAmount(sst.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                    return;
                }
            }
            if (event.getItemStack().material() == net.minestom.server.item.Material.IRON_GOLEM_SPAWN_EGG) {
                net.minestom.server.entity.Player gp = event.getPlayer();
                Object gg = games.gameAt(gp.getInstance());
                if (gg instanceof BedwarsGame gbw && gbw.teamOf(gp.getUuid()) != null) {
                    MobGadgets.spawnDreamDefender(gp.getInstance(), gp.getPosition(), gbw,
                            gbw.teamOf(gp.getUuid()));
                    int gslot = gp.getHeldSlot();
                    net.minestom.server.item.ItemStack gst = gp.getInventory().getItemStack(gslot);
                    gp.getInventory().setItemStack(gslot, gst.amount() > 1
                            ? gst.withAmount(gst.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                    return;
                }
            }
            if (event.getItemStack().material() == net.minestom.server.item.Material.CHEST) {
                net.minestom.server.entity.Player tp = event.getPlayer();
                Object tg = games.gameAt(tp.getInstance());
                if (tg instanceof BedwarsGame tbw && tbw.teamOf(tp.getUuid()) != null) {
                    net.minestom.server.coordinate.Pos tpPos = tp.getPosition();
                    PopUpTowerGadget.build(tp.getInstance(), tpPos.blockX(), tpPos.blockY(), tpPos.blockZ(),
                            tbw.teamOf(tp.getUuid()), tpPos.yaw());
                    int tslot = tp.getHeldSlot();
                    net.minestom.server.item.ItemStack tst = tp.getInventory().getItemStack(tslot);
                    tp.getInventory().setItemStack(tslot, tst.amount() > 1
                            ? tst.withAmount(tst.amount() - 1) : net.minestom.server.item.ItemStack.AIR);
                    return;
                }
            }
            ItemEffects.use(event.getPlayer(), event.getItemStack());
        });

        // team chest: right-clicking a chest in a Bed Wars game - empty hand opens the team's chest, a held
        // stack deposits into it, and a chest on another team's island refuses
        events.addListener(net.minestom.server.event.player.PlayerBlockInteractEvent.class, event -> {
            net.minestom.server.instance.block.Block cb = event.getBlock();
            if (cb == null) return;
            String bn = cb.name();
            if (!"minecraft:chest".equals(bn) && !"minecraft:trapped_chest".equals(bn)
                    && !"minecraft:ender_chest".equals(bn)) return;
            net.minestom.server.entity.Player cp = event.getPlayer();
            Object cg = games.gameAt(cp.getInstance());
            if (!(cg instanceof BedwarsGame cbw)) return;
            String cteam = cbw.teamOf(cp.getUuid());
            if (cteam == null) return;
            net.minestom.server.coordinate.BlockVec cpos = event.getBlockPosition();
            String owner = cbw.teamAtBlock(cpos.blockX(), cpos.blockY(), cpos.blockZ());
            if (owner != null && !owner.equals(cteam)) {
                cp.sendMessage(Component.text("That chest belongs to " + owner + " Team."));
                event.setCancelled(true);
                return;
            }
            net.minestom.server.inventory.Inventory chest = cbw.teamChest(owner != null ? owner : cteam);
            net.minestom.server.item.ItemStack held = cp.getInventory().getItemStack(cp.getHeldSlot());
            if (held == null || held.isAir()) { cp.openInventory(chest); event.setCancelled(true); return; }
            if (TeamChest.keep(held.material())) {
                cp.sendMessage(Component.text("You keep your tools."));
                event.setCancelled(true);
                return;
            }
            net.minestom.server.item.ItemStack left = TeamChest.deposit(chest, held);
            cp.getInventory().setItemStack(cp.getHeldSlot(),
                    left.isAir() ? net.minestom.server.item.ItemStack.AIR : left);
            cp.sendMessage(Component.text(TeamChest.line(held.material(), held.amount() - left.amount(),
                    Shop.count(chest, held.material()), false)));
            event.setCancelled(true);
        });

        // buckets: Minestom does not place water or lava from a bucket, so the clicked face's neighbour is filled
        events.addListener(net.minestom.server.event.player.PlayerUseItemOnBlockEvent.class, event -> {
            net.minestom.server.item.Material m = event.getItemStack().material();
            String fluid;
            if (m == net.minestom.server.item.Material.WATER_BUCKET) fluid = "minecraft:water";
            else if (m == net.minestom.server.item.Material.LAVA_BUCKET) fluid = "minecraft:lava";
            else return;
            if (games.gameAt(event.getPlayer().getInstance()) == null) return;
            net.minestom.server.utils.Direction d = event.getBlockFace().toDirection();
            net.minestom.server.coordinate.Point pos = event.getPosition()
                    .add(d.normalX(), d.normalY(), d.normalZ());
            event.getPlayer().getInstance().setBlock((int) Math.floor(pos.x()), (int) Math.floor(pos.y()),
                    (int) Math.floor(pos.z()), net.minestom.server.instance.block.Block.fromKey(fluid));
            event.getPlayer().getInventory().setItemStack(event.getPlayer().getHeldSlot(),
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.BUCKET));
        });

        // block placing: Minestom does not place the block for us, so a game instance gets it set here; the lobby
        // has no building
        events.addListener(net.minestom.server.event.player.PlayerBlockPlaceEvent.class, event -> {
            if (games.gameAt(event.getInstance()) == null) { event.setCancelled(true); return; }
            net.minestom.server.instance.block.Block block = event.getBlock();
            if (block == null || block.air()) { event.setCancelled(true); return; }
            // TNT does not stay a block: it is primed and goes off after the 52-tick fuse the Bukkit gadget uses
            if ("minecraft:tnt".equals(block.name())) {
                event.setCancelled(true);
                net.minestom.server.coordinate.BlockVec pos = event.getBlockPosition();
                net.minestom.server.coordinate.Vec center = new net.minestom.server.coordinate.Vec(
                        pos.blockX() + 0.5, pos.blockY(), pos.blockZ() + 0.5);
                net.minestom.server.instance.Instance inst = event.getInstance();
                MinecraftServer.getSchedulerManager().buildTask(() -> ExplosionKnockback.apply(inst, center, 4.5))
                        .delay(net.minestom.server.timer.TaskSchedule.tick(52)).schedule();
                return;
            }
            event.getInstance().setBlock(event.getBlockPosition(), block);
            event.setDoBlockUpdates(true);
            // a placed sponge soaks up nearby water, then pops
            if ("minecraft:sponge".equals(block.name()))
                SpongeGadget.start(event.getInstance(), event.getBlockPosition());
            // a block placed in a bridging drill counts toward that player's crossing
            if (games.gameAt(event.getInstance()) instanceof PracticeGame prg && prg.bridging() != null)
                prg.bridging().blocksPlaced(event.getPlayer().getUuid());
            // a block placed after a block-clutch knock is what turns the fall into a save
            if (games.gameAt(event.getInstance()) instanceof PracticeGame prg
                    && prg.blockClutch() != null)
                prg.blockClutch().placed(event.getPlayer().getUuid());
            // bed defence: placing the last correct block finishes the level and moves the model on
            if (games.gameAt(event.getInstance()) instanceof PracticeGame prg
                    && prg.bedDefence() != null) {
                net.minestom.server.coordinate.BlockVec dv = event.getBlockPosition();
                prg.bedDefence().placed(event.getPlayer().getUuid(), dv.blockX(), dv.blockY(), dv.blockZ(),
                        prg.ticks());
                if (prg.bedDefence().complete(event.getInstance())) {
                    long ms = prg.bedDefence().finish(event.getPlayer().getUuid(), prg.ticks());
                    event.getPlayer().sendMessage(Component.text("Defence up in " + ms + " ms! Level "
                            + prg.bedDefence().level() + " done."));
                    prg.bedDefence().advance(event.getInstance());
                }
            }
            // a block placed into the block-in drill's hole: sealing the last cell finishes the run
            if (games.gameAt(event.getInstance()) instanceof PracticeGame prg
                    && prg.blockIn() != null) {
                net.minestom.server.coordinate.BlockVec pv = event.getBlockPosition();
                long ms = prg.blockIn().onPlace(event.getPlayer().getUuid(), pv.blockX(), pv.blockY(), pv.blockZ(),
                        prg.ticks());
                if (ms >= 0) event.getPlayer().sendMessage(Component.text(
                        "Sealed in " + ms + " ms! " + prg.blockIn().hud(event.getPlayer().getUuid())));
            }
        });

        // breaking a team's bed takes that team's bed out of the game; the game decides whether that eliminates them
        events.addListener(net.minestom.server.event.player.PlayerBlockBreakEvent.class, event -> {
            BedwarsGame game = games.byInstance(event.getPlayer().getInstance());
            if (game == null) {
                // a block broken out of the block-in drill's defence opens the hole and starts the clock
                if (games.gameAt(event.getPlayer().getInstance()) instanceof PracticeGame prg
                        && prg.blockIn() != null) {
                    net.minestom.server.coordinate.BlockVec pv = event.getBlockPosition();
                    prg.blockIn().onBreak(event.getPlayer().getUuid(), pv.blockX(), pv.blockY(), pv.blockZ(),
                            prg.ticks());
                }
                return;
            }
            net.minestom.server.coordinate.BlockVec pos = event.getBlockPosition();
            String team = game.bedOwnerAt(pos.blockX(), pos.blockY(), pos.blockZ());
            if (team != null && game.breakBed(team) != null) {
                event.getPlayer().sendMessage(Component.text(team + "'s bed was destroyed."));
            }
        });

        int port = port();
        server.start("0.0.0.0", port);
        System.out.println("[lattice] Minestom server listening on " + port);

        // headless check of the ported loop: tick a game a fixed number of times and print what the forges made
        SelfTest.run(catalog);
    }

    /** Port from -Dlattice.port, or 25565. */
    private static int port() {
        try { return Integer.parseInt(System.getProperty("lattice.port", String.valueOf(DEFAULT_PORT))); }
        catch (NumberFormatException e) { return DEFAULT_PORT; }
    }

    /** Spawn from -Dlattice.spawn="x,y,z,yaw", the hub's own spawn when its world is loaded, or the default. */
    private static double[] spawnPoint(boolean lobbyWorld) {
        String raw = System.getProperty("lattice.spawn");
        if (raw == null || raw.isBlank()) return lobbyWorld ? HUB_SPAWN : DEFAULT_SPAWN;
        String[] parts = raw.split(",");
        double[] out = DEFAULT_SPAWN.clone();
        for (int i = 0; i < Math.min(parts.length, 4); i++) {
            try { out[i] = Double.parseDouble(parts[i].trim()); } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    // buying a pickaxe or axe walks the ToolTiers ladder for that player instead of handing over a flat item
    private static void buyToolStep(Games games, net.minestom.server.entity.Player player, ShopItem item) {
        boolean pick = item == ShopItem.PICKAXE;
        Object g = games.gameAt(player.getInstance());
        if (!(g instanceof BedwarsGame bw)) {
            player.sendMessage(Component.text("Tools are bought in a Bed Wars game."));
            return;
        }
        int max = pick ? ToolTiers.PICKAXES.length : ToolTiers.AXES.length;
        if (bw.toolTier(player.getUuid(), pick) >= max) {
            player.sendMessage(Component.text("Already at the top tier."));
            return;
        }
        net.minestom.server.item.Material currency = item.currency.material;
        if (Shop.count(player.getInventory(), currency) < item.cost) {
            player.sendMessage(Component.text("Not enough " + item.currency.name().toLowerCase() + " for "
                    + ShopMenu.pretty(item)));
            return;
        }
        Shop.remove(player.getInventory(), currency, item.cost);
        bw.buyTool(player.getUuid(), pick);
        ToolTiers.Tier tier = bw.tool(player.getUuid(), pick);
        String team = bw.teamOf(player.getUuid());
        int sharp = team == null ? 0 : bw.upgradeLevel(team, Upgrades.SHARPNESS);
        player.getInventory().addItemStack(ToolTiers.build(tier, sharp));
        player.sendMessage(Component.text("Bought " + tier.name()));
    }



    /** 1.8 melee damage for the item in hand: swords 4-7, axes 3-6, fist 1. */
    static float meleeDamage(net.minestom.server.item.ItemStack held) {
        if (held == null) return 1f;
        net.minestom.server.item.Material m = held.material();
        if (m == net.minestom.server.item.Material.WOODEN_SWORD
                || m == net.minestom.server.item.Material.GOLDEN_SWORD) return 4f;
        if (m == net.minestom.server.item.Material.STONE_SWORD) return 5f;
        if (m == net.minestom.server.item.Material.IRON_SWORD) return 6f;
        if (m == net.minestom.server.item.Material.DIAMOND_SWORD) return 7f;
        if (m == net.minestom.server.item.Material.WOODEN_AXE
                || m == net.minestom.server.item.Material.GOLDEN_AXE) return 3f;
        if (m == net.minestom.server.item.Material.STONE_AXE) return 4f;
        if (m == net.minestom.server.item.Material.IRON_AXE) return 5f;
        if (m == net.minestom.server.item.Material.DIAMOND_AXE) return 6f;
        return 1f;
    }

    /** 1.8-ish knockback: horizontal 0.4 directly away from the attacker, 0.36 up. */
    static net.minestom.server.coordinate.Vec knockback(net.minestom.server.coordinate.Pos attacker,
                                                       net.minestom.server.coordinate.Pos victim) {
        double dx = victim.x() - attacker.x(), dz = victim.z() - attacker.z();
        double len = Math.hypot(dx, dz);
        if (len < 1e-4) { dx = 0; dz = 1; len = 1; }
        return new net.minestom.server.coordinate.Vec(dx / len * 0.4, 0.36, dz / len * 0.4);
    }
}
