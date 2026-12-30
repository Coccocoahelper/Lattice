package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.inventory.click.ClickType;

/**
 * Headless check of the ported game loop: build an arena for a map, tick it a known number of times and report what
 * the forges produced.
 *
 * <p>Needed because a forge is measured in ticks, not seconds: wall-clock sleeps are useless on a loaded host (a
 * tick was 800 ticks behind during one earlier measurement), while ticking the loop directly is exact. Run with
 * {@code -Dlattice.selftest=<map> -Dlattice.selftest.ticks=<n>}.
 */
public final class SelfTest {

    public static void run(MapCatalog catalog) {
        final java.util.List<String> gameEventLog = new java.util.concurrent.CopyOnWriteArrayList<String>();
        final java.util.concurrent.atomic.AtomicInteger killEvents = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bedEvents = new java.util.concurrent.atomic.AtomicInteger();
        net.h2020.api.game.events.GameEvents.register(
                net.h2020.api.game.events.GameStateChangeEvent.class,
                e -> gameEventLog.add(String.valueOf(e.from()) + "->" + e.to()));
        net.h2020.api.game.events.GameEvents.register(
                net.h2020.api.game.events.GameKillEvent.class, e -> killEvents.incrementAndGet());
        net.h2020.api.game.events.GameEvents.register(
                net.h2020.api.game.events.GameBedBreakEvent.class, e -> bedEvents.incrementAndGet());
        java.nio.file.Path selftestSlime = java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds"));
        int noCapture = 0;
        for (MapInfo m : catalog.all())
            if (SlimeWorldBuilder.slimeFile(selftestSlime, m.family(), m.name()) == null) noCapture++;
        System.out.println("[selftest] captures: " + (catalog.size() - noCapture) + "/" + catalog.size()
                + " maps have a slime file (missing " + noCapture + " - name clashes with a different map in another "
                + "family, not the same world)");

        String mapName = System.getProperty("lattice.selftest");
        if (mapName == null || mapName.isBlank()) return;
        int ticks = Integer.parseInt(System.getProperty("lattice.selftest.ticks", "800"));

        MapInfo map = catalog.resolve(mapName);
        if (map == null) { System.out.println("[selftest] no map " + mapName); return; }

        Arena arena = new Arena(map, MinecraftServer.getInstanceManager().createInstanceContainer(),
                java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
        // put a chest on the first team's island so the "PUNCH TO / DEPOSIT" labels have something to stand over
        net.minestom.server.coordinate.Pos firstSpawn = arena.defaultSpawn();
        int chestX = (int) Math.floor(firstSpawn.x()) + 1, chestY = (int) Math.floor(firstSpawn.y()),
                chestZ = (int) Math.floor(firstSpawn.z());
        arena.instance().setBlock(chestX, chestY, chestZ, net.minestom.server.instance.block.Block.CHEST);
        BedwarsGame game = new BedwarsGame(arena);
        System.out.println("[selftest] bedwars holograms: chestLabels=" + game.chestLabelCount()
                + " lines=" + game.hologramLineCount() + " (expect chestLabels>=1)");
        MidGenerator firstGen = game.midGenerators().isEmpty() ? null : game.midGenerators().get(0);
        System.out.println("[selftest] generator holo: lines="
                + (firstGen == null ? "none" : firstGen.holoLines().toString()) + " (expect 3 lines)");

        // hologram placement: marker armor stands render their name ~0.5 above their feet, so the top line's
        // stand must sit at bottom.y() + (n-1)*SPACING - 0.5 (the old 2.475 offset put every line ~2 blocks low)
        boolean holoPosOk = true;
        double maxHoloErr = 0;
        int holoStands = 0;
        java.util.List<net.h2020.api.npc.Hologram> allHolos =
                new java.util.ArrayList<net.h2020.api.npc.Hologram>(game.chestHolograms());
        for (MidGenerator g : game.midGenerators()) if (g.hologram() != null) allHolos.add(g.hologram());
        for (net.h2020.api.npc.Hologram h : allHolos) {
            java.util.List<net.minestom.server.coordinate.Pos> ps = h.standPositions();
            int n = h.lines().size();
            if (ps.size() != n) { holoPosOk = false; continue; }
            for (int i = 0; i < n; i++) {
                double expect = h.bottom().y() + (n - 1 - i) * net.h2020.api.npc.Hologram.SPACING - 0.5;
                double err = Math.abs(ps.get(i).y() - expect);
                maxHoloErr = Math.max(maxHoloErr, err);
                if (err > 1e-6) holoPosOk = false;
                holoStands++;
            }
        }
        System.out.println("[selftest] hologram positions: holograms=" + allHolos.size()
                + " stands=" + holoStands + " maxErr=" + maxHoloErr + " ok=" + holoPosOk
                + " (expect ok=true, maxErr=0.0)");

        // phase + team checks, all headless: join enough players to trigger the countdown, then run it out
        java.util.UUID[] ids = {java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), java.util.UUID.randomUUID()};
        String t0 = game.join(ids[0]);
        String t1 = game.join(ids[1]);
        String t2 = game.join(ids[2]);
        System.out.println("[selftest] join -> " + t0 + ", " + t1 + ", " + t2
                + "  state=" + game.state() + " countdown=" + game.countdown());
        while (game.state() != BedwarsGame.State.PLAYING) game.tick();
        System.out.println("[selftest] countdown finished at tick " + game.ticks() + " -> " + game.state());

        for (int i = 0; i < ticks; i++) game.tick();

        System.out.println("[selftest] map=" + map.family() + "/" + map.name()
                + " category=" + (game.speed() == null ? "default" : game.speed().label())
                + " ticks=" + ticks + " teams=" + arena.teamSpawns().size() + " world=" + arena.loadReport()
                + " forges=" + game.forges().size());
        int total = 0;
        for (TeamForge f : game.forges()) total += f.ironProduced();
        System.out.println("[selftest] report: " + game.report());
        // beds and win detection: break every bed but one and the survivor is the winner
        java.util.List<String> all = new java.util.ArrayList<String>(game.teams().keySet());
        String keep = all.get(all.size() - 1);
        int broke = 0;
        for (String team : all) {
            if (team.equals(keep)) continue;
            if (game.breakBed(team) != null) broke++;
            // a bedless team with players is still alive; take its players off the field as well
            for (java.util.UUID id : new java.util.ArrayList<java.util.UUID>(game.teams().get(team))) game.leave(id);
        }
        System.out.println("[selftest] beds: " + game.bedsAlive() + "/" + all.size() + " left after breaking "
                + broke + " -> alive=" + game.aliveTeams() + " winner=" + game.winner() + " (expected " + keep + ")");

        // sidebar: the plain-text lines, and that the Minestom Sidebar builds from them without a viewer
        java.util.List<String> lines = BedwarsScoreboard.lines(game);
        BedwarsScoreboard sb = new BedwarsScoreboard(game);
        sb.update();   // a second rebuild must not trip over the previous lines
        System.out.println("[selftest] scoreboard: " + lines.size() + " lines, first='" + lines.get(0)
                + "', beds='" + lines.get(lines.size() - 1) + "', sidebarLines=" + sb.sidebar().getLines().size());

        // geometry probe: what is under and at the first team spawn
        net.minestom.server.coordinate.Pos sp = arena.defaultSpawn();
        int bx = (int) Math.floor(sp.x()), by = (int) Math.floor(sp.y()), bz = (int) Math.floor(sp.z());
        System.out.println("[selftest] spawn block: " + arena.instance().getBlock(bx, by, bz).name()
                + "  below: " + arena.instance().getBlock(bx, by - 1, bz).name()
                + "  two below: " + arena.instance().getBlock(bx, by - 2, bz).name());
        System.out.println("[selftest] ingots in " + ticks + " ticks = " + total
                + (arena.teamSpawns().isEmpty() ? "" : " over " + arena.teamSpawns().size() + " team(s)"));

        // block states: the legacy data nibble must survive into Minestom properties, through the slime loader and
        // when a player places a block (stairs facing/half, slab half, log axis, torch wall, bed halves, wool colour)
        net.minestom.server.instance.block.Block bsStairs = LegacyBlocks.block(53, 0);
        net.minestom.server.instance.block.Block bsStairsTop = LegacyBlocks.block(53, 4);
        net.minestom.server.instance.block.Block bsSlab = LegacyBlocks.block(44, 8);
        net.minestom.server.instance.block.Block bsLog = LegacyBlocks.block(17, 4);
        net.minestom.server.instance.block.Block bsTorch = LegacyBlocks.block(50, 4);
        net.minestom.server.instance.block.Block bsBedHead = LegacyBlocks.block(26, 10);
        net.minestom.server.instance.block.Block bsBedFoot = LegacyBlocks.block(26, 2);
        net.minestom.server.instance.block.Block bsWool = LegacyBlocks.block(35, 14);
        boolean bsLegacy = "east".equals(bsStairs.getProperty("facing"))
                && "bottom".equals(bsStairs.getProperty("half"))
                && "east".equals(bsStairsTop.getProperty("facing"))
                && "top".equals(bsStairsTop.getProperty("half"))
                && "top".equals(bsSlab.getProperty("type"))
                && "x".equals(bsLog.getProperty("axis"))
                && "wall_torch".equals(bsTorch.name().replace("minecraft:", ""))
                && "north".equals(bsTorch.getProperty("facing"))
                && "head".equals(bsBedHead.getProperty("part"))
                && "foot".equals(bsBedFoot.getProperty("part"))
                && "north".equals(bsBedFoot.getProperty("facing"))
                && "red_wool".equals(bsWool.name().replace("minecraft:", ""));
        // read back through setBlock/getBlock too
        int bsx = 300, bsy = 200, bsz = 300;
        arena.instance().setBlock(bsx, bsy, bsz, bsStairs);
        net.minestom.server.instance.block.Block bsRead = arena.instance().getBlock(bsx, bsy, bsz);
        boolean bsRoundTrip = "east".equals(bsRead.getProperty("facing"))
                && "bottom".equals(bsRead.getProperty("half"));

        // player placement state (yaw 270 looks east)
        net.minestom.server.instance.block.Block bsPlaced = BlockPlacement.state(
                net.minestom.server.instance.block.Block.fromKey("minecraft:oak_stairs"),
                net.minestom.server.instance.block.BlockFace.TOP, 0.25, 270f);
        net.minestom.server.instance.block.Block bsPlacedTop = BlockPlacement.state(
                net.minestom.server.instance.block.Block.fromKey("minecraft:oak_stairs"),
                net.minestom.server.instance.block.BlockFace.NORTH, 0.75, 270f);
        net.minestom.server.instance.block.Block bsPlacedSlab = BlockPlacement.state(
                net.minestom.server.instance.block.Block.fromKey("minecraft:oak_slab"),
                net.minestom.server.instance.block.BlockFace.NORTH, 0.75, 0f);
        net.minestom.server.instance.block.Block bsPlacedLog = BlockPlacement.state(
                net.minestom.server.instance.block.Block.fromKey("minecraft:oak_log"),
                net.minestom.server.instance.block.BlockFace.EAST, 0.5, 0f);
        net.minestom.server.instance.block.Block bsPlacedTorch = BlockPlacement.state(
                net.minestom.server.instance.block.Block.fromKey("minecraft:torch"),
                net.minestom.server.instance.block.BlockFace.NORTH, 0.5, 0f);
        net.minestom.server.instance.block.Block bsPlacedLadder = BlockPlacement.state(
                net.minestom.server.instance.block.Block.fromKey("minecraft:ladder"),
                net.minestom.server.instance.block.BlockFace.WEST, 0.5, 0f);
        boolean bsPlace = "east".equals(bsPlaced.getProperty("facing"))
                && "bottom".equals(bsPlaced.getProperty("half"))
                && "east".equals(bsPlacedTop.getProperty("facing"))
                && "top".equals(bsPlacedTop.getProperty("half"))
                && "top".equals(bsPlacedSlab.getProperty("type"))
                && "x".equals(bsPlacedLog.getProperty("axis"))
                && "wall_torch".equals(bsPlacedTorch.name().replace("minecraft:", ""))
                && "north".equals(bsPlacedTorch.getProperty("facing"))
                && "west".equals(bsPlacedLadder.getProperty("facing"));

        // slime loader: put a synthetic section through SlimeWorldBuilder and read it back
        net.minestom.server.instance.InstanceContainer bsProbe =
                MinecraftServer.getInstanceManager().createInstanceContainer();
        SlimeReader.Section bsSec = new SlimeReader.Section(300, 300, 4);
        bsPut(bsSec, 0, 0, 0, 53, 0);       // oak stairs facing east, bottom
        bsPut(bsSec, 1, 0, 0, 53, 4);       // oak stairs facing east, top
        bsPut(bsSec, 2, 0, 0, 44, 8);       // stone slab top
        bsPut(bsSec, 3, 0, 0, 17, 4);       // oak log axis x
        bsPut(bsSec, 4, 0, 0, 50, 4);       // wall torch facing north
        bsPut(bsSec, 5, 0, 0, 26, 2);       // bed foot facing north
        bsPut(bsSec, 6, 0, 0, 26, 10);      // bed head facing north
        bsPut(bsSec, 7, 0, 0, 35, 14);      // red wool
        bsPut(bsSec, 8, 0, 0, 64, 0);       // oak door lower facing east
        bsPut(bsSec, 8, 1, 0, 64, 8);       // oak door upper (facing copied from lower)
        SlimeWorldBuilder.place(bsProbe, java.util.List.of(bsSec));
        int bsBaseX = 300 * 16, bsBaseY = 4 * 16, bsBaseZ = 300 * 16;
        net.minestom.server.instance.block.Block bsLStairs = bsProbe.getBlock(bsBaseX, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLTop = bsProbe.getBlock(bsBaseX + 1, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLSlab = bsProbe.getBlock(bsBaseX + 2, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLLog = bsProbe.getBlock(bsBaseX + 3, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLTorch = bsProbe.getBlock(bsBaseX + 4, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLBedFoot = bsProbe.getBlock(bsBaseX + 5, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLBedHead = bsProbe.getBlock(bsBaseX + 6, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLWool = bsProbe.getBlock(bsBaseX + 7, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLDoor = bsProbe.getBlock(bsBaseX + 8, bsBaseY, bsBaseZ);
        net.minestom.server.instance.block.Block bsLUpper = bsProbe.getBlock(bsBaseX + 8, bsBaseY + 1, bsBaseZ);
        boolean bsLoaded = "east".equals(bsLStairs.getProperty("facing"))
                && "bottom".equals(bsLStairs.getProperty("half"))
                && "east".equals(bsLTop.getProperty("facing"))
                && "top".equals(bsLTop.getProperty("half"))
                && "top".equals(bsLSlab.getProperty("type"))
                && "x".equals(bsLLog.getProperty("axis"))
                && "wall_torch".equals(bsLTorch.name().replace("minecraft:", ""))
                && "north".equals(bsLTorch.getProperty("facing"))
                && "foot".equals(bsLBedFoot.getProperty("part"))
                && "head".equals(bsLBedHead.getProperty("part"))
                && "north".equals(bsLBedHead.getProperty("facing"))
                && "red_wool".equals(bsLWool.name().replace("minecraft:", ""))
                && "east".equals(bsLDoor.getProperty("facing"))
                && "east".equals(bsLUpper.getProperty("facing"))
                && "upper".equals(bsLUpper.getProperty("half"));
        System.out.println("[selftest] block states: legacy=" + bsLegacy + " roundTrip=" + bsRoundTrip
                + " placed=" + bsPlace + " loaded=" + bsLoaded
                + " stairs=" + bsRead.name() + bsRead.properties()
                + " (expect true true true true; loaded stairs facing east)");

        // reverse: block -> legacy id:data must carry the same orientation for replays and recordings
        boolean bsEncode = bsPacked(LegacyBlocks.block(53, 1), 53, 1)
                && bsPacked(LegacyBlocks.block(53, 4), 53, 4)
                && bsPacked(LegacyBlocks.block(44, 8), 44, 8)
                && bsPacked(LegacyBlocks.block(17, 4), 17, 4)
                && bsPacked(LegacyBlocks.block(50, 4), 50, 4)
                && bsPacked(LegacyBlocks.block(26, 10), 26, 10)
                && bsPacked(LegacyBlocks.block(64, 0), 64, 0)
                && bsPacked(LegacyBlocks.block(64, 8), 64, 8)
                && bsPacked(LegacyBlocks.block(65, 4), 65, 4)
                && bsPacked(LegacyBlocks.block(35, 14), 35, 14);
        System.out.println("[selftest] block state encode: " + bsEncode
                + " stairs=" + java.util.Arrays.toString(net.h2020.api.core.LegacyIds.blockPacked(
                        LegacyBlocks.block(53, 1)))
                + " slabTop=" + java.util.Arrays.toString(net.h2020.api.core.LegacyIds.blockPacked(
                        LegacyBlocks.block(44, 8)))
                + " (expect true; stairs=[53, 1]; slabTop=[44, 8])");

        // team upgrades: protection tiers and their next cost, and forge level changing that forge's cadence
        String upTeam = game.teams().keySet().iterator().next();
        TeamForge upForge = null;
        for (TeamForge f : game.forges()) if (f.team().equals(upTeam)) upForge = f;
        double beforeForge = upForge == null ? -1 : upForge.ironIntervalTicks();
        game.buyUpgrade(upTeam, Upgrades.PROTECTION);
        game.buyUpgrade(upTeam, Upgrades.PROTECTION);
        int protLevel = game.upgradeLevel(upTeam, Upgrades.PROTECTION);
        int nextCost = game.nextUpgradeCost(upTeam, Upgrades.PROTECTION, false);
        game.buyUpgrade(upTeam, Upgrades.FORGE);
        double afterForge = upForge == null ? -1 : upForge.ironIntervalTicks();
        System.out.println("[selftest] upgrades: protection=" + protLevel + " nextCost=" + nextCost
                + " forgeInterval " + beforeForge + " -> " + afterForge);
        System.out.println("[selftest] fluids: " + net.minestom.server.instance.block.Block.fromKey("minecraft:water").name()
                + ", " + net.minestom.server.instance.block.Block.fromKey("minecraft:lava").name());
        net.minestom.server.coordinate.Vec chaseStep = MobGadgets.stepToward(
                new net.minestom.server.coordinate.Pos(0, 64, 0),
                new net.minestom.server.coordinate.Pos(3, 64, 4), 0.25);
        System.out.println("[selftest] mob chase step: x=" + Math.round(chaseStep.x() * 1000) / 1000.0 + " z="
                + Math.round(chaseStep.z() * 1000) / 1000.0 + " y=" + chaseStep.y()
                + " (expect 0.15, 0.2, 0.0)");
        net.minestom.server.entity.Entity bug = MobGadgets.spawnBedbug(game.arena().instance(),
                game.teamSpawn(upTeam));
        System.out.println("[selftest] bedbug: type=" + bug.getEntityType().name() + " name="
                + net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(bug.getCustomName())
                + " lifeTicks=" + MobGadgets.BEDBUG_TICKS);
        java.util.List<int[]> towerCells = PopUpTowerGadget.cells(0, 0, 0, 1, 0);
        boolean roofGap = true;
        for (int[] c : towerCells) if (c[0] == 1 && c[1] == 3 && c[2] == 0) roofGap = false;
        net.minestom.server.inventory.Inventory tc = new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "team chest");
        net.minestom.server.item.ItemStack tcLeft = TeamChest.deposit(tc,
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.WHITE_WOOL, 64));
        System.out.println("[selftest] team chest: leftoverAir=" + tcLeft.isAir() + " woolInChest="
                + Shop.count(tc, net.minestom.server.item.Material.WHITE_WOOL)
                + " swordKept=" + TeamChest.keep(net.minestom.server.item.Material.IRON_SWORD)
                + " woolKept=" + TeamChest.keep(net.minestom.server.item.Material.WHITE_WOOL)
                + " line=" + TeamChest.line(net.minestom.server.item.Material.IRON_INGOT, 16, 64, false));
        net.minestom.server.inventory.Inventory tci = game.teamChest(upTeam);
        net.minestom.server.item.ItemStack tciLeft = TeamChest.deposit(tci,
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 16));
        net.minestom.server.coordinate.Pos bedP2 = game.bedPos(upTeam);
        System.out.println("[selftest] team chest inventory: leftoverAir=" + tciLeft.isAir() + " iron="
                + Shop.count(tci, net.minestom.server.item.Material.IRON_INGOT) + " teamAtBed="
                + game.teamAtBlock((int) bedP2.x(), (int) bedP2.y(), (int) bedP2.z()));

        // bot containers: open a team chest, shift-click a stack in and back out, then buy from the shop menu
        Bot cbot = new Bot("ContainerTest");
        cbot.spawn(arena.instance(), game.teamSpawn(upTeam));
        String cteam = game.join(cbot.uuid());
        net.minestom.server.coordinate.Pos cbed = game.bedPos(cteam);
        int cx = (int) Math.floor(cbed.x()) + 2, cy = (int) Math.floor(cbed.y()) + 2, cz = (int) Math.floor(cbed.z());
        net.minestom.server.instance.block.Block saved = arena.instance().getBlock(cx, cy, cz);
        arena.instance().setBlock(cx, cy, cz, net.minestom.server.instance.block.Block.CHEST);
        // a chest block is a real position-bound container: bind the handler and open its per-block inventory
        game.chestInventory(cx, cy, cz);
        net.minestom.server.inventory.Inventory realChest = game.chestInventory(cx, cy, cz);
        realChest.clear();
        int goldBefore = Shop.count(realChest, net.minestom.server.item.Material.GOLD_INGOT);
        cbot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.GOLD_INGOT, 12));
        net.h2020.minestom.ai.compat.block.Block chestBlock = new net.h2020.minestom.ai.compat.block.Block(
                net.h2020.minestom.ai.compat.World.of(arena.instance()), cx, cy, cz);
        cbot.controller().openContainer(chestBlock);
        boolean viewPersistent = cbot.player().getOpenInventory() == cbot.player().getOpenInventory();
        cbot.controller().clickWindow(net.h2020.minestom.ai.inv.Inv.rawSlotInContainer(27, 0), 0, 1);
        int goldIn = Shop.count(realChest, net.minestom.server.item.Material.GOLD_INGOT) - goldBefore;
        int goldOut = Shop.count(cbot.entity().getInventory(), net.minestom.server.item.Material.GOLD_INGOT);
        cbot.controller().clickWindow(0, 0, 1);
        int goldBack = Shop.count(cbot.entity().getInventory(), net.minestom.server.item.Material.GOLD_INGOT);
        int goldLeft = Shop.count(realChest, net.minestom.server.item.Material.GOLD_INGOT) - goldBefore;
        cbot.controller().closeWindow();
        System.out.println("[selftest] bot chest: open=" + viewPersistent + " shiftIn=" + goldIn
                + " chest/left=" + goldOut + " shiftOut=" + goldBack + " chest=" + goldLeft
                + " (expect true, 12, 0, 12, 0)");
        cbot.entity().getInventory().clear();
        cbot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.IRON_INGOT, 10));
        cbot.controller().openShopMenu();
        boolean menuHolder = cbot.player().getOpenInventory().getTopInventory().getHolder()
                instanceof net.h2020.minestom.ai.api.gui.Menu;
        cbot.controller().clickWindow(1, 0, 0);   // Blocks tab (Bukkit layout: tabs 0..7)
        cbot.controller().clickWindow(19, 0, 0);   // WOOL: 4 iron -> 16 wool (first item slot is 19)
        int ironLeft = Shop.count(cbot.entity().getInventory(), net.minestom.server.item.Material.IRON_INGOT);
        int wool = Shop.count(cbot.entity().getInventory(), TeamColors.wool(cteam));
        cbot.controller().closeWindow();
        System.out.println("[selftest] bot shop click: menu=" + menuHolder + " iron=" + ironLeft
                + " wool=" + wool + " team=" + cteam + " (expect true, 6, 16)");
        // team chest opening: right-click opens the shared inventory (even with a stack held, like Bukkit)
        cbot.entity().closeInventory();
        cbot.entity().getInventory().clear();
        realChest.clear();
        net.minestom.server.event.player.PlayerBlockInteractEvent chestOpen =
                new net.minestom.server.event.player.PlayerBlockInteractEvent(cbot.entity(),
                        net.minestom.server.entity.PlayerHand.MAIN, arena.instance(),
                        net.minestom.server.instance.block.Block.CHEST,
                        new net.minestom.server.coordinate.BlockVec(cx, cy, cz),
                        new net.minestom.server.coordinate.Vec(cx + 0.5, cy + 0.5, cz + 0.5),
                        net.minestom.server.instance.block.BlockFace.NORTH);
        MinecraftServer.getGlobalEventHandler().call(chestOpen);
        boolean chestOpened = cbot.entity().getOpenInventory() == realChest;
        cbot.entity().closeInventory();
        cbot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.GOLD_INGOT, 12));
        net.minestom.server.event.player.PlayerBlockInteractEvent chestRightHeld =
                new net.minestom.server.event.player.PlayerBlockInteractEvent(cbot.entity(),
                        net.minestom.server.entity.PlayerHand.MAIN, arena.instance(),
                        net.minestom.server.instance.block.Block.CHEST,
                        new net.minestom.server.coordinate.BlockVec(cx, cy, cz),
                        new net.minestom.server.coordinate.Vec(cx + 0.5, cy + 0.5, cz + 0.5),
                        net.minestom.server.instance.block.BlockFace.NORTH);
        MinecraftServer.getGlobalEventHandler().call(chestRightHeld);
        boolean rightOpenedWithHeld = cbot.entity().getOpenInventory() == realChest;
        int rightDeposited = Shop.count(realChest, net.minestom.server.item.Material.GOLD_INGOT);
        boolean rightHandKept = cbot.entity().getInventory().getItemStack(0).amount() == 12;
        System.out.println("[selftest] team chest open: opened=" + chestOpened + " rightHeldOpens="
                + rightOpenedWithHeld + " deposited=" + rightDeposited + " handKept=" + rightHandKept
                + " (expect true, true, 0, true)");
        // real block-bound chest inventories: handler attached, position-keyed, persistent, team chest resolves to it
        boolean chestHandlerBound = arena.instance().getBlock(cx, cy, cz).handler() instanceof BedwarsChestHandler;
        int c2x = cx, c2y = cy + 1, c2z = cz;
        net.minestom.server.instance.block.Block savedSecond = arena.instance().getBlock(c2x, c2y, c2z);
        arena.instance().setBlock(c2x, c2y, c2z, net.minestom.server.instance.block.Block.CHEST);
        net.minestom.server.inventory.Inventory secondChest = game.chestInventory(c2x, c2y, c2z);
        secondChest.clear();
        secondChest.addItemStack(net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.DIAMOND, 3));
        boolean chestSeparate = secondChest != realChest
                && Shop.count(realChest, net.minestom.server.item.Material.DIAMOND) == 0
                && Shop.count(secondChest, net.minestom.server.item.Material.DIAMOND) == 3;
        boolean chestPersists = game.chestInventory(cx, cy, cz) == realChest
                && game.chestInventory(c2x, c2y, c2z) == secondChest;
        net.minestom.server.coordinate.Pos teamChestPos = game.teamChestPos(upTeam);
        boolean teamChestBound = teamChestPos == null
                || game.teamChest(upTeam) == game.chestInventory(teamChestPos.blockX(),
                teamChestPos.blockY(), teamChestPos.blockZ());
        System.out.println("[selftest] team chest blocks: handler=" + chestHandlerBound + " separate="
                + chestSeparate + " persistent=" + chestPersists + " teamBound=" + teamChestBound
                + " teamPos=" + (teamChestPos == null ? "none"
                : teamChestPos.blockX() + "," + teamChestPos.blockY() + "," + teamChestPos.blockZ())
                + " (expect handler=true, separate=true, persistent=true, teamBound=true)");
        arena.instance().setBlock(c2x, c2y, c2z, savedSecond);
        // punch (left click) drives the same rules as Bukkit: empty hand opens, held stack deposits
        cbot.entity().closeInventory();
        cbot.entity().getInventory().clear();
        realChest.clear();
        net.minestom.server.event.player.PlayerStartDiggingEvent chestPunch =
                new net.minestom.server.event.player.PlayerStartDiggingEvent(cbot.entity(), arena.instance(),
                        net.minestom.server.instance.block.Block.CHEST,
                        new net.minestom.server.coordinate.BlockVec(cx, cy, cz),
                        net.minestom.server.instance.block.BlockFace.NORTH);
        MinecraftServer.getGlobalEventHandler().call(chestPunch);
        boolean punchOpened = cbot.entity().getOpenInventory() == realChest && chestPunch.isCancelled();
        cbot.entity().closeInventory();
        cbot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.GOLD_INGOT, 12));
        net.minestom.server.event.player.PlayerStartDiggingEvent punchDeposit =
                new net.minestom.server.event.player.PlayerStartDiggingEvent(cbot.entity(), arena.instance(),
                        net.minestom.server.instance.block.Block.CHEST,
                        new net.minestom.server.coordinate.BlockVec(cx, cy, cz),
                        net.minestom.server.instance.block.BlockFace.NORTH);
        MinecraftServer.getGlobalEventHandler().call(punchDeposit);
        int punchDeposited = Shop.count(realChest, net.minestom.server.item.Material.GOLD_INGOT);
        boolean punchHandEmpty = cbot.entity().getInventory().getItemStack(0).isAir();
        System.out.println("[selftest] team chest punch: opened=" + punchOpened + " deposited="
                + punchDeposited + " handEmpty=" + punchHandEmpty + " cancelled=" + punchDeposit.isCancelled()
                + " (expect true, 12, true, true)");
        // ender chest rejects the first-tier tool, and Bed Wars menus cancel moves in the pre-click event
        net.minestom.server.inventory.Inventory enderTest = game.enderChest(cbot.uuid());
        cbot.entity().getInventory().setCursorItem(
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.WOODEN_SWORD));
        cbot.entity().openInventory(enderTest);
        net.minestom.server.event.inventory.InventoryPreClickEvent enderClick =
                new net.minestom.server.event.inventory.InventoryPreClickEvent(enderTest, cbot.entity(),
                        new net.minestom.server.inventory.click.Click.Left(0));
        MinecraftServer.getGlobalEventHandler().call(enderClick);
        boolean enderBlocked = enderClick.isCancelled() && enderTest.getItemStack(0).isAir();
        cbot.entity().getInventory().setCursorItem(net.minestom.server.item.ItemStack.AIR);
        cbot.entity().closeInventory();
        net.minestom.server.inventory.Inventory menuTest = UpgradeMenu.build(game, cteam);
        cbot.entity().openInventory(menuTest);
        net.minestom.server.event.inventory.InventoryPreClickEvent bwMenuClick =
                new net.minestom.server.event.inventory.InventoryPreClickEvent(menuTest, cbot.entity(),
                        new net.minestom.server.inventory.click.Click.Left(10));
        MinecraftServer.getGlobalEventHandler().call(bwMenuClick);
        boolean bwMenuCancelled = bwMenuClick.isCancelled();
        cbot.entity().closeInventory();
        System.out.println("[selftest] chest/menu clicks: enderBlocked=" + enderBlocked
                + " menuCancelled=" + bwMenuCancelled + " (expect true, true)");
        arena.instance().setBlock(cx, cy, cz, saved);
        game.leave(cbot.uuid());
        cbot.remove();
        System.out.println("[selftest] popup tower: cells=" + towerCells.size() + " roofGapOpen=" + roofGap
                + " (expect 35, true)");
        System.out.println("[selftest] sponge radius: run0=" + SpongeGadget.radiusFor(0) + " run3="
                + SpongeGadget.radiusFor(3) + " run5=" + SpongeGadget.radiusFor(5) + " (expect 1, 4, 4)");
        System.out.println("[selftest] bridge egg: aquaWool=" + TeamColors.wool("aqua").name()
                + " gate=" + BridgeEggGadget.trailPlaces(2.0, 5) + "," + BridgeEggGadget.trailPlaces(2.5, 5)
                + "," + BridgeEggGadget.trailPlaces(10, 41) + " (expect light_blue_wool, false,true,false)");
        net.minestom.server.coordinate.Vec eye0 = new net.minestom.server.coordinate.Vec(0, 0, 0);
        net.minestom.server.coordinate.Vec look0 = new net.minestom.server.coordinate.Vec(1, 0, 0);
        System.out.println("[selftest] deflect cone: front=" + FireballGadget.inFront(eye0, look0,
                new net.minestom.server.coordinate.Vec(2, 0, 0), 3.4)
                + " diag=" + FireballGadget.inFront(eye0, look0,
                new net.minestom.server.coordinate.Vec(2, 2, 0), 3.4)
                + " behind=" + FireballGadget.inFront(eye0, look0,
                new net.minestom.server.coordinate.Vec(-2, 0, 0), 3.4)
                + " far=" + FireballGadget.inFront(eye0, look0,
                new net.minestom.server.coordinate.Vec(5, 0, 0), 3.4)
                + " (expect true, true, false, false)");
        net.minestom.server.coordinate.Vec fb = FireballGadget.flightVelocity(
                new net.minestom.server.coordinate.Vec(3, 4, 0));
        System.out.println("[selftest] fireball velocity: " + Math.round(fb.x() * 1000) / 1000.0 + ", "
                + Math.round(fb.y() * 1000) / 1000.0 + " speed="
                + Math.round(Math.sqrt(fb.x() * fb.x() + fb.y() * fb.y()) * 1000) / 1000.0
                + " (expect 0.806, 1.075, 1.344)");
        Bot fbShooter = new Bot("FbShooter");
        fbShooter.spawn(game.arena().instance(), game.teamSpawn(upTeam));
        Bot fbDeflector = new Bot("FbDeflector");
        fbDeflector.spawn(game.arena().instance(), game.teamSpawn(upTeam));
        net.minestom.server.entity.EntityProjectile fbProj = FireballGadget.launch(fbShooter.entity());
        boolean fbOwnerShooter = fbProj != null && fbShooter.uuid().equals(FireballGadget.owner(fbProj));
        net.minestom.server.coordinate.Pos dpos = fbDeflector.entity().getPosition();
        net.minestom.server.coordinate.Vec dlook = dpos.direction();
        net.minestom.server.coordinate.Pos fbPos = new net.minestom.server.coordinate.Pos(
                dpos.x() + dlook.x() * 2, dpos.y() + fbDeflector.entity().getEyeHeight() + dlook.y() * 2,
                dpos.z() + dlook.z() * 2);
        if (fbProj != null) fbProj.teleport(fbPos).join();
        boolean fbDeflected = FireballGadget.deflect(fbDeflector.entity());
        boolean fbOwnerDeflector = fbProj != null && fbDeflector.uuid().equals(FireballGadget.owner(fbProj));
        net.minestom.server.entity.Player fbCredited = fbProj == null ? null : game.creditedAttacker(fbProj);
        boolean fbCreditOk = fbCredited != null && fbDeflector.uuid().equals(fbCredited.getUuid());
        System.out.println("[selftest] fireball deflect credit: ownerShooter=" + fbOwnerShooter
                + " deflected=" + fbDeflected + " ownerDeflector=" + fbOwnerDeflector
                + " credited=" + fbCreditOk + " (expect true,true,true,true)");
        if (fbProj != null) fbProj.remove();
        fbShooter.remove();
        fbDeflector.remove();

        // Polyp's 1.8 fall damage formula comes from the live global DAMAGE profile; evaluate it headless
        io.github.term4.polyp.MechanicsProfile liveProfile =
                io.github.term4.polyp.Polyp.getInstance().profiles().global();
        io.github.term4.polyp.mechanics.explosion.ExplosionConfig liveExplosion =
                liveProfile == null ? null : liveProfile.get(io.github.term4.polyp.MechanicsKeys.EXPLOSION);
        io.github.term4.polyp.mechanics.explosion.TntConfig liveTnt =
                liveProfile == null ? null : liveProfile.get(io.github.term4.polyp.MechanicsKeys.TNT);
        boolean polypExplosionInstalled = io.github.term4.polyp.Polyp.getInstance()
                .module(io.github.term4.polyp.mechanics.explosion.ExplosionSystem.class) != null;
        Double exBase = liveExplosion == null || liveExplosion.baseKnockback == null
                ? null : liveExplosion.baseKnockback.constantOrNull();
        Double exFlat = liveExplosion == null || liveExplosion.flatDamage == null
                ? null : liveExplosion.flatDamage.constantOrNull();
        Integer tntFuse = liveTnt == null || liveTnt.fuseTicks == null
                ? null : liveTnt.fuseTicks.constantOrNull();
        Boolean tntIgniteOnPlace = liveTnt == null || liveTnt.igniteOnPlace == null
                ? null : liveTnt.igniteOnPlace.constantOrNull();
        System.out.println("[selftest] polyp explosions: installed=" + polypExplosionInstalled
                + " baseKb=" + exBase + " flatDamage=" + exFlat + " tntFuse=" + tntFuse
                + " igniteOnPlace=" + tntIgniteOnPlace + " (expect true, 0.8, 2.0, 50, false)");
        boolean compatSet = liveProfile != null
                && liveProfile.get(io.github.term4.polyp.MechanicsKeys.COMPAT) != null;
        boolean fixesSet = liveProfile != null
                && liveProfile.get(io.github.term4.polyp.MechanicsKeys.FIXES) != null;
        boolean fixesInstalled = io.github.term4.polyp.Polyp.getInstance()
                .module(io.github.term4.polyp.platform.fixes.FixesSystem.class) != null;
        boolean vriInstalled = io.github.term4.polyp.Polyp.getInstance()
                .module(io.github.term4.polyp.vri.Vri.class) != null;
        io.github.term4.polyp.mechanics.projectile.ProjectileSystem polypProjectiles =
                io.github.term4.polyp.Polyp.getInstance()
                        .module(io.github.term4.polyp.mechanics.projectile.ProjectileSystem.class);
        boolean polypFireballArmed = polypProjectiles != null
                && polypProjectiles.armed(io.github.term4.polyp.mechanics.projectile.types.Fireball.KEY, null);
        System.out.println("[selftest] polyp HR wiring: compat=" + compatSet + " fixes=" + fixesSet
                + " fixesSystem=" + fixesInstalled + " vri=" + vriInstalled
                + " fireballArmed=" + polypFireballArmed
                + " (expect true, true, true, true, true)");
        io.github.term4.polyp.mechanics.damage.DamageConfig liveDamage =
                liveProfile == null ? null : liveProfile.get(io.github.term4.polyp.MechanicsKeys.DAMAGE);
        java.util.function.DoubleFunction<Float> polypFall = d -> {
            io.github.term4.polyp.mechanics.damage.DamageSnapshot snap =
                    io.github.term4.polyp.mechanics.damage.DamageSnapshot
                            .of(null, io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.INSTANCE)
                            .withDetail(io.github.term4.polyp.mechanics.damage.types.fall.FallDetail.of((float) d))
                            .withConfig(liveDamage);
            return io.github.term4.polyp.mechanics.damage.DamageConfigResolver.DamageContext
                    .of(snap, null).baseAmount();
        };
        System.out.println("[selftest] fall damage: 3 blocks=" + polypFall.apply(3.0)
                + " 4 blocks=" + polypFall.apply(4.0) + " 10 blocks=" + polypFall.apply(10.0)
                + " (expect 0.0, 1.0, 7.0)");
        Bot fallBot = new Bot("FallBot");
        fallBot.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.entity.Player fallP = fallBot.entity();
        net.minestom.server.coordinate.Pos fallBase = fallP.getPosition();
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(fallP);
        selftestMove(fallP, fallBase.add(0, 10, 0), false);
        selftestMove(fallP, fallBase, false);
        float trackedFall = io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.fallDistance(fallP);
        selftestMove(fallP, fallBase, true);
        float repeatedLanding = io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.fallDistance(fallP);
        System.out.println("[selftest] fall tracking: 64->74->64 = " + trackedFall
                + " repeatedLanding=" + repeatedLanding + " (expect 10.0, 0.0)");
        fallBot.remove();

        // item pickup: event-driven via PickupItemEvent (the scan callback removes the item when not cancelled)
        Bot pickupBot = new Bot("PickupBot");
        pickupBot.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.entity.Player pickP = pickupBot.entity();
        net.minestom.server.inventory.PlayerInventory pinv = pickP.getInventory();
        // drive the events directly; stop server ticks from racing the test with the real scan
        pickP.setCanPickupItem(false);
        pinv.clear();
        net.minestom.server.event.item.PickupItemEvent delayEv = new net.minestom.server.event.item.PickupItemEvent(
                pickP, new net.minestom.server.entity.ItemEntity(
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 3)));
        net.minestom.server.entity.ItemEntity pDelay = delayEv.getItemEntity();
        pDelay.setPickupDelay(java.time.Duration.ofMillis(500));
        pDelay.setInstance(Lobby.instance(), pickP.getPosition().add(0, 0.5, 0)).join();
        net.minestom.server.event.EventDispatcher.callCancellable(delayEv, pDelay::remove);
        boolean delaySkipped = delayEv.isCancelled() && !pDelay.isRemoved()
                && Shop.count(pinv, net.minestom.server.item.Material.IRON_INGOT) == 0;
        pDelay.remove();
        // normal pickup through PickupItemEvent: listener adds the stack, scan callback removes the entity
        net.minestom.server.entity.ItemEntity pItem = new net.minestom.server.entity.ItemEntity(
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 3));
        pItem.setPickupDelay(java.time.Duration.ZERO);
        pItem.setInstance(Lobby.instance(), pickP.getPosition().add(1.8, 0.5, 0)).join();
        net.minestom.server.event.item.PickupItemEvent pickupEv =
                new net.minestom.server.event.item.PickupItemEvent(pickP, pItem);
        net.minestom.server.event.EventDispatcher.callCancellable(pickupEv, pItem::remove);
        boolean eventPicked = !pickupEv.isCancelled() && pItem.isRemoved()
                && Shop.count(pinv, net.minestom.server.item.Material.IRON_INGOT) == 3;
        // partial room is not enough: Swofty's boolean addItemStack is all-or-nothing, so the whole stack stays
        pinv.clear();
        for (int i = 0; i < pinv.getInnerSize(); i++)
            pinv.setItemStack(i, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.STONE_SWORD));
        pinv.setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.IRON_INGOT, 60));
        net.minestom.server.entity.ItemEntity pPart = new net.minestom.server.entity.ItemEntity(
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 10));
        pPart.setPickupDelay(java.time.Duration.ZERO);
        pPart.setInstance(Lobby.instance(), pickP.getPosition().add(0, 0.5, 0)).join();
        net.minestom.server.event.item.PickupItemEvent partEv =
                new net.minestom.server.event.item.PickupItemEvent(pickP, pPart);
        net.minestom.server.event.EventDispatcher.callCancellable(partEv, pPart::remove);
        boolean partialKept = partEv.isCancelled() && !pPart.isRemoved()
                && pPart.getItemStack().amount() == 10 && pinv.getItemStack(0).amount() == 60;
        pPart.remove();
        // completely full: cancelled event keeps the item entity untouched
        pinv.clear();
        for (int i = 0; i < pinv.getInnerSize(); i++)
            pinv.setItemStack(i, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.STONE_SWORD));
        net.minestom.server.entity.ItemEntity pFullInv = new net.minestom.server.entity.ItemEntity(
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.DIAMOND, 2));
        pFullInv.setPickupDelay(java.time.Duration.ZERO);
        pFullInv.setInstance(Lobby.instance(), pickP.getPosition().add(0, 0.5, 0)).join();
        net.minestom.server.event.item.PickupItemEvent fullInvEv =
                new net.minestom.server.event.item.PickupItemEvent(pickP, pFullInv);
        net.minestom.server.event.EventDispatcher.callCancellable(fullInvEv, pFullInv::remove);
        boolean fullInvStays = fullInvEv.isCancelled() && !pFullInv.isRemoved()
                && pFullInv.getItemStack().amount() == 2
                && Shop.count(pinv, net.minestom.server.item.Material.DIAMOND) == 0;
        pFullInv.remove();
        // spectator: cancelled even with an empty inventory, so the item stays on the ground
        pinv.clear();
        pickP.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
        net.minestom.server.entity.ItemEntity pSpec = new net.minestom.server.entity.ItemEntity(
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 1));
        pSpec.setPickupDelay(java.time.Duration.ZERO);
        pSpec.setInstance(Lobby.instance(), pickP.getPosition().add(0, 0.5, 0)).join();
        net.minestom.server.event.item.PickupItemEvent specEv =
                new net.minestom.server.event.item.PickupItemEvent(pickP, pSpec);
        net.minestom.server.event.EventDispatcher.callCancellable(specEv, pSpec::remove);
        boolean spectatorSkipped = specEv.isCancelled() && !pSpec.isRemoved()
                && Shop.count(pinv, net.minestom.server.item.Material.IRON_INGOT) == 0;
        pSpec.remove();
        pickP.setGameMode(net.minestom.server.entity.GameMode.ADVENTURE);
        pickupBot.remove();
        System.out.println("[selftest] item pickup: eventPickup=" + eventPicked
                + " delaySkipped=" + delaySkipped + " partialKept=" + partialKept
                + " fullInvStays=" + fullInvStays + " spectatorSkipped=" + spectatorSkipped
                + " (expect true, true, true, true, true)");

        // item drop: Minestom's drop packet clears the held stack but spawns nothing; the core ItemDrop listener
        // spawns a DroppedItemEntity (1.8 velocity, 40-tick pickup delay, 6000-tick despawn), and pickup works.
        Bot dropBot = new Bot("DropBot");
        dropBot.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.entity.Player dropP = dropBot.entity();
        dropP.getInventory().clear();
        dropP.setHeldItemSlot((byte) 0);
        dropP.getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.DIAMOND, 5));
        net.minestom.server.coordinate.Pos dropAt = dropP.getPosition();
        net.minestom.server.listener.PlayerActionListener.playerActionListener(
                new net.minestom.server.network.packet.client.play.ClientPlayerActionPacket(
                        net.minestom.server.network.packet.client.play.ClientPlayerActionPacket.Status.DROP_ITEM,
                        new net.minestom.server.coordinate.BlockVec(0, 0, 0),
                        net.minestom.server.instance.block.BlockFace.NORTH, 0), dropP);
        DroppedItemEntity dropOne = null;
        for (net.minestom.server.entity.Entity e : Lobby.instance().getNearbyEntities(dropAt, 2.0)) {
            if (e instanceof DroppedItemEntity d && !d.isRemoved()
                    && d.getItemStack().material() == net.minestom.server.item.Material.DIAMOND) {
                dropOne = d;
                break;
            }
        }
        double dropSpeed2 = dropOne == null ? 0 : dropOne.getVelocity().x() * dropOne.getVelocity().x()
                + dropOne.getVelocity().y() * dropOne.getVelocity().y()
                + dropOne.getVelocity().z() * dropOne.getVelocity().z();
        boolean dropSingle = dropOne != null && dropOne.getItemStack().amount() == 1
                && dropP.getInventory().getItemStack(0).amount() == 4
                && dropOne.getPickupDelay() >= 1900 && dropSpeed2 > 1.0;
        boolean dropPickup = false;
        if (dropOne != null) {
            dropOne.setPickupDelay(java.time.Duration.ZERO);
            Bot dropPicker = new Bot("DropPicker");
            dropPicker.spawn(Lobby.instance(), dropAt);
            dropPicker.entity().teleport(dropAt).join();
            dropPicker.entity().getInventory().clear();
            dropPicker.entity().update(System.currentTimeMillis());
            dropPickup = dropOne.isRemoved() && Shop.count(dropPicker.entity().getInventory(),
                    net.minestom.server.item.Material.DIAMOND) == 1;
            dropPicker.remove();
        }
        net.minestom.server.listener.PlayerActionListener.playerActionListener(
                new net.minestom.server.network.packet.client.play.ClientPlayerActionPacket(
                        net.minestom.server.network.packet.client.play.ClientPlayerActionPacket.Status.DROP_ITEM_STACK,
                        new net.minestom.server.coordinate.BlockVec(0, 0, 0),
                        net.minestom.server.instance.block.BlockFace.NORTH, 0), dropP);
        int dropStackCount = 0;
        for (net.minestom.server.entity.Entity e : Lobby.instance().getNearbyEntities(dropAt, 2.0))
            if (e instanceof DroppedItemEntity d && !d.isRemoved()
                    && d.getItemStack().material() == net.minestom.server.item.Material.DIAMOND)
                dropStackCount += d.getItemStack().amount();
        boolean dropStack = dropStackCount == 4
                && dropP.getInventory().getItemStack(0).isAir();
        // bot dropHeld goes through ItemDropEvent too: one, then the whole stack
        dropP.getInventory().clear();
        dropP.getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.GOLD_INGOT, 3));
        dropP.setHeldItemSlot((byte) 0);
        dropBot.controller().dropHeld(false);
        boolean botDropOne = dropP.getInventory().getItemStack(0).amount() == 2
                && droppedAmount(Lobby.instance(), dropAt, net.minestom.server.item.Material.GOLD_INGOT) == 1;
        dropBot.controller().dropHeld(true);
        boolean botDropAll = dropP.getInventory().getItemStack(0).isAir()
                && droppedAmount(Lobby.instance(), dropAt, net.minestom.server.item.Material.GOLD_INGOT) == 3;
        // lobby menu items stay in the hand
        dropP.getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                net.minestom.server.item.Material.COMPASS));
        boolean menuDropBlocked = !dropP.dropItem(dropP.getItemInMainHand())
                && dropP.getInventory().getItemStack(0).material() == net.minestom.server.item.Material.COMPASS;
        dropBot.remove();
        for (net.minestom.server.entity.Entity e : new java.util.ArrayList<net.minestom.server.entity.Entity>(
                Lobby.instance().getNearbyEntities(dropAt, 3.0)))
            if (e instanceof DroppedItemEntity) e.remove();
        System.out.println("[selftest] item drop: single=" + dropSingle + " pickup=" + dropPickup
                + " stack=" + dropStack + " botOne=" + botDropOne + " botAll=" + botDropAll
                + " menuBlocked=" + menuDropBlocked + " (expect all true)");

        System.out.println("[selftest] lobby items: visibility=" + LobbyItems.kind(LobbyItems.visibility(false))
                + " compass=" + LobbyItems.kind(net.minestom.server.item.ItemStack.of(
                        net.minestom.server.item.Material.COMPASS))
                + " star=" + LobbyItems.kind(net.minestom.server.item.ItemStack.of(
                        net.minestom.server.item.Material.NETHER_STAR))
                + " sidebar=" + LobbySidebar.lines(5).size() + " lines, players='"
                + LobbySidebar.lines(5).get(8) + "'");
        System.out.println("[selftest] map selector: "
                + MapSelectorMenu.describe(catalog, "bedwars_eight_one", 0));
        System.out.println("[selftest] lobby menus: collectibleCategories=" + LobbyMenus.collectibleCategoryCount()
                + " (expect 10)");

        // per-game lobbies: separate instances/spawns/NPCs, and the Game Menu items connect to each hub
        boolean lobbiesDistinct = true;
        java.util.Set<Object> lobbyInstances = new java.util.HashSet<Object>();
        StringBuilder lobbySummary = new StringBuilder();
        for (String fam : Lobby.GAME_FAMILIES) {
            net.minestom.server.instance.InstanceContainer li = Lobby.instanceFor(fam);
            net.minestom.server.coordinate.Pos ls = Lobby.spawnFor(fam);
            boolean own = li != null && li != Lobby.instance() && ls != null;
            if (own) {
                lobbyInstances.add(li);
                int lbx = (int) Math.floor(ls.x()), lby = (int) Math.floor(ls.y()), lbz = (int) Math.floor(ls.z());
                own = !li.getBlock(lbx, lby - 1, lbz).air();
            }
            lobbiesDistinct &= own;
            if (lobbySummary.length() > 0) lobbySummary.append(" ");
            lobbySummary.append(fam.toLowerCase(java.util.Locale.ROOT)).append("=").append(own ? "ok" : "bad");
        }
        if (lobbyInstances.size() < Lobby.GAME_FAMILIES.length) lobbiesDistinct = false;
        int mainNpcCount = Lobby.npcsFor(Lobby.MAIN) == null ? 0 : Lobby.npcsFor(Lobby.MAIN).count();
        int bwNpcCount = Lobby.npcsFor(Lobby.BEDWARS) == null ? 0 : Lobby.npcsFor(Lobby.BEDWARS).count();
        int swNpcCount = Lobby.npcsFor(Lobby.SKYWARS) == null ? 0 : Lobby.npcsFor(Lobby.SKYWARS).count();
        int duelsNpcCount = Lobby.npcsFor(Lobby.DUELS) == null ? 0 : Lobby.npcsFor(Lobby.DUELS).count();
        int practiceNpcCount = Lobby.npcsFor(Lobby.PRACTICE) == null ? 0 : Lobby.npcsFor(Lobby.PRACTICE).count();
        boolean lobbyNpcsOk = mainNpcCount >= 3 && bwNpcCount >= 4 && swNpcCount >= 4
                && duelsNpcCount >= 4 && practiceNpcCount >= 1;
        boolean menuBedwars = gameMenuTeleports(11, Lobby.BEDWARS);
        boolean menuSkywars = gameMenuTeleports(13, Lobby.SKYWARS);
        boolean menuDuels = gameMenuTeleports(20, Lobby.DUELS);
        boolean menuPractice = gameMenuTeleports(12, Lobby.PRACTICE);
        Bot lobbyItemBot = new Bot("LobbyItemsBot");
        lobbyItemBot.spawn(Lobby.instance(), Lobby.spawn());
        Lobby.send(lobbyItemBot.entity(), Lobby.BEDWARS);
        boolean familyInLobby = waitInstance(lobbyItemBot.entity(), Lobby.instanceFor(Lobby.BEDWARS), 500)
                && Lobby.isInLobby(lobbyItemBot.entity());
        String itemKinds = LobbyItems.kind(lobbyItemBot.entity().getInventory().getItemStack(0)) + ","
                + LobbyItems.kind(lobbyItemBot.entity().getInventory().getItemStack(2)) + ","
                + LobbyItems.kind(lobbyItemBot.entity().getInventory().getItemStack(3));
        boolean familyItems = itemKinds.equals("GAME_MENU,SHOP,MAP_SELECTOR");
        lobbyItemBot.remove();
        System.out.println("[selftest] per-game lobbies: " + lobbySummary + " distinct=" + lobbiesDistinct
                + " npcs=" + mainNpcCount + "/" + bwNpcCount + "/" + swNpcCount + "/" + duelsNpcCount
                + "/" + practiceNpcCount + " npcsOk=" + lobbyNpcsOk
                + " menuBedwars=" + menuBedwars + " menuSkywars=" + menuSkywars + " menuDuels=" + menuDuels
                + " menuPractice=" + menuPractice + " inLobby=" + familyInLobby + " items=" + itemKinds
                + " (expect distinct=true npcsOk=true menu*=true inLobby=true items=GAME_MENU,SHOP,MAP_SELECTOR)");

        // waiting lobby: Bukkit BedwarsGame waiting state machine, line for line
        java.util.Map<String, double[]> wPts = new java.util.LinkedHashMap<String, double[]>();
        wPts.put("team.red.spawn", new double[]{0, 65, 0, 0});
        wPts.put("team.blue.spawn", new double[]{10, 65, 0, 0});
        wPts.put("team.green.spawn", new double[]{0, 65, 10, 0});
        wPts.put("team.yellow.spawn", new double[]{10, 65, 10, 0});
        wPts.put("mid", new double[]{5, 64, 5, 0});
        wPts.put("waiting.lobby", new double[]{5, 75, 5, 0});
        java.util.Map<String, java.util.List<double[]>> wAll = new java.util.LinkedHashMap<String, java.util.List<double[]>>();
        for (java.util.Map.Entry<String, double[]> e : wPts.entrySet())
            wAll.put(e.getKey(), java.util.List.of(e.getValue()));
        MapInfo waitMap = new MapInfo("Waiting Test", "BEDWARS", java.util.List.of(4), null, 100, 0,
                new double[]{-20, 0, -20}, new double[]{20, 100, 20}, wPts, wAll, java.util.List.of());
        Arena waitArena = new Arena(waitMap, MinecraftServer.getInstanceManager().createInstanceContainer(), null);
        BedwarsGame wg = new BedwarsGame(waitArena);
        CaptureConnection waitCap = new CaptureConnection();
        net.minestom.server.entity.Player waitMsg = new net.minestom.server.entity.Player(waitCap,
                new net.minestom.server.network.player.GameProfile(java.util.UUID.randomUUID(), "WaitCap"));
        waitMsg.setInstance(waitArena.instance(), waitArena.defaultSpawn()).join();
        MinecraftServerPlayers.trackBot(waitMsg);
        // the first-join line carries the player's rank colour; pin it so the default-rank config cannot change the fixture
        Profiles.get(waitMsg).rank = Rank.NONE;
        wg.join(waitMsg);
        net.minestom.server.coordinate.Pos waitPos = wg.waitingLobbyPos();
        boolean waitingState = wg.state() == BedwarsGame.State.WAITING && wg.countdown() == -1;
        boolean lobbyCentered = Math.abs(waitPos.x() - 5.5) < 1e-6 && Math.abs(waitPos.z() - 5.5) < 1e-6;
        boolean waitMsgAtLobby = waitAt(waitMsg, waitPos, 0.01, 500);
        net.minestom.server.item.ItemStack bedItem = waitMsg.getInventory().getItemStack(8);
        String bedName = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                .legacySection().serialize(bedItem.get(net.minestom.server.component.DataComponents.CUSTOM_NAME));
        java.util.List<net.kyori.adventure.text.Component> bedLore =
                bedItem.get(net.minestom.server.component.DataComponents.LORE);
        String bedLoreLine = bedLore == null || bedLore.isEmpty() ? ""
                : net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                        .legacySection().serialize(bedLore.get(0));
        boolean leaveBed = bedItem.material() == net.minestom.server.item.Material.RED_BED
                && bedName.equals("\u00a7c\u00a7lReturn to Lobby \u00a77(Right Click)")
                && bedLoreLine.equals("\u00a77Right-click to leave to the lobby!");
        java.util.List<String> waitBoard = BedwarsScoreboard.lines(wg);
        java.util.List<String> expectWaiting = java.util.List.of(
                "\u00a77" + wg.date() + "  \u00a78" + wg.id(),
                " ",
                "\u00a7fMap: \u00a7aWaiting Test",
                "\u00a7fPlayers: \u00a7a1/4",
                "  ",
                "\u00a7fWaiting...",
                "   ",
                "\u00a7fMode: \u00a7aSolo",
                "\u00a7fVersion: \u00a77v1.6",
                "    ",
                "\u00a7ewww.hypixel.net");
        boolean waitingBoard = waitBoard.equals(expectWaiting);
        boolean joinMessage = chatHas(waitCap, "\u00a77WaitCap\u00a7e has joined (\u00a7b1\u00a7e/\u00a7b4\u00a7e)!");
        // tab header/footer is only set when the game begins (Bukkit updatePlayingBoards), not in the waiting lobby
        waitCap.packets.clear();
        wg.scoreboard().show(waitMsg);
        boolean noWaitingTab = !hasPacket(waitCap,
                net.minestom.server.network.packet.server.play.PlayerListHeaderAndFooterPacket.class);

        // second player joins: still WAITING until the next second tick; leave bed returns to the Bed Wars lobby
        Bot wb1 = new Bot("WaitOne");
        wb1.spawn(waitArena.instance(), waitArena.defaultSpawn());
        wg.join(wb1.entity());
        boolean delayedStart = wg.state() == BedwarsGame.State.WAITING && wg.countdown() == -1;
        boolean wb1AtLobby = waitAt(wb1.entity(), waitPos, 0.01, 500);
        boolean noTeamYet = wg.teamOf(wb1.uuid()) == null && wg.teamOf(waitMsg.getUuid()) == null;
        boolean joinMessage2 = chatHas(waitCap, "\u00a77WaitOne\u00a7e has joined (\u00a7b2\u00a7e/\u00a7b4\u00a7e)!");
        net.minestom.server.item.ItemStack wb1Bed = wb1.entity().getInventory().getItemStack(8);
        net.minestom.server.event.player.PlayerUseItemEvent leaveEv =
                new net.minestom.server.event.player.PlayerUseItemEvent(wb1.entity(),
                        net.minestom.server.entity.PlayerHand.MAIN, wb1Bed, 0L);
        net.minestom.server.event.EventDispatcher.callCancellable(leaveEv, () -> { });
        boolean leftToFamily = waitInstance(wb1.entity(), Lobby.instanceFor(Lobby.BEDWARS), 500)
                && Lobby.isInLobby(wb1.entity());
        boolean leftGame = wg.totalPlayers() == 1 && wg.state() == BedwarsGame.State.WAITING
                && wg.countdown() == -1;
        boolean quitMessage = chatHas(waitCap, "\u00a77WaitOne\u00a7e has quit!");
        boolean boardAfterLeave = BedwarsScoreboard.lines(wg).stream()
                .anyMatch(s -> s.contains("Players:") && s.contains("1/4"));
        wg.join(wb1.entity());
        waitInstance(wb1.entity(), waitArena.instance(), 500);
        boolean rejoinAtLobby = waitAt(wb1.entity(), waitPos, 0.01, 500);

        // countdown starts on the next waitingSecond tick (20 s), not on join
        for (int i = 0; i < 19; i++) wg.tick();
        boolean waitsForSecondTick = wg.state() == BedwarsGame.State.WAITING;
        wg.tick();
        boolean countdownStart = wg.state() == BedwarsGame.State.COUNTDOWN && wg.countdown() == 400;
        boolean boardStarting20 = BedwarsScoreboard.lines(wg).get(5).equals("\u00a7fStarting in \u00a7a20s");
        boolean startMessage20 = chatHas(waitCap, "\u00a7eThe game starts in \u00a7e20\u00a7e seconds!");

        // full lobby snaps the running countdown from 20 s to the 10 s full-countdown with the 10 s title
        Bot wb2 = new Bot("WaitTwo");
        wb2.spawn(waitArena.instance(), waitArena.defaultSpawn());
        wg.join(wb2.entity());
        Bot wb3 = new Bot("WaitThree");
        wb3.spawn(waitArena.instance(), waitArena.defaultSpawn());
        wg.join(wb3.entity());
        boolean wb2AtLobby = waitAt(wb2.entity(), waitPos, 0.01, 500);
        boolean fullJoinMsgs = chatHas(waitCap, "\u00a77WaitTwo\u00a7e has joined (\u00a7b3\u00a7e/\u00a7b4\u00a7e)!")
                && chatHas(waitCap, "\u00a77WaitThree\u00a7e has joined (\u00a7b4\u00a7e/\u00a7b4\u00a7e)!");
        for (int i = 0; i < 20; i++) wg.tick();
        boolean fullSnap = wg.state() == BedwarsGame.State.COUNTDOWN && wg.countdown() == 200;
        boolean boardStarting10 = BedwarsScoreboard.lines(wg).get(5).equals("\u00a7fStarting in \u00a7a10s");
        boolean startMessage10 = chatHas(waitCap, "\u00a7eThe game starts in \u00a7610\u00a7e seconds!");
        String[] titleAt10 = Titles.last(waitMsg.getUuid());
        boolean title10Ok = titleAt10 != null && titleAt10[0].equals("\u00a7a10")
                && titleAt10[2].equals("0:25:5");

        // dropping a player ticks normally; dropping below min cancels with Bukkit's message/title/sound
        wg.leave(wb3.uuid());
        boolean quitMsg3 = chatHas(waitCap, "\u00a77WaitThree\u00a7e has quit!");
        for (int i = 0; i < 20; i++) wg.tick();
        boolean ticksDownTo9 = wg.state() == BedwarsGame.State.COUNTDOWN && wg.countdown() == 180;
        wg.leave(wb2.uuid());
        wg.leave(wb1.uuid());
        boolean quitMsgs2 = chatHas(waitCap, "\u00a77WaitTwo\u00a7e has quit!")
                && chatHas(waitCap, "\u00a77WaitOne\u00a7e has quit!");
        for (int i = 0; i < 20; i++) wg.tick();
        boolean cancelled = wg.state() == BedwarsGame.State.WAITING && wg.countdown() == -1;
        boolean cancelMessage = chatHas(waitCap, "\u00a7cWe don't have enough players! Start cancelled.");
        String[] cancelTitle = Titles.last(waitMsg.getUuid());
        boolean cancelTitleOk = cancelTitle != null
                && cancelTitle[0].equals("\u00a7cWaiting for more players...")
                && cancelTitle[2].equals("0:40:10");
        boolean boardWaitsAgain = BedwarsScoreboard.lines(wg).equals(expectWaiting);

        // rejoin back to min players: next second starts the 20 s countdown again; duplicate join is a no-op
        wg.join(wb1.entity());
        boolean noTeamOnRejoin = wg.teamOf(wb1.uuid()) == null;
        boolean duplicateJoinNoop = wg.join(wb1.entity()).isEmpty() && wg.totalPlayers() == 2;
        for (int i = 0; i < 20; i++) wg.tick();
        boolean countdownAgain = wg.state() == BedwarsGame.State.COUNTDOWN && wg.countdown() == 400;

        // full-at-start lobby uses fullCountdown straight away
        Arena waitArena2 = new Arena(waitMap, MinecraftServer.getInstanceManager().createInstanceContainer(), null);
        BedwarsGame wg2 = new BedwarsGame(waitArena2);
        for (int i = 0; i < 4; i++) wg2.join(java.util.UUID.randomUUID());
        for (int i = 0; i < 20; i++) wg2.tick();
        boolean fullStart10 = wg2.state() == BedwarsGame.State.COUNTDOWN && wg2.countdown() == 200;
        Bot waitLate2 = new Bot("WaitLate2");
        waitLate2.spawn(waitArena2.instance(), waitArena2.defaultSpawn());
        boolean fullRejectsJoin = wg2.join(waitLate2.entity()) == null;
        waitLate2.remove();

        wg.forceStart();
        boolean started = wg.state() == BedwarsGame.State.PLAYING && wg.countdown() == -1;
        String wTeam = wg.teamOf(wb1.uuid());
        boolean teamsAssignedAtStart = wTeam != null && wg.teamOf(waitMsg.getUuid()) != null;
        net.minestom.server.coordinate.Pos wTeamPos = wTeam == null ? null : wg.teamSpawn(wTeam);
        boolean startSpawn = wTeamPos != null && waitAt(wb1.entity(), wTeamPos, 0.5, 500);
        Bot waitLate = new Bot("WaitLate");
        waitLate.spawn(waitArena.instance(), waitArena.defaultSpawn());
        boolean startedRejectsJoin = wg.join(waitLate.entity()) == null;
        waitLate.remove();
        System.out.println("[selftest] waiting lobby: atLobby=" + (waitMsgAtLobby && lobbyCentered && waitingState)
                + " leaveBed=" + leaveBed + " boardWaiting=" + waitingBoard + " joinMsg=" + joinMessage
                + " noTab=" + noWaitingTab + " delayed=" + (delayedStart && waitsForSecondTick)
                + " familyLobby=" + leftToFamily + " leftGame=" + leftGame + " quitMsg=" + quitMessage
                + " boardAfterLeave=" + boardAfterLeave + " rejoinAtLobby=" + rejoinAtLobby
                + " noTeamYet=" + noTeamYet + " joinMsg2=" + joinMessage2
                + " countdown20=" + (countdownStart && boardStarting20 && startMessage20)
                + " fullSnap10=" + (fullSnap && boardStarting10 && startMessage10 && title10Ok)
                + " joinAtLobby=" + wb2AtLobby + " fullJoinMsgs=" + fullJoinMsgs
                + " quit3=" + quitMsg3 + " tickDown9=" + ticksDownTo9 + " quit2=" + quitMsgs2
                + " cancelled=" + cancelled + " cancelMsg=" + cancelMessage + " cancelTitle=" + cancelTitleOk
                + " boardWaitsAgain=" + boardWaitsAgain + " noTeamOnRejoin=" + noTeamOnRejoin
                + " dupJoin=" + duplicateJoinNoop + " countdownAgain=" + countdownAgain
                + " fullStart10=" + fullStart10 + " fullRejects=" + fullRejectsJoin
                + " teamsAtStart=" + teamsAssignedAtStart + " startSpawn=" + startSpawn
                + " startedRejects=" + startedRejectsJoin + " started=" + started
                + " (expect all true)");
        MinecraftServerPlayers.untrackBot(waitMsg);
        waitMsg.remove();

        // block resync: a denied break sends the untouched block state back to the client's connection
        net.minestom.server.instance.block.Block resyncBlock = net.minestom.server.instance.block.Block.STONE;
        net.minestom.server.coordinate.BlockVec resyncPos = new net.minestom.server.coordinate.BlockVec(2, 70, 5);
        waitArena.instance().setBlock(resyncPos, resyncBlock);
        CaptureConnection bwCap = new CaptureConnection();
        net.minestom.server.entity.Player bwPlayer = new net.minestom.server.entity.Player(bwCap,
                new net.minestom.server.network.player.GameProfile(java.util.UUID.randomUUID(), "ResyncBw"));
        // a first spawn of a non-bot connection is routed to the lobby by the core listener; mark the fixture as a
        // bot connection so it stays in the arena instance the test placed it in
        MinecraftServerPlayers.trackBot(bwPlayer);
        bwPlayer.setInstance(waitArena.instance(), waitArena.defaultSpawn()).join();
        if (bwPlayer.getInstance() != waitArena.instance())
            bwPlayer.setInstance(waitArena.instance(), waitArena.defaultSpawn()).join();
        wg.join(bwPlayer.getUuid());
        bwCap.packets.clear();
        net.minestom.server.event.player.PlayerBlockBreakEvent bwBreak =
                new net.minestom.server.event.player.PlayerBlockBreakEvent(bwPlayer, waitArena.instance(),
                        resyncBlock, net.minestom.server.instance.block.Block.AIR, resyncPos,
                        net.minestom.server.instance.block.BlockFace.TOP);
        net.minestom.server.event.EventDispatcher.callCancellable(bwBreak, () -> { });
        boolean bwDenied = bwBreak.isCancelled();
        boolean bwResync = hasBlockChange(bwCap, 2, 70, 5, resyncBlock.stateId());

        net.minestom.server.coordinate.Pos mainSpawn = Lobby.spawn();
        int lx = mainSpawn.blockX() + 2, ly = mainSpawn.blockY(), lz = mainSpawn.blockZ();
        net.minestom.server.instance.block.Block lobbyOld = Lobby.instance().getBlock(lx, ly, lz);
        Lobby.instance().setBlock(lx, ly, lz, resyncBlock);
        CaptureConnection lobbyCap = new CaptureConnection();
        net.minestom.server.entity.Player lobbyPlayer = new net.minestom.server.entity.Player(lobbyCap,
                new net.minestom.server.network.player.GameProfile(java.util.UUID.randomUUID(), "ResyncLobby"));
        lobbyPlayer.setInstance(Lobby.instance(), mainSpawn).join();
        lobbyCap.packets.clear();
        net.minestom.server.coordinate.BlockVec lobbyPos =
                new net.minestom.server.coordinate.BlockVec(lx, ly, lz);
        net.minestom.server.event.player.PlayerBlockBreakEvent lobbyBreak =
                new net.minestom.server.event.player.PlayerBlockBreakEvent(lobbyPlayer, Lobby.instance(),
                        resyncBlock, net.minestom.server.instance.block.Block.AIR, lobbyPos,
                        net.minestom.server.instance.block.BlockFace.TOP);
        net.minestom.server.event.EventDispatcher.callCancellable(lobbyBreak, () -> { });
        boolean lobbyDenied = lobbyBreak.isCancelled();
        boolean lobbyResync = hasBlockChange(lobbyCap, lx, ly, lz, resyncBlock.stateId());
        Lobby.instance().setBlock(lx, ly, lz, lobbyOld);
        System.out.println("[selftest] block resync: bedwarsDenied=" + bwDenied + " bedwarsPacket=" + bwResync
                + " lobbyDenied=" + lobbyDenied + " lobbyPacket=" + lobbyResync
                + " (expect all true)");

        bwPlayer.remove();
        MinecraftServerPlayers.untrackBot(bwPlayer);
        lobbyPlayer.remove();
        wb1.remove();
        wb2.remove();
        wb3.remove();

        // collectibles / lobby-shop cosmetics: selections and purchases really apply their effects
        Bot cosBot = new Bot("CosBot");
        cosBot.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.entity.Player cp = cosBot.entity();
        Profiles.Profile cprof = Profiles.get(cp);
        cprof.bwCoins = 5000;
        cprof.swCoins = 5000;
        cprof.real = false;
        String rHat = Cosmetics.click(cp, "hat_gold");
        boolean hatOn = cp.getInventory().getEquipment(net.minestom.server.entity.EquipmentSlot.HELMET, (byte) 0)
                .material() == net.minestom.server.item.Material.GOLDEN_HELMET;
        Cosmetics.click(cp, "banner_red");
        boolean bannerNotHelmet = cp.getInventory().getEquipment(net.minestom.server.entity.EquipmentSlot.HELMET, (byte) 0)
                .material() == net.minestom.server.item.Material.GOLDEN_HELMET;
        Cosmetics.click(cp, "pet_wolf");
        net.minestom.server.entity.Entity petEnt = Cosmetics.companion(cp);
        boolean petOk = petEnt != null && petEnt.getEntityType() == net.minestom.server.entity.EntityType.WOLF;
        net.minestom.server.coordinate.Pos petBefore = petEnt == null ? null : petEnt.getPosition();
        Cosmetics.click(cp, "mount_horse");
        net.minestom.server.entity.Entity mountEnt = Cosmetics.companion(cp);
        boolean mountRidden = mountEnt != null
                && mountEnt.getEntityType() == net.minestom.server.entity.EntityType.HORSE
                && cp.getVehicle() == mountEnt && mountEnt.getPassengers().contains(cp);
        Cosmetics.click(cp, "particle_flame");
        int psBefore = Cosmetics.particleSends();
        Cosmetics.tick(cp);
        boolean particles = Cosmetics.particleSends() > psBefore;
        Cosmetics.click(cp, "morph_tiny");
        double scale = cp.getAttribute(net.minestom.server.entity.attribute.Attribute.SCALE).getValue();
        String rGadget = Cosmetics.click(cp, "gadget_firework");
        net.minestom.server.item.ItemStack gadgetItem = cp.getInventory().getItemStack(5);
        int guBefore = Cosmetics.gadgetUses();
        Cosmetics.useItem(cp, gadgetItem);
        boolean gadgetWorks = Cosmetics.isCosmeticItem(gadgetItem) && Cosmetics.gadgetUses() > guBefore;
        int euBefore = Cosmetics.emoteUses();
        Cosmetics.click(cp, "emote_wave");
        boolean emoteWorks = Cosmetics.emoteUses() > euBefore;
        Cosmetics.click(cp, "emote_wave");   // toggle off so the spray takes slot 6
        String rSpray = Cosmetics.click(cp, "spray_heart");
        int suBefore = Cosmetics.sprayUses();
        net.minestom.server.item.ItemStack sprayItem = cp.getInventory().getItemStack(6);
        Cosmetics.useItem(cp, sprayItem);
        boolean sprayWorks = Cosmetics.sprayUses() > suBefore;
        String rMystery = Cosmetics.openMysteryBox(cp, new java.util.Random(4));
        boolean mystery = Cosmetics.unlockedCount(cp.getUuid()) >= 1;
        String rSkin = Cosmetics.click(cp, "skin_zombie");
        boolean skinOk = Cosmetics.shopkeeperType(java.util.List.of(cp.getUuid()))
                == net.minestom.server.entity.EntityType.ZOMBIE;
        Cosmetics.click(cp, "msg_gg");
        String customKill = Cosmetics.killMessage(cp.getUuid(), "Bob", "Alice", false, false);
        Cosmetics.click(cp, "kill_explosion");
        int kfBefore = Cosmetics.killEffectsPlayed();
        Cosmetics.killEffect(cp.getUuid(), Lobby.instance(), Lobby.spawn(), false);
        boolean killFx = Cosmetics.killEffectsPlayed() > kfBefore;
        Cosmetics.click(cp, "trail_flame");
        int trBefore = Cosmetics.projectileTrailsStarted();
        Bows.shoot(cp, 20);
        boolean trailOk = Cosmetics.projectileTrailsStarted() > trBefore;
        Cosmetics.click(cp, "bed_boom");
        String customBed = Cosmetics.bedDestroyMessage(cp.getUuid(), "Alice", "red");
        Cosmetics.click(cp, "wood_spruce");
        net.minestom.server.item.Material woodSkin = Cosmetics.woodPlankMaterial(cp.getUuid());
        net.minestom.server.item.Material woodDelivered =
                Shop.deliver(ShopItem.WOOD, "red", 0, cp.getUuid()).material();
        boolean woodOk = woodSkin == net.minestom.server.item.Material.SPRUCE_PLANKS
                && woodDelivered == net.minestom.server.item.Material.SPRUCE_PLANKS;
        Cosmetics.click(cp, "victory_firework");
        int vdBefore = Cosmetics.victoryDancesPlayed();
        Cosmetics.victoryDance(cp);
        boolean victoryFx = Cosmetics.victoryDancesPlayed() > vdBefore;
        Cosmetics.click(cp, "perk_arrows");
        net.minestom.server.inventory.PlayerInventory perkInv = new net.minestom.server.inventory.PlayerInventory();
        String perkAdded = Cosmetics.applySkywarsPerk(perkInv, cp.getUuid());
        Cosmetics.click(cp, "kit_knight");
        boolean kitOk = SkywarsKits.selected(cp.getUuid()) == SkywarsKits.KNIGHT;
        Cosmetics.click(cp, "cage_gold");
        boolean cageOk = Cosmetics.cageBlock(cp.getUuid()).name().equals("minecraft:gold_block");
        boolean catalogue = Cosmetics.itemsFor("hats").size() == 4 && Cosmetics.itemsFor("pets").size() == 3
                && Cosmetics.itemsFor("sw_kits").size() == 5 && Cosmetics.categoryIds().size() == 22;
        System.out.println("[selftest] cosmetics: hat=" + hatOn + " bannerCape=" + bannerNotHelmet + " pet=" + petOk
                + " mountRidden=" + mountRidden + " particles=" + particles
                + " scale=" + scale + " gadget=" + gadgetWorks + " emote=" + emoteWorks + " spray=" + sprayWorks
                + " mystery=" + mystery + " skin=" + skinOk + " killMsg=" + (customKill != null)
                + " killFx=" + killFx + " trail=" + trailOk + " bedMsg=" + (customBed != null)
                + " victory=" + victoryFx + " perk=" + perkAdded + " kit=" + kitOk + " cage=" + cageOk
                + " wood=" + woodOk + " catalogue=" + catalogue
                + " (expect all true, 0.5, ARROW)");
        Cosmetics.leaveLobby(cp);
        cosBot.remove();

        // settings GUI: ping/jitter clicks, lobby hub picker, quick-buy import
        boolean pingWas = PingSimulator.enabled();
        PingSimulator.setEnabled(true);
        Bot setBot = new Bot("SettingsBot");
        setBot.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.entity.Player setP = setBot.entity();
        Profiles.Profile spr = Profiles.get(setP);
        spr.real = false;
        int pings = ShopMenu.quickBuy(setP.getUuid()) == null ? -1 : SettingsMenu.lobbyChoices("BEDWARS").size();
        net.minestom.server.inventory.Inventory sinv = SettingsMenu.open(setP);
        boolean settingsSize = sinv.getSize() == 27;
        SettingsMenu.click(setP, sinv, 11, ClickType.LEFT_CLICK);
        int pingPlus = PingSimulator.delay(setP.getUuid());
        net.minestom.server.inventory.Inventory sinv2 = SettingsMenu.open(setP);
        SettingsMenu.click(setP, sinv2, 11, ClickType.RIGHT_CLICK);
        int pingMinus = PingSimulator.delay(setP.getUuid());
        net.minestom.server.inventory.Inventory sinv3 = SettingsMenu.open(setP);
        SettingsMenu.click(setP, sinv3, 11, ClickType.SHIFT_CLICK);
        int jitterShift = PingSimulator.jitter(setP.getUuid());
        net.minestom.server.inventory.Inventory sinv4 = SettingsMenu.open(setP);
        SettingsMenu.click(setP, sinv4, 15, ClickType.LEFT_CLICK);
        int jitterPlus = PingSimulator.jitter(setP.getUuid());
        net.minestom.server.inventory.Inventory lob = SettingsMenu.openLobbies(setP);
        boolean lobbiesSize = lob.getSize() == 27;
        SettingsMenu.click(setP, lob, 10);
        net.minestom.server.inventory.Inventory famPage = SettingsMenu.openFamily(setP, "BEDWARS");
        SettingsMenu.click(setP, famPage, 9);
        String picked = Profiles.lobbyChoice(setP, "BEDWARS");
        net.minestom.server.inventory.Inventory famPage2 = SettingsMenu.openFamily(setP, "BEDWARS");
        SettingsMenu.click(setP, famPage2, 4);
        String unpicked = Profiles.lobbyChoice(setP, "BEDWARS");
        SettingsMenu.importQuickBuy(setP, "default");
        ShopItem firstDefault = ShopMenu.quickBuy(setP.getUuid())[0];
        SettingsMenu.importQuickBuy(setP, "rusher");
        ShopItem firstRusher = ShopMenu.quickBuy(setP.getUuid())[0];
        boolean delayFix = PingSimulator.packetDelay(100, 0) == 50 && PingSimulator.clamp(2000) == 1000
                && PingSimulator.clampJitter(900) == 500;
        long delayInRange = PingSimulator.packetDelay(100, 20);
        boolean delayJitter = delayInRange >= 40 && delayInRange <= 60;
        String shower = spr.simulatedPing + ":" + spr.simulatedJitter;
        System.out.println("[selftest] settings: size=" + settingsSize + " ping=" + pingPlus + "->" + pingMinus
                + " jitterShift=" + jitterShift + " jitterPlus=" + jitterPlus + " lobbiesSize=" + lobbiesSize
                + " choices=" + pings + " picked='" + picked + "' unpicked=" + unpicked
                + " defaultFirst=" + firstDefault + " rusherFirst=" + firstRusher
                + " delayFix=" + delayFix + " delayJitter=" + delayJitter + " profile=" + shower
                + " (expect true, 5->0, 5, 10, true, >0, non-null, null, WOOL, WOOL, true, true)");
        PingSimulator.setEnabled(pingWas);
        PingSimulator.clear(setP.getUuid());
        setBot.remove();
        net.minestom.server.potion.Potion potSp = ItemEffects.potionFor(net.minestom.server.potion.PotionType.SWIFTNESS);
        net.minestom.server.potion.Potion potSsp =
                ItemEffects.potionFor(net.minestom.server.potion.PotionType.STRONG_SWIFTNESS);
        System.out.println("[selftest] item effects: swiftness -> " + (potSp == null ? "null"
                : potSp.effect().key().asString() + " amp=" + potSp.amplifier() + " ticks=" + potSp.duration())
                + "; strong -> " + (potSsp == null ? "null"
                : potSsp.effect().key().asString() + " amp=" + potSsp.amplifier() + " ticks=" + potSsp.duration())
                + " (expect speed amp 0 3600; speed amp 1 1800)");

        System.out.println("[selftest] melee damage: diamond_sword="
                + MinestomBootstrap.meleeDamage(net.minestom.server.item.ItemStack.of(
                        net.minestom.server.item.Material.DIAMOND_SWORD))
                + " iron_axe=" + MinestomBootstrap.meleeDamage(net.minestom.server.item.ItemStack.of(
                        net.minestom.server.item.Material.IRON_AXE))
                + " fist=" + MinestomBootstrap.meleeDamage(net.minestom.server.item.ItemStack.AIR)
                + " (expect 7.0, 5.0, 1.0)");

        net.minestom.server.item.ItemStack tp =
                ToolTiers.build(ToolTiers.PICKAXES[2], 0);   // Golden Pickaxe
        net.minestom.server.item.component.EnchantmentList tpEn =
                tp.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        System.out.println("[selftest] tool tier: " + tp.material().name()
                + " eff=" + (tpEn == null ? 0 : tpEn.level(net.minestom.server.item.enchant.Enchantment.EFFICIENCY))
                + " sharp=" + (tpEn == null ? 0 : tpEn.level(net.minestom.server.item.enchant.Enchantment.SHARPNESS))
                + " (expect golden_pickaxe, 3, 2)");

        java.util.UUID tierPlayer = java.util.UUID.randomUUID();
        game.buyTool(tierPlayer, true);
        game.buyTool(tierPlayer, true);        // Iron Pickaxe (tier 2)
        net.minestom.server.coordinate.Pos sp0 = game.teamSpawn(upTeam);
        net.minestom.server.coordinate.Pos fpos = new net.minestom.server.coordinate.Pos(
                sp0.x(), sp0.y() + 30, sp0.z());
        TeamForge f3 = new TeamForge(game.arena().instance(), "test", fpos, GeneratorSpeed.MEDIUM, false);
        f3.setLevel(3);
        for (int i = 0; i < 2000; i++) f3.tick();
        int em = 0;
        for (net.minestom.server.entity.Entity e : game.arena().instance().getNearbyEntities(fpos, 2.0)) {
            if (e instanceof net.minestom.server.entity.ItemEntity it
                    && it.getItemStack().material() == net.minestom.server.item.Material.EMERALD)
                em += it.getItemStack().amount();
        }
        System.out.println("[selftest] emerald forge: level 3 emeralds=" + em + " (expect 1)");

        net.minestom.server.inventory.PlayerInventory bwInv = new net.minestom.server.inventory.PlayerInventory();
        BedwarsKits.apply(game, upTeam, tierPlayer, bwInv);
        System.out.println("[selftest] bedwars tool kit: slot1=" + bwInv.getItemStack(1).material().name()
                + " slot2=" + bwInv.getItemStack(2).material().name() + " (expect iron_pickaxe, air)");

        net.minestom.server.inventory.PlayerInventory bwInvOld = new net.minestom.server.inventory.PlayerInventory();
        BedwarsKits.apply(game, upTeam, bwInvOld);
        net.minestom.server.item.ItemStack bwChest =
                bwInvOld.getEquipment(net.minestom.server.entity.EquipmentSlot.CHESTPLATE, (byte) 0);
        net.minestom.server.item.component.EnchantmentList bwEnch =
                bwChest.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        int bwProt = bwEnch == null ? 0 : bwEnch.level(net.minestom.server.item.enchant.Enchantment.PROTECTION);
        System.out.println("[selftest] bedwars kit: sword=" + bwInvOld.getItemStack(0).material().name()
                + " chest=" + bwChest.material().name() + " protection=" + bwProt + " (expect 2, from the team upgrade)");

        net.minestom.server.coordinate.Pos bedP = game.bedPos(upTeam);
        System.out.println("[selftest] heal pool base: bed inBase=" + game.inBase(upTeam, bedP)
                + " far point inBase=" + game.inBase(upTeam, new net.minestom.server.coordinate.Pos(
                        bedP.x() + 40, bedP.y(), bedP.z())) + " (expect true, false)");

        java.util.UUID milkUser = java.util.UUID.randomUUID();
        game.giveTrapImmunity(milkUser, 600);
        boolean immuneNow = game.trapImmune(milkUser);
        for (int i = 0; i < 601; i++) game.tick();
        System.out.println("[selftest] trap immunity: now=" + immuneNow + " expiredAfter601="
                + !game.trapImmune(milkUser) + " (expect true, true)");
        System.out.println("[selftest] trap gate: enter=" + BedwarsGame.trapFires(false, 1, 1000)
                + " alreadyInside=" + BedwarsGame.trapFires(true, 1, 1000)
                + " empty=" + BedwarsGame.trapFires(false, 0, 1000)
                + " cooldown=" + BedwarsGame.trapFires(false, 1, 50) + " (expect true, false, false, false)");

        net.minestom.server.potion.Potion h2 = BedwarsGame.hastePotion(2);
        System.out.println("[selftest] maniac miner: tier 2 -> "
                + (h2 == null ? "null" : h2.effect().key().asString() + " amp=" + h2.amplifier()
                + " infinite=" + (h2.duration() == net.minestom.server.potion.Potion.INFINITE_DURATION))
                + " tier 0 -> " + BedwarsGame.hastePotion(0));

        int trapCost0 = game.trapCost(upTeam);
        game.queueTrap(upTeam, Traps.ALARM);
        int trapCost1 = game.trapCost(upTeam);
        game.queueTrap(upTeam, Traps.MINER_FATIGUE);
        game.queueTrap(upTeam, Traps.IT_IS_A_TRAP);
        boolean trapFourth = game.queueTrap(upTeam, Traps.ALARM);
        Traps trapFirst = game.popTrap(upTeam);
        System.out.println("[selftest] traps: cost " + trapCost0 + "," + trapCost1 + " queued=" + game.queuedTraps(upTeam)
                + " fourthAccepted=" + trapFourth + " first=" + trapFirst);

        net.minestom.server.inventory.PlayerInventory pay = new net.minestom.server.inventory.PlayerInventory();
        pay.setItemStack(0, net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.DIAMOND, 10));
        int dBefore = Shop.count(pay, net.minestom.server.item.Material.DIAMOND);
        Shop.remove(pay, net.minestom.server.item.Material.DIAMOND, 4);
        System.out.println("[selftest] upgrade payment: diamonds " + dBefore + " -> "
                + Shop.count(pay, net.minestom.server.item.Material.DIAMOND) + " (expect 10 -> 6)");

        net.minestom.server.inventory.Inventory tm = TrapMenu.build(game, upTeam);
        int tmMapped = 0;
        for (int i = 0; i < tm.getSize(); i++) if (TrapMenu.entryAt(tm, i) != null) tmMapped++;
        System.out.println("[selftest] trap menu: size=" + tm.getSize() + " mapped=" + tmMapped + " (expect 27, 4)");

        net.minestom.server.inventory.Inventory um = UpgradeMenu.build(game, upTeam);
        int umMapped = 0;
        for (int i = 0; i < um.getSize(); i++) if (UpgradeMenu.entryAt(um, i) != null) umMapped++;
        System.out.println("[selftest] upgrade menu: size=" + um.getSize() + " mapped=" + umMapped + " (expect 27, 7)");

        // Cushioned Boots: team upgrade drapes Feather Falling on the spawn boots
        int cushBefore = game.upgradeLevel(upTeam, Upgrades.CUSHIONED_BOOTS);
        game.buyUpgrade(upTeam, Upgrades.CUSHIONED_BOOTS);
        net.minestom.server.inventory.PlayerInventory bootsInv =
                new net.minestom.server.inventory.PlayerInventory();
        BedwarsKits.applyArmor(game, upTeam, tierPlayer, bootsInv);
        net.minestom.server.item.ItemStack cushBoots = bootsInv.getEquipment(
                net.minestom.server.entity.EquipmentSlot.BOOTS, (byte) 0);
        var cushEn = cushBoots.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        int feather = cushEn == null ? 0
                : cushEn.level(net.minestom.server.item.enchant.Enchantment.FEATHER_FALLING);
        System.out.println("[selftest] cushioned boots: before=" + cushBefore + " after="
                + game.upgradeLevel(upTeam, Upgrades.CUSHIONED_BOOTS) + " feather=" + feather
                + " (expect 0, 1, 1)");

        // death + respawn rules on a second, light game (Lighthouse has no slime capture, so no big load)
        MapInfo light = catalog.resolve("bedwars/Lighthouse");
        if (light != null) {
            Arena a2 = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(),
                    java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            BedwarsGame g2 = new BedwarsGame(a2);
            java.util.UUID pa = java.util.UUID.randomUUID(), pb = java.util.UUID.randomUUID();
            String ta = g2.join(pa), tb = g2.join(pb);
            boolean respawnWithBed = g2.canRespawn(pa);
            g2.breakBed(ta);
            boolean respawnAfterBreak = g2.canRespawn(pa);
            boolean respawn = g2.playerDied(pa);
            System.out.println("[selftest] death: team=" + ta + " canRespawn(with bed)=" + respawnWithBed
                    + " afterBedBreak=" + respawnAfterBreak + " playerDied->respawn=" + respawn
                    + " out=" + g2.isOut(pa) + " teamEliminated=" + g2.eliminated(ta));

            // respawn delay + titles: a death with a bed alive is a ghost for 5 s, then back on the team spawn
            Arena a2r = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(),
                    java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            BedwarsGame gr = new BedwarsGame(a2r);
            Bot respBot = new Bot("RespawnBot");
            respBot.spawn(a2r.instance(), a2r.defaultSpawn());
            Bot ghostWatcher = new Bot("GhostWatcher");
            ghostWatcher.spawn(a2r.instance(), a2r.defaultSpawn());
            gr.join(ghostWatcher.uuid());
            String rteam = gr.join(respBot.uuid());
            respBot.entity().addViewer(ghostWatcher.entity());
            ghostWatcher.entity().addViewer(respBot.entity());
            boolean visibleBefore = respBot.entity().getViewers().contains(ghostWatcher.entity());
            gr.forceStart();
            respBot.entity().setFood(4);
            respBot.entity().setFoodSaturation(2f);
            gr.tick();
            boolean foodDefault = respBot.entity().getFood() == 20
                    && respBot.entity().getFoodSaturation() == BedwarsGame.DEFAULT_SATURATION;
            for (int fi = 0; fi < 10; fi++) gr.tick();
            boolean foodStable = respBot.entity().getFood() == 20
                    && respBot.entity().getFoodSaturation() == BedwarsGame.DEFAULT_SATURATION;
            io.github.term4.polyp.mechanics.hunger.HungerSystem liveHunger =
                    io.github.term4.polyp.Polyp.getInstance()
                            .module(io.github.term4.polyp.mechanics.hunger.HungerSystem.class);
            if (liveHunger != null) liveHunger.exhaust(respBot.entity(),
                    io.github.term4.polyp.mechanics.hunger.HungerSystem.ATTACK_COST, 100f);
            boolean noExhaustion = io.github.term4.polyp.mechanics.hunger.HungerSystem
                    .exhaustion(respBot.entity()) == 0f;
            System.out.println("[selftest] bedwars food: food=" + respBot.entity().getFood()
                    + " saturation=" + respBot.entity().getFoodSaturation() + " default=" + foodDefault
                    + " stable=" + foodStable + " noExhaustion=" + noExhaustion
                    + " (expect 20, 5.0, true, true, true)");
            // HypixelRecreation's Bed Wars drop guard: playing players cannot drop their tools; other items drop
            respBot.entity().getInventory().clear();
            respBot.entity().setHeldItemSlot((byte) 0);
            respBot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.WOODEN_SWORD));
            boolean toolDropBlocked = !respBot.entity().dropItem(respBot.entity().getItemInMainHand())
                    && respBot.entity().getInventory().getItemStack(0).material()
                    == net.minestom.server.item.Material.WOODEN_SWORD
                    && droppedAmount(a2r.instance(), respBot.entity().getPosition(),
                    net.minestom.server.item.Material.WOODEN_SWORD) == 0;
            System.out.println("[selftest] bedwars tool drop: blocked=" + toolDropBlocked
                    + " (expect true)");
            gr.handleDeath(respBot.entity());
            boolean ghostHidden = !respBot.entity().getViewers().contains(ghostWatcher.entity());
            boolean watcherVisibleToGhost = ghostWatcher.entity().getViewers().contains(respBot.entity());
            boolean respawningNow = gr.respawning(respBot.uuid());
            int secsAtDeath = gr.respawnSecondsLeft(respBot.uuid());
            gr.enterGhost(respBot.entity());
            String[] ghostTitle = Titles.last(respBot.uuid());
            boolean ghostFlying = respBot.entity().isFlying() && respBot.entity().isInvisible();
            boolean ghostImmune = io.github.term4.polyp.mechanics.damage.DamageProducers.exempt(respBot.entity())
                    && !io.github.term4.polyp.mechanics.damage.DamageProducers.exempt(ghostWatcher.entity());
            float ghostHpBefore = respBot.entity().getHealth();
            selftestDrop(respBot.entity(), 30);
            boolean ghostNoFall = respBot.entity().getHealth() == ghostHpBefore;
            ghostWatcher.entity().setHealth(20f);
            float aliveHpBefore = ghostWatcher.entity().getHealth();
            selftestDrop(ghostWatcher.entity(), 4);
            boolean aliveVulnerable = ghostWatcher.entity().getHealth() < aliveHpBefore;
            System.out.println("[selftest] spectator fall damage: ghostImmune=" + ghostImmune
                    + " ghostNoFall=" + ghostNoFall + " aliveVulnerable=" + aliveVulnerable
                    + " ghostHp=" + ghostHpBefore + "->" + respBot.entity().getHealth()
                    + " aliveHp=" + aliveHpBefore + "->" + ghostWatcher.entity().getHealth()
                    + " (expect true, true, true, 20.0->20.0, 20.0->19.0)");
            for (int i = 0; i < 80; i++) gr.tick();
            int secsAt1s = gr.respawnSecondsLeft(respBot.uuid());
            boolean stillGhost = gr.respawning(respBot.uuid());
            for (int i = 0; i < 20; i++) gr.tick();
            boolean back = !gr.respawning(respBot.uuid());
            String[] backTitle = Titles.last(respBot.uuid());
            boolean shownBack = respBot.entity().getViewers().contains(ghostWatcher.entity());
            gr.breakBed(rteam);
            gr.handleDeath(respBot.entity());
            boolean spectatorHidden = !respBot.entity().getViewers().contains(ghostWatcher.entity());
            boolean spectatorAdventure = respBot.entity().getGameMode()
                    == net.minestom.server.entity.GameMode.ADVENTURE
                    && respBot.entity().isFlying() && respBot.entity().isInvisible();
            boolean spectatorGhostFlag =
                    io.github.term4.polyp.mechanics.damage.DamageProducers.exempt(respBot.entity());
            respBot.entity().setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            float spectatorHpBefore = respBot.entity().getHealth();
            selftestDrop(respBot.entity(), 4);
            boolean spectatorModeImmune = respBot.entity().getHealth() == spectatorHpBefore;
            System.out.println("[selftest] respawn: ghost=" + respawningNow + " secs=" + secsAtDeath
                    + " ghostTitle='" + (ghostTitle == null ? "null" : ghostTitle[0] + "|" + ghostTitle[1]) + "'"
                    + " flying=" + ghostFlying + " at1s=" + secsAt1s + "," + stillGhost + " back=" + back
                    + " backTitle='" + (backTitle == null ? "null" : backTitle[0]) + "' team=" + rteam
                    + " vis=" + visibleBefore + "," + ghostHidden + "," + watcherVisibleToGhost + ","
                    + shownBack + "," + spectatorHidden
                    + " (expect true, 5, YOU DIED!, true, 1,true, true, RESPAWNED!, true,true,true,true,true)");
            System.out.println("[selftest] spectator mode: adventureFlying=" + spectatorAdventure
                    + " ghostImmune=" + spectatorGhostFlag + " gameModeImmune=" + spectatorModeImmune
                    + " (expect true, true, true)");
            // spectator settings menu: night vision, speed cycle and flight apply to the spectator
            net.minestom.server.inventory.Inventory ssInv = SpectatorSettingsMenu.build(respBot.entity());
            SpectatorSettingsMenu.click(respBot.entity(), ssInv, 10);
            boolean nightVision = false;
            for (net.minestom.server.potion.TimedPotion ssEff : respBot.entity().getActiveEffects())
                if (ssEff.potion().effect() == net.minestom.server.potion.PotionEffect.NIGHT_VISION) nightVision = true;
            net.minestom.server.inventory.Inventory ssInv2 = SpectatorSettingsMenu.build(respBot.entity());
            SpectatorSettingsMenu.click(respBot.entity(), ssInv2, 12);
            boolean speedUp = SpectatorSettingsMenu.speedIndex(respBot.entity()) == 2
                    && respBot.entity().getFlyingSpeed() > 0.051f;
            System.out.println("[selftest] spectator settings: nightVision=" + nightVision
                    + " speed=" + SpectatorSettingsMenu.speedIndex(respBot.entity())
                    + " flySpeed=" + respBot.entity().getFlyingSpeed() + " speedUp=" + speedUp
                    + " (expect true, 2, >0.051, true)");
            ghostWatcher.remove();
            respBot.remove();
        }

        // event timeline + mid generators on the light Lighthouse game: 6 min upgrades diamond to II,
        // 30 min destroys every bed, 40 min releases the sudden-death dragons
        if (light != null) {
            Arena ta = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(),
                    java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            BedwarsGame gt = new BedwarsGame(ta);
            java.util.UUID timelinePlayer = java.util.UUID.randomUUID();
            gt.join(timelinePlayer);
            gt.forceStart();
            int diamondBefore = 0, emeraldBefore = 0;
            for (MidGenerator mg : gt.midGenerators()) {
                if (mg.kind() == MidGenerator.Kind.DIAMOND) diamondBefore++;
                else emeraldBefore++;
            }
            for (int i = 0; i < 6 * 60 * 20; i++) gt.tick();
            MidGenerator sampleDiamond = null, sampleEmerald = null;
            for (MidGenerator mg : gt.midGenerators()) {
                if (mg.kind() == MidGenerator.Kind.DIAMOND && sampleDiamond == null) sampleDiamond = mg;
                if (mg.kind() == MidGenerator.Kind.EMERALD && sampleEmerald == null) sampleEmerald = mg;
            }
            int dTier = sampleDiamond == null ? -1 : sampleDiamond.tier();
            int eTier = sampleEmerald == null ? -1 : sampleEmerald.tier();
            System.out.println("[selftest] mid gens: diamond=" + diamondBefore + " emerald=" + emeraldBefore
                    + " after6m tiers=" + dTier + "," + eTier + " next=" + gt.nextEventName()
                    + " nextSec=" + gt.nextEventSeconds()
                    + " (expect 4,4; 2,1; Emerald II; 360)");
            for (int i = 0; i < (40 - 6) * 60 * 20; i++) gt.tick();
            System.out.println("[selftest] timeline: after40m beds=" + gt.bedsAlive()
                    + " dragons=" + gt.dragonCount() + " next=" + gt.nextEventName() + " (expect 0, 8, Game End)");
            gt.clearDragons();

            // a single generator on a solid pad: cap 4 after repeated drops, tier III clamps its countdown
            net.minestom.server.instance.InstanceContainer gi =
                    MinecraftServer.getInstanceManager().createInstanceContainer();
            gi.setBlock(0, 63, 0, net.minestom.server.instance.block.Block.STONE);
            MidGenerator solo = new MidGenerator(MidGenerator.Kind.DIAMOND, new net.minestom.server.coordinate.Pos(0, 64, 0), false);
            solo.attach(gi);
            for (int i = 0; i < 30 * 5; i++) solo.second(gi);
            int capItems = solo.present(gi);
            solo.setTier(3);
            System.out.println("[selftest] generator cap: items=" + capItems + " tier=" + solo.tier()
                    + " secondsLeft=" + solo.secondsLeft() + " holo=" + solo.holoLines()
                    + " (expect 4, 3, <=12, Tier III)");

            // build rules + shop NPCs: height/floor/region denials, placed-block tracking, 2 NPCs per team
            Bot placeBot = new Bot("PlaceBot");
            placeBot.spawn(ta.instance(), ta.defaultSpawn());
            gt.join(placeBot.uuid());
            int openY = 70;
            String high = gt.placeDenial(placeBot.entity(), new net.minestom.server.coordinate.BlockVec(0, 200, 0),
                    net.minestom.server.instance.block.Block.STONE);
            String low = gt.placeDenial(placeBot.entity(), new net.minestom.server.coordinate.BlockVec(0, 40, 0),
                    net.minestom.server.instance.block.Block.STONE);
            net.minestom.server.coordinate.BlockVec genPos = new net.minestom.server.coordinate.BlockVec(
                    (int) Math.floor(sampleDiamond.position().x()),
                    (int) Math.floor(sampleDiamond.position().y()),
                    (int) Math.floor(sampleDiamond.position().z()));
            String protectedDeny = gt.placeDenial(placeBot.entity(), genPos,
                    net.minestom.server.instance.block.Block.STONE);
            String openDeny = gt.placeDenial(placeBot.entity(),
                    new net.minestom.server.coordinate.BlockVec(0, openY, 0),
                    net.minestom.server.instance.block.Block.STONE);
            gt.onBlockPlaced(placeBot.entity(), new net.minestom.server.coordinate.BlockVec(0, openY, 0),
                    net.minestom.server.instance.block.Block.STONE);
            boolean placedBroken = gt.canBreak(placeBot.entity(),
                    new net.minestom.server.coordinate.BlockVec(0, openY, 0),
                    net.minestom.server.instance.block.Block.STONE);
            gt.onBlockBroken(placeBot.entity(), new net.minestom.server.coordinate.BlockVec(0, openY, 0),
                    net.minestom.server.instance.block.Block.STONE);
            boolean breakAfter = gt.canBreak(placeBot.entity(),
                    new net.minestom.server.coordinate.BlockVec(0, openY, 0),
                    net.minestom.server.instance.block.Block.STONE);
            System.out.println("[selftest] bedwars rules: high=" + (high != null) + " low=" + (low != null)
                    + " protected=" + (protectedDeny != null) + " openAllowed=" + (openDeny == null)
                    + " placedBreak=" + placedBroken + " afterBreak=" + breakAfter
                    + " npcs=" + gt.npcCount() + " (expect true,true,true,true,true,false,16)");
            // Polyp explosion block policy: player-placed blocks break, untracked map blocks and blast-proof glass stay
            io.github.term4.polyp.mechanics.explosion.ExplosionSystem liveExplosions =
                    io.github.term4.polyp.Polyp.getInstance()
                            .module(io.github.term4.polyp.mechanics.explosion.ExplosionSystem.class);
            net.minestom.server.coordinate.Pos pbPos = placeBot.entity().getPosition();
            int exX = (int) Math.floor(pbPos.x()) + 4, exY = (int) Math.floor(pbPos.y()) + 2,
                    exZ = (int) Math.floor(pbPos.z()) + 4;
            net.minestom.server.coordinate.BlockVec exWool =
                    new net.minestom.server.coordinate.BlockVec(exX, exY, exZ);
            net.minestom.server.coordinate.BlockVec exMap =
                    new net.minestom.server.coordinate.BlockVec(exX + 1, exY, exZ);
            net.minestom.server.coordinate.BlockVec exGlass =
                    new net.minestom.server.coordinate.BlockVec(exX, exY, exZ + 1);
            ta.instance().setBlock(exWool, net.minestom.server.instance.block.Block.WHITE_WOOL);
            ta.instance().setBlock(exMap, net.minestom.server.instance.block.Block.WHITE_WOOL);
            ta.instance().setBlock(exGlass, net.minestom.server.instance.block.Block.GLASS);
            gt.onBlockPlaced(placeBot.entity(), exWool, net.minestom.server.instance.block.Block.WHITE_WOOL);
            gt.onBlockPlaced(placeBot.entity(), exGlass, net.minestom.server.instance.block.Block.GLASS);
            if (liveExplosions != null) liveExplosions.explode(ta.instance(),
                    new net.minestom.server.coordinate.Vec(exX + 0.5, exY + 0.5, exZ + 0.5), 2.0f);
            boolean exWoolGone = ta.instance().getBlock(exWool).air() && !gt.isPlaced(exX, exY, exZ);
            boolean exMapKept = ta.instance().getBlock(exMap)
                    .compare(net.minestom.server.instance.block.Block.WHITE_WOOL);
            boolean exGlassKept = ta.instance().getBlock(exGlass)
                    .compare(net.minestom.server.instance.block.Block.GLASS) && gt.isPlaced(exX, exY, exZ + 1);
            System.out.println("[selftest] explosion blocks: woolBroke=" + exWoolGone
                    + " mapKept=" + exMapKept + " glassKept=" + exGlassKept + " (expect true, true, true)");
            ta.instance().setBlock(exWool, net.minestom.server.instance.block.Block.AIR);
            ta.instance().setBlock(exMap, net.minestom.server.instance.block.Block.AIR);
            ta.instance().setBlock(exGlass, net.minestom.server.instance.block.Block.AIR);
            gt.onBlockBroken(placeBot.entity(), exGlass, net.minestom.server.instance.block.Block.GLASS);
            // TNT placement: Polyp primes on place (50t fuse); the game's build rule can refuse before priming
            placeBot.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.TNT, 2));
            net.minestom.server.coordinate.BlockVec tntPos = new net.minestom.server.coordinate.BlockVec(0, openY, 0);
            net.minestom.server.event.player.PlayerBlockPlaceEvent tntPlace =
                    new net.minestom.server.event.player.PlayerBlockPlaceEvent(placeBot.entity(), ta.instance(),
                            net.minestom.server.instance.block.Block.TNT,
                            net.minestom.server.instance.block.BlockFace.TOP, tntPos,
                            new net.minestom.server.coordinate.Pos(0.5, openY + 1, 0.5),
                            net.minestom.server.entity.PlayerHand.MAIN);
            MinecraftServer.getGlobalEventHandler().call(tntPlace);
            int tntNearby = 0;
            for (net.minestom.server.entity.Entity e : ta.instance().getNearbyEntities(
                    new net.minestom.server.coordinate.Vec(0.5, openY + 0.5, 0.5), 2.0))
                if (e.getEntityType() == net.minestom.server.entity.EntityType.TNT) {
                    tntNearby++;
                    e.remove();
                }
            boolean tntPrimed = tntPlace.isCancelled() && ta.instance().getBlock(tntPos).air() && tntNearby == 1
                    && placeBot.entity().getItemInHand(net.minestom.server.entity.PlayerHand.MAIN).amount() == 1;
            net.minestom.server.coordinate.BlockVec badTntPos =
                    new net.minestom.server.coordinate.BlockVec(0, 200, 0);
            placeBot.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.TNT, 2));
            net.minestom.server.event.player.PlayerBlockPlaceEvent tntDenied =
                    new net.minestom.server.event.player.PlayerBlockPlaceEvent(placeBot.entity(), ta.instance(),
                            net.minestom.server.instance.block.Block.TNT,
                            net.minestom.server.instance.block.BlockFace.TOP, badTntPos,
                            new net.minestom.server.coordinate.Pos(0.5, 201, 0.5),
                            net.minestom.server.entity.PlayerHand.MAIN);
            MinecraftServer.getGlobalEventHandler().call(tntDenied);
            boolean tntDenyKept = tntDenied.isCancelled() && ta.instance().getBlock(badTntPos).air()
                    && placeBot.entity().getItemInHand(net.minestom.server.entity.PlayerHand.MAIN).amount() == 2;
            System.out.println("[selftest] tnt placement: primed=" + tntPrimed + " denied=" + tntDenyKept
                    + " (expect true, true)");
            placeBot.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.AIR);
            net.minestom.server.coordinate.Pos npcBasePos = new net.minestom.server.coordinate.Pos(0, 64, 0, 0, 0);
            float[] npcLookA = BedwarsGame.npcLookAngles(npcBasePos,
                    new net.minestom.server.coordinate.Pos(0, 65.62, 5));
            float[] npcLookB = BedwarsGame.npcLookAngles(npcBasePos,
                    new net.minestom.server.coordinate.Pos(5, 65.62, 0));
            float[] npcLookFar = BedwarsGame.npcLookAngles(npcBasePos,
                    new net.minestom.server.coordinate.Pos(0, 65.62, 20));
            System.out.println("[selftest] npc per-view look: yawA=" + Math.round(npcLookA[0]) + " yawB="
                    + Math.round(npcLookB[0]) + " farYaw=" + Math.round(npcLookFar[0])
                    + " (expect 0, -90, 0)");
            gt.removeNpcs();
            placeBot.remove();

            // kill credit + stats: an enemy hit then a bedless death is a final kill; bed breaks credit the breaker
            Bot killerBot = new Bot("KillerBot");
            killerBot.spawn(ta.instance(), ta.defaultSpawn());
            gt.join(killerBot.uuid());
            Bot victimBot = new Bot("VictimBot");
            victimBot.spawn(ta.instance(), ta.defaultSpawn());
            gt.join(victimBot.uuid());
            gt.recordDamage(victimBot.entity(), killerBot.entity());
            int killBeforeDeath = killEvents.get();
            int bridgeKillsBefore = net.h2020.minestom.ai.BotEvents.bridgedKills();
            int bridgeStatesBefore = net.h2020.minestom.ai.BotEvents.bridgedStates();
            boolean victimRespawn = gt.handleDeath(victimBot.entity());
            int killDelta = killEvents.get() - killBeforeDeath;
            int bridgeKillDelta = net.h2020.minestom.ai.BotEvents.bridgedKills() - bridgeKillsBefore;
            net.h2020.minestom.ai.api.game.GameManager aiGames =
                    net.h2020.minestom.ai.api.H2020.find(net.h2020.minestom.ai.api.game.GameManager.class);
            net.h2020.minestom.ai.api.game.Game brainGame = aiGames == null ? null
                    : aiGames.gameOf(net.h2020.minestom.ai.compat.entity.Player.of(killerBot.entity()));
            boolean bridgeSameGame = brainGame != null
                    && brainGame == net.h2020.minestom.ai.BotEvents.lastBridgedKillGame();
            int bridgeStateDelta = net.h2020.minestom.ai.BotEvents.bridgedStates() - bridgeStatesBefore;
            int bedBeforeCredit = bedEvents.get();
            gt.creditBed(killerBot.uuid());
            int bedDelta = bedEvents.get() - bedBeforeCredit;
            int[] ks = gt.stats(killerBot.uuid());
            int[] vs = gt.stats(victimBot.uuid());
            System.out.println("[selftest] bedwars death stats: respawn=" + victimRespawn
                    + " killerFinalKills=" + ks[BedwarsGame.FINAL_KILLS] + " killerKills=" + ks[BedwarsGame.KILLS]
                    + " beds=" + ks[BedwarsGame.BEDS_BROKEN] + " victimDeaths=" + vs[BedwarsGame.DEATHS]
                    + " victimOut=" + gt.isOut(victimBot.uuid())
                    + " events(killDelta=" + killDelta + " bedDelta=" + bedDelta + ")"
                    + " (expect false, 1, 0, 1, 1, true, 1, 1)");
            // enemy tracker: purchase path, nearest target and action-bar line, cleared on death
            Bot trackBot = new Bot("TrackBot");
            trackBot.spawn(ta.instance(), ta.defaultSpawn());
            gt.join(trackBot.uuid());
            String trackTeam = gt.teamOf(trackBot.uuid());
            killerBot.entity().getInventory().addItemStack(
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.EMERALD, 4));
            boolean trackSet = gt.setTracker(killerBot.uuid(), trackTeam);
            String trackLine = gt.trackerStatus(killerBot.uuid());
            net.minestom.server.inventory.Inventory trackerUi = TrackerMenu.build(gt, killerBot.entity());
            boolean trackerMenuOk = TrackerMenu.isMenu(trackerUi);
            String trackMsg = TrackerMenu.purchaseTracker(killerBot.entity(), gt, trackTeam);
            boolean alreadyTracked = trackMsg != null && trackMsg.contains("already");
            gt.clearTracker(killerBot.uuid());
            trackBot.remove();
            System.out.println("[selftest] enemy tracker: set=" + trackSet + " target=" + trackTeam
                    + " status=" + (trackLine != null ? "yes" : "no") + " menu=" + trackerMenuOk
                    + " already=" + alreadyTracked
                    + " cleared=" + (gt.trackedTeam(killerBot.uuid()) == null) + " (expect true, yes, true, true, true)");
            System.out.println("[selftest] bot ai event bridge: kills=" + net.h2020.minestom.ai.BotEvents.bridgedKills()
                    + " killDelta=" + bridgeKillDelta + " stateDelta=" + bridgeStateDelta
                    + " states=" + net.h2020.minestom.ai.BotEvents.bridgedStates()
                    + " sameGame=" + bridgeSameGame + " (expect true, 1, >=0, >0)");
            Profiles.Profile kprof = Profiles.get(killerBot.uuid());
            boolean sawWait = gameEventLog.contains("null->WAITING");
            boolean sawStart = gameEventLog.contains("WAITING->STARTING");
            boolean sawPlay = gameEventLog.contains("STARTING->PLAYING");
            System.out.println("[selftest] game events: states=" + gameEventLog.size()
                    + " sawWait=" + sawWait + " sawStart=" + sawStart + " sawPlay=" + sawPlay
                    + " kills=" + killEvents.get() + " beds=" + bedEvents.get()
                    + " (expect true,true,true, >0, >0)");
            System.out.println("[selftest] profile stats: bwFinalKills=" + kprof.bwFinalKills
                    + " bwBeds=" + kprof.bwBedsBroken + " bwCoins=" + kprof.bwCoins
                    + " bwExp=" + kprof.bwExp + " networkXp=" + Math.round(kprof.levelProgress * 1000)
                    + " (expect 1, 1, 40, 25)");
            LobbySidebar.update(7);
            System.out.println("[selftest] lobby sidebar profile: level=" + kprof.networkLevel
                    + " line=" + LobbySidebar.lines(kprof, 7).get(8));

            // YAML profile persistence + ranks: save a real profile to a temp store, read it back from scratch
            java.util.UUID pid = java.util.UUID.randomUUID();
            Profiles.Profile psave = Profiles.get(pid);
            psave.real = true;
            psave.name = "PersistTest";
            psave.rank = Rank.MVP_PLUS;
            psave.plusColor = "BLUE";
            psave.networkLevel = 42;
            psave.levelProgress = 0.375;
            psave.achievementPoints = 1234;
            psave.karma = 56;
            psave.lobbyNumber = 3;
            psave.playersHidden = true;
            psave.simulatedPing = 120;
            psave.simulatedJitter = 15;
            psave.bwStar = 7;
            psave.bwExp = 450;
            psave.bwCoins = 900;
            psave.bwKills = 11;
            psave.bwFinalKills = 5;
            psave.bwWins = 2;
            psave.bwBedsBroken = 3;
            psave.bwLootChests = 1;
            psave.swLevel = 4;
            psave.swExp = 320;
            psave.swExpProgressPct = 55;
            psave.swCoins = 700;
            psave.swSouls = 8;
            psave.swTokens = 90;
            psave.swKills = 12;
            psave.swWins = 3;
            psave.setLobbyFor("BEDWARS", "Summer Bedwars Lobby 2025");
            psave.lobbyPickedAt.put("bedwars", 1700000000000L);
            psave.pluginData.put("bedwars.quickbuy", "WOOL,FIREBALL");
            psave.bwLosses = 4;
            psave.bwDeaths = 9;
            psave.bwFinalDeaths = 2;
            psave.bwBedsLost = 2;
            psave.bwWinStreak = 3;
            psave.bwBestWinStreak = 6;
            int[] persistMode = psave.bwMode("bedwars_eight_two");
            persistMode[Profiles.Profile.MODE_WINS] = 5;
            persistMode[Profiles.Profile.MODE_FINAL_KILLS] = 7;
            persistMode[Profiles.Profile.MODE_KILLS] = 11;
            java.nio.file.Path tmpProfiles = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"),
                    "lattice-profiles-" + pid + ".yml");
            Profiles.Profile pload = null;
            try {
                Profiles.saveTo(tmpProfiles);
                pload = Profiles.readProfile(tmpProfiles, pid);
                java.nio.file.Files.deleteIfExists(tmpProfiles);
            } catch (java.io.IOException ignored) { }
            boolean persistOk = pload != null && "PersistTest".equals(pload.name) && pload.rank == Rank.MVP_PLUS
                    && "BLUE".equals(pload.plusColor) && pload.networkLevel == 42
                    && Math.abs(pload.levelProgress - 0.375) < 1e-9 && pload.achievementPoints == 1234
                    && pload.lobbyNumber == 3 && pload.playersHidden && pload.simulatedPing == 120
                    && pload.simulatedJitter == 15 && pload.bwStar == 7 && pload.bwExp == 450
                    && pload.bwCoins == 900 && pload.bwKills == 11 && pload.bwFinalKills == 5
                    && pload.bwWins == 2 && pload.bwBedsBroken == 3 && pload.swLevel == 4
                    && pload.swExp == 320 && pload.swExpProgressPct == 55 && pload.swCoins == 700
                    && pload.swSouls == 8 && pload.swTokens == 90 && pload.swKills == 12
                    && pload.swWins == 3 && "Summer Bedwars Lobby 2025".equals(pload.lobbyFor("bedwars"))
                    && Long.valueOf(1700000000000L).equals(pload.lobbyPickedAt.get("bedwars"))
                    && "WOOL,FIREBALL".equals(pload.pluginData.get("bedwars.quickbuy"))
                    && pload.bwLosses == 4 && pload.bwDeaths == 9 && pload.bwFinalDeaths == 2
                    && pload.bwBedsLost == 2 && pload.bwWinStreak == 3 && pload.bwBestWinStreak == 6
                    && pload.bwModes.get("bedwars_eight_two") != null
                    && pload.bwModes.get("bedwars_eight_two")[Profiles.Profile.MODE_WINS] == 5
                    && pload.bwModes.get("bedwars_eight_two")[Profiles.Profile.MODE_FINAL_KILLS] == 7
                    && Math.abs(pload.fkdr() - 2.5) < 1e-9;
            boolean rankParse = Rank.parse("MVP++") == Rank.MVP_PLUS_PLUS && Rank.parse("vip+") == Rank.VIP_PLUS
                    && Rank.parse("default") == Rank.NONE && Rank.parse("bogus") == null;
            boolean levelMath = BedwarsLevels.expForLevel(0) == 500
                    && BedwarsLevels.expForLevel(1) == 1000
                    && BedwarsLevels.expForLevel(4) == 5000
                    && BedwarsLevels.levelForExp(500) == 1
                    && BedwarsLevels.levelForExp(1500) == 2
                    && BedwarsLevels.totalExpForLevel(2) == 1500
                    && "\u00a77[\u00a771\u2735\u00a77] ".equals(
                            BedwarsLevels.prefix(1))
                    && BedwarsLevels.prefix(100).contains("\u00a7f");
            java.util.List<Profiles.TopEntry> topWins = Profiles.top("wins", 10);
            boolean topHasPersist = topWins.stream().anyMatch(t -> pid.equals(t.uuid()));
            int persistRank = Profiles.leaderboardRank(pid, "wins");
            psave.real = false;   // keep the test profile out of the live profiles.yml on later saves
            System.out.println("[selftest] bedwars levels: " + levelMath
                    + " exp=" + BedwarsLevels.suffix(1234.5)
                    + " prefix1='" + BedwarsLevels.prefix(1) + "'"
                    + " prefix100='" + BedwarsLevels.prefix(100) + "'"
                    + " top=" + topWins.size() + " topHasPersist=" + topHasPersist
                    + " persistRank=" + persistRank + " (expect true, 1.2k, rank > 0)");
            System.out.println("[selftest] profile yaml: saved=" + persistOk + " rank=" + pload.rank
                    + " display='" + pload.rankDisplay() + "' prefix='" + pload.prefix() + "'"
                    + " lobby='" + pload.lobbyFor("bedwars") + "' quickbuy='"
                    + pload.pluginData.get("bedwars.quickbuy") + "'"
                    + " sidebarRank='" + LobbySidebar.lines(pload, 7).get(2) + "'"
                    + " parse=" + rankParse
                    + " (expect true, MVP_PLUS, " + Rank.display(Rank.MVP_PLUS, "BLUE") + ", true)");
            BedwarsStatsMenu.open(killerBot.entity());
            net.minestom.server.inventory.Inventory statsInv = killerBot.entity().getOpenInventory()
                    instanceof net.minestom.server.inventory.Inventory si ? si : null;
            boolean statsMenuOpen = statsInv != null && BedwarsStatsMenu.isMenu(statsInv)
                    && BedwarsCommands.topText("wins").startsWith("Bed Wars top wins");
            if (statsInv != null) BedwarsStatsMenu.click(killerBot.entity(), statsInv, 49);
            System.out.println("[selftest] bedwars stats menu: opened=" + statsMenuOpen
                    + " top='" + BedwarsCommands.topText("wins").substring(0,
                            Math.min(40, BedwarsCommands.topText("wins").length())) + "' (expect true)");
            killerBot.remove();
            victimBot.remove();
        }

        // dream rotation + dream modifiers (Lucky, Rush, One Block, Swappage, Voidless)
        if (light != null) {
            java.time.LocalDate dreamDate = java.time.LocalDate.of(2026, 12, 20);
            BedwarsDreamRotation.RotationEntry dr1 = BedwarsDreamRotation.current(dreamDate);
            BedwarsDreamRotation.RotationEntry dr2 = BedwarsDreamRotation.current(dreamDate);
            boolean rotationSame = dr1.mode().equals(dr2.mode());
            boolean dreamRegistered = GameModes.byId(dr1.mode().modeId()) != null;
            boolean calendarMenu = DreamMenu.isMenu(DreamMenu.build());
            System.out.println("[selftest] dream rotation: mode=" + dr1.mode().displayName()
                    + " same=" + rotationSame + " upcoming=" + BedwarsDreamRotation.upcoming(dreamDate, 7).size()
                    + " registered=" + dreamRegistered + " menu=" + calendarMenu
                    + " (expect true, 7, true, true)");

            java.nio.file.Path slimePath = java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds"));
            // lucky block: starts with one, right-click reward rolls an outcome, timer gives more at 30s
            Arena dla = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(), slimePath);
            BedwarsGame dl = new BedwarsGame(dla);
            dl.setModeId("bedwars_dream_lucky");
            Bot luckyBot = new Bot("LuckyBot");
            luckyBot.spawn(dla.instance(), dla.defaultSpawn());
            String luckyTeam = dl.join(luckyBot.uuid());
            dl.forceStart();
            boolean luckyItem = false;
            for (net.minestom.server.item.ItemStack st : luckyBot.entity().getInventory().getItemStacks())
                if (LuckyBlocks.isLuckyBlock(st)) luckyItem = true;
            String luckyOutcome = LuckyBlocks.open(luckyBot.entity(), dl, luckyTeam);
            System.out.println("[selftest] dream lucky: item=" + luckyItem + " given=" + dl.luckyGiven()
                    + " outcome=" + (luckyOutcome != null && !luckyOutcome.isEmpty())
                    + " (expect true, 1, true)");
            luckyBot.remove();

            // rush: mid generators tier III and team starts with upgraded sharpness/armour/forge
            Arena dra = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(), slimePath);
            BedwarsGame drush = new BedwarsGame(dra);
            drush.setModeId("bedwars_dream_rush");
            Bot rushBot = new Bot("RushBot");
            rushBot.spawn(dra.instance(), dra.defaultSpawn());
            String rushTeam = drush.join(rushBot.uuid());
            drush.forceStart();
            int rushTier = drush.midGenerators().isEmpty() ? -1 : drush.midGenerators().get(0).tier();
            System.out.println("[selftest] dream rush: tier=" + rushTier + " sharp="
                    + drush.upgradeLevel(rushTeam, Upgrades.SHARPNESS) + " prot="
                    + drush.upgradeLevel(rushTeam, Upgrades.PROTECTION) + " forge="
                    + drush.upgradeLevel(rushTeam, Upgrades.FORGE) + " (expect 3, 1, 1, 2)");
            rushBot.remove();

            // one block: loot every 5s at the start, then ends the game at 5 minutes
            Arena doa = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(), slimePath);
            BedwarsGame done = new BedwarsGame(doa);
            done.setModeId("bedwars_dream_one_block");
            Bot obBot = new Bot("OneBlockBot");
            obBot.spawn(doa.instance(), doa.defaultSpawn());
            done.join(obBot.uuid());
            done.forceStart();
            int obBefore = 0;
            for (net.minestom.server.item.ItemStack st : obBot.entity().getInventory().getItemStacks())
                if (st != null && !st.isAir()) obBefore++;
            for (int i = 0; i < 100; i++) done.tick();
            int obAfter = 0;
            for (net.minestom.server.item.ItemStack st : obBot.entity().getInventory().getItemStacks())
                if (st != null && !st.isAir()) obAfter++;
            for (int i = 0; i < 5900; i++) done.tick();
            System.out.println("[selftest] dream one block: stacks=" + obBefore + "->" + obAfter
                    + " dream=" + done.isDream("one_block") + " state=" + done.state()
                    + " (expect more items, true, ENDING)");
            obBot.remove();

            // swappage: two teams exchange membership on demand
            Arena dsa = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(), slimePath);
            BedwarsGame dswap = new BedwarsGame(dsa);
            dswap.setModeId("bedwars_dream_swappage");
            Bot s1 = new Bot("SwapA");
            s1.spawn(dsa.instance(), dsa.defaultSpawn());
            String st1 = dswap.join(s1.uuid());
            Bot s2 = new Bot("SwapB");
            s2.spawn(dsa.instance(), dsa.defaultSpawn());
            String st2 = dswap.join(s2.uuid());
            dswap.forceStart();
            boolean didSwap = dswap.swappageSwap();
            boolean membersSwapped = st1 != null && st2 != null && !st1.equals(st2)
                    && st2.equals(dswap.teamOf(s1.uuid())) && st1.equals(dswap.teamOf(s2.uuid()));
            System.out.println("[selftest] dream swappage: teams=" + st1 + "," + st2 + " swapped=" + didSwap
                    + " members=" + membersSwapped + " (expect true, true)");
            s1.remove();
            s2.remove();

            // voidless: falling into the void teleports back instead of killing
            Arena dva = new Arena(light, MinecraftServer.getInstanceManager().createInstanceContainer(), slimePath);
            BedwarsGame dvoid = new BedwarsGame(dva);
            dvoid.setModeId("bedwars_dream_voidless");
            Bot voidBot = new Bot("VoidBot");
            voidBot.spawn(dva.instance(), dva.defaultSpawn());
            String voidTeam = dvoid.join(voidBot.uuid());
            dvoid.forceStart();
            net.minestom.server.coordinate.Pos vp = voidBot.entity().getPosition();
            voidBot.entity().teleport(new net.minestom.server.coordinate.Pos(vp.x(), -5, vp.z()));
            for (int i = 0; i < 10; i++) dvoid.tick();
            System.out.println("[selftest] dream voidless: alive=" + !dvoid.isOut(voidBot.uuid())
                    + " teamKept=" + voidTeam.equals(dvoid.teamOf(voidBot.uuid()))
                    + " y=" + Math.round(voidBot.entity().getPosition().y())
                    + " (expect true, true, >0)");
            // rejoin: disconnect while alive keeps a slot, /rejoin restores the team and kit
            dvoid.onDisconnect(voidBot.uuid());
            boolean rejoinReady = dvoid.canRejoin(voidBot.uuid())
                    && dvoid.teamOf(voidBot.uuid()) == null;
            boolean rejoined = dvoid.rejoin(voidBot.entity());
            boolean rejoinKit = voidTeam.equals(dvoid.teamOf(voidBot.uuid()))
                    && !dvoid.canRejoin(voidBot.uuid())
                    && voidBot.entity().getInventory().getItemStack(0).material()
                            == net.minestom.server.item.Material.WOODEN_SWORD;
            System.out.println("[selftest] rejoin: ready=" + rejoinReady + " rejoined=" + rejoined
                    + " team=" + dvoid.teamOf(voidBot.uuid()) + " kit=" + rejoinKit
                    + " (expect true, true, " + voidTeam + ", true)");
            voidBot.remove();
        }

        // show: pay in iron, get wool; a purchase you cannot afford changes nothing
        net.minestom.server.inventory.Inventory inv = new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "shop test");
        inv.addItemStack(net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 10));
        boolean bought = Shop.buy(inv, ShopItem.WOOL);
        System.out.println("[selftest] shop: WOOL with 10 iron -> bought=" + bought
                + " ironLeft=" + Shop.count(inv, net.minestom.server.item.Material.IRON_INGOT)
                + " wool=" + Shop.count(inv, net.minestom.server.item.Material.WHITE_WOOL)
                + " (expect true, 6, 16)");
        boolean unaffordable = Shop.buy(inv, ShopItem.DIAMOND_SWORD);
        System.out.println("[selftest] shop: DIAMOND_SWORD with no emeralds -> " + unaffordable + " (expect false)");

        // exact deliveries of the Bukkit shop: team colours, unbreakable enchanted bows, potion effects, KB stick
        net.minestom.server.item.ItemStack dWool = Shop.deliver(ShopItem.WOOL, "aqua", 0);
        net.minestom.server.item.ItemStack dClay = Shop.deliver(ShopItem.HARDENED_CLAY, "aqua", 0);
        net.minestom.server.item.ItemStack dGlass = Shop.deliver(ShopItem.BLAST_PROOF_GLASS, "red", 0);
        net.minestom.server.item.ItemStack dPower = Shop.deliver(ShopItem.POWER_BOW, "red", 0);
        net.minestom.server.item.ItemStack dPunch = Shop.deliver(ShopItem.PUNCH_BOW, "red", 0);
        net.minestom.server.item.ItemStack dStick = Shop.deliver(ShopItem.KNOCKBACK_STICK, "red", 0);
        net.minestom.server.item.ItemStack dSword = Shop.deliver(ShopItem.DIAMOND_SWORD, "red", 2);
        net.minestom.server.item.ItemStack dSpeed = Shop.deliver(ShopItem.SPEED_POTION, "red", 0);
        net.minestom.server.item.ItemStack dJump = Shop.deliver(ShopItem.JUMP_POTION, "red", 0);
        net.minestom.server.item.ItemStack dInvis = Shop.deliver(ShopItem.INVISIBILITY_POTION, "red", 0);
        var powerEn = dPower.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        var punchEn = dPunch.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        var stickEn = dStick.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        var swordEn = dSword.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
        var speedPc = dSpeed.get(net.minestom.server.component.DataComponents.POTION_CONTENTS);
        var jumpPc = dJump.get(net.minestom.server.component.DataComponents.POTION_CONTENTS);
        var invisPc = dInvis.get(net.minestom.server.component.DataComponents.POTION_CONTENTS);
        var speedEff = speedPc == null || speedPc.customEffects().isEmpty() ? null : speedPc.customEffects().get(0);
        var jumpEff = jumpPc == null || jumpPc.customEffects().isEmpty() ? null : jumpPc.customEffects().get(0);
        var invisEff = invisPc == null || invisPc.customEffects().isEmpty() ? null : invisPc.customEffects().get(0);
        boolean powerUnbreak = dPower.get(net.minestom.server.component.DataComponents.UNBREAKABLE) != null;
        String speedName = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(dSpeed.get(net.minestom.server.component.DataComponents.CUSTOM_NAME));
        System.out.println("[selftest] shop delivery: wool=" + dWool.material().name() + "x" + dWool.amount()
                + " clay=" + dClay.material().name() + "x" + dClay.amount()
                + " glass=" + dGlass.material().name() + "x" + dGlass.amount()
                + " power=" + (powerEn == null ? -1 : powerEn.level(net.minestom.server.item.enchant.Enchantment.POWER))
                + " punch=" + (punchEn == null ? -1 : punchEn.level(net.minestom.server.item.enchant.Enchantment.PUNCH))
                + " unbreakable=" + powerUnbreak
                + " stickKb=" + (stickEn == null ? -1 : stickEn.level(net.minestom.server.item.enchant.Enchantment.KNOCKBACK))
                + " swordSharp=" + (swordEn == null ? -1 : swordEn.level(net.minestom.server.item.enchant.Enchantment.SHARPNESS))
                + " speed=" + (speedEff == null ? "null" : speedEff.id().key().asString() + ":" + speedEff.amplifier()
                        + ":" + speedEff.duration())
                + " jump=" + (jumpEff == null ? "null" : jumpEff.id().key().asString() + ":" + jumpEff.amplifier()
                        + ":" + jumpEff.duration())
                + " invis=" + (invisEff == null ? "null" : invisEff.id().key().asString() + ":" + invisEff.amplifier()
                        + ":" + invisEff.duration())
                + " name='" + speedName + "'"
                + " (expect minecraft:light_blue_wool x16, light_blue_terracotta, red_stained_glass x4, 1, 1, true, 1, 2, speed:1:900, jump_boost:4:900, invisibility:0:600, Speed II Potion (45 seconds))");

        // shop menu: Bukkit layout - 8 tabs on row 0, separator row 9..17 (selected tab lime), items in SLOTS 19..43
        net.minestom.server.inventory.Inventory shopHome = ShopMenu.home();
        ShopMenu.Page homePage = ShopMenu.pageOf(shopHome);
        int homeCats = homePage.categories.size();
        net.minestom.server.inventory.Inventory blocksPage = ShopMenu.category(ShopCategory.BLOCKS);
        ShopMenu.Page blocksPageP = ShopMenu.pageOf(blocksPage);
        int blocksItems = blocksPageP.items.size();
        blocksPage.setItemStack(19, net.minestom.server.item.ItemStack.AIR);
        ShopMenu.restore(blocksPageP, 19);
        boolean shopRestored = blocksPage.getItemStack(19).material() != net.minestom.server.item.Material.AIR;
        System.out.println("[selftest] shop menu: size=" + shopHome.getSize() + " tabs=" + homeCats
                + " quickItems=" + homePage.quickIndex.size() + " blocks=" + blocksItems
                + " firstSlot=" + ShopMenu.SLOTS[0] + " restored=" + shopRestored
                + " (expect 54, 8, 20, 7, 19, true)");
        net.minestom.server.inventory.Inventory armorShop = ShopMenu.category(ShopCategory.ARMOR);
        ShopMenu.Page armorPage = ShopMenu.pageOf(armorShop);
        StringBuilder armorIcons = new StringBuilder();
        boolean armorBoots = true;
        for (java.util.Map.Entry<Integer, ShopItem> en : armorPage.items.entrySet()) {
            ShopItem it = en.getValue();
            if (it != ShopItem.CHAINMAIL_ARMOR && it != ShopItem.IRON_ARMOR && it != ShopItem.DIAMOND_ARMOR) continue;
            net.minestom.server.item.ItemStack disp = armorPage.display.get(en.getKey());
            if (disp == null) disp = armorShop.getItemStack(en.getKey());
            String mat = disp.material().name();
            if (armorIcons.length() > 0) armorIcons.append(",");
            armorIcons.append(mat);
            if (!mat.endsWith("_boots")) armorBoots = false;
        }
        System.out.println("[selftest] shop armor icons: " + armorIcons + " boots=" + armorBoots
                + " (expect minecraft:chainmail_boots,minecraft:iron_boots,minecraft:diamond_boots, boots=true)");

        // quick buy layout: shift-click from a category opens the slot picker, set at slot 43, shift-click removes
        java.util.UUID quickId = java.util.UUID.randomUUID();
        net.minestom.server.inventory.Inventory catForAdd = ShopMenu.category(ShopCategory.BLOCKS);
        StringBuilder qbReply = new StringBuilder();
        net.minestom.server.inventory.Inventory addPage = ShopMenu.click(arena.instance(), quickId,
                new net.minestom.server.inventory.PlayerInventory(), ShopMenu.pageOf(catForAdd),
                ShopMenu.SLOTS[0], net.minestom.server.inventory.click.ClickType.SHIFT_CLICK,
                qbReply::append);
        boolean addOpened = addPage != null && ShopMenu.pageOf(addPage).addPage;
        net.minestom.server.inventory.Inventory afterSet = ShopMenu.click(arena.instance(), quickId,
                new net.minestom.server.inventory.PlayerInventory(), ShopMenu.pageOf(addPage),
                ShopMenu.SLOTS[20], net.minestom.server.inventory.click.ClickType.LEFT_CLICK, qbReply::append);
        ShopItem setItem = ShopMenu.quickBuy(quickId)[20];
        String storedLayout = Profiles.playerData(quickId, ShopMenu.QUICK_BUY_KEY);
        net.minestom.server.inventory.Inventory afterRemove = ShopMenu.click(arena.instance(), quickId,
                new net.minestom.server.inventory.PlayerInventory(), ShopMenu.pageOf(afterSet),
                ShopMenu.SLOTS[20], net.minestom.server.inventory.click.ClickType.SHIFT_CLICK, qbReply::append);
        ShopItem removedItem = ShopMenu.quickBuy(quickId)[20];
        String badLayout = ShopMenu.setLayoutNames(java.util.UUID.randomUUID(),
                java.util.Arrays.asList("WOOL", "NOT_AN_ITEM"));
        boolean namesOk = ShopMenu.setLayoutNames(quickId,
                java.util.Arrays.asList("wool", "iron_sword", "fireball")) == null;
        ShopItem[] reloaded = ShopMenu.fromStored(storedLayout);
        System.out.println("[selftest] quick buy: addPage=" + addOpened + " set=" + setItem
                + " storedHas=" + (storedLayout != null && storedLayout.contains("WOOL"))
                + " removed=" + removedItem + " invalidRejected=" + (badLayout != null)
                + " names=" + namesOk + " roundTrip=" + (reloaded != null && reloaded[0] == ShopItem.WOOL)
                + " (expect true, WOOL, true, null, true, true, true)");

        // skywars kits: every kit has contents, and insane changes some of them
        System.out.println("[selftest] skywars kits: " + SkywarsKits.values().length
                + " default=" + SkywarsKits.DEFAULT.contents(false).size()
                + " archer insane=" + SkywarsKits.ARCHER.contents(true).size()
                + " armorer insane=" + SkywarsKits.ARMORER.contents(true).size());
        net.minestom.server.inventory.Inventory kitInv = new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "kit");
        SkywarsKits.DEFAULT.apply(kitInv, false);
        int kitStacks = 0;
        for (int i = 0; i < kitInv.getSize(); i++) if (!kitInv.getItemStack(i).isAir()) kitStacks++;
        System.out.println("[selftest] skywars kit applied: " + kitStacks + " stacks (expect 3)");

        // skywars loot: fill three island chests + a mid chest and count what landed
        java.util.Random lootRnd = new java.util.Random(1234);
        java.util.List<net.minestom.server.inventory.Inventory> chests = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) chests.add(new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "island " + i));
        ChestFiller.fillIsland(chests, SkywarsLoot.NORMAL_ISLAND, lootRnd);
        int islandItems = 0;
        for (net.minestom.server.inventory.Inventory c : chests)
            for (int i = 0; i < c.getSize(); i++) if (!c.getItemStack(i).isAir()) islandItems++;
        net.minestom.server.inventory.Inventory mid = new net.minestom.server.inventory.Inventory(
                net.minestom.server.inventory.InventoryType.CHEST_3_ROW, "mid");
        ChestFiller.fillMid(mid, SkywarsLoot.NORMAL_MID, lootRnd);
        int midItems = 0;
        for (int i = 0; i < mid.getSize(); i++) if (!mid.getItemStack(i).isAir()) midItems++;
        System.out.println("[selftest] skywars loot: island chests=" + chests.size() + " items=" + islandItems
                + " mid items=" + midItems + " tables=" + SkywarsLoot.NORMAL_ISLAND.entries().size()
                + "/" + SkywarsLoot.NORMAL_MID.entries().size());

        net.minestom.server.inventory.Inventory mm = ModeMenu.build("BEDWARS");
        int mmMapped = 0;
        for (int i = 0; i < mm.getSize(); i++) if (ModeMenu.modeAt(mm, i) != null) mmMapped++;
        System.out.println("[selftest] mode menu: size=" + mm.getSize() + " mapped=" + mmMapped
                + " first=" + (ModeMenu.modeAt(mm, 10) == null ? "null" : ModeMenu.modeAt(mm, 10).id()));

        System.out.println("[selftest] modes: " + GameModes.all().size() + " (bedwars "
                + GameModes.of("BEDWARS").size() + ", skywars " + GameModes.of("SKYWARS").size()
                + ", duels " + GameModes.of("DUELS").size() + ", practice "
                + GameModes.of("PRACTICE").size() + ")");
        net.minestom.server.inventory.Inventory pm = ModeMenu.build("PRACTICE");
        int pmMapped = 0;
        for (int i = 0; i < pm.getSize(); i++) if (ModeMenu.modeAt(pm, i) != null) pmMapped++;
        System.out.println("[selftest] practice menu: mapped=" + pmMapped + " (expect 9)");
        BridgingDrill bd = new BridgingDrill(false);
        net.minestom.server.instance.InstanceContainer bdi =
                net.minestom.server.MinecraftServer.getInstanceManager().createInstanceContainer();
        bd.build(bdi);
        System.out.println("[selftest] bridging drill: endX=" + bd.endX() + " gapBlocks=" + bd.gapBlocks()
                + " nearFinish=" + bd.nearFinish(new net.minestom.server.coordinate.Pos(11, 64, 0)) + ","
                + bd.nearFinish(new net.minestom.server.coordinate.Pos(0, 64, 0))
                + " farBlock=" + bdi.getBlock(11, 64, 0).name()
                + " marker=" + bdi.getBlock(11, 65, 0).name() + " grow=" + bd.grow());
        PracticeGame bpg = new PracticeGame(GameModes.byId("practice_bridge"));
        net.minestom.server.inventory.PlayerInventory bkit =
                new net.minestom.server.inventory.PlayerInventory();
        bpg.bridging().applyKit(bkit);
        System.out.println("[selftest] practice bridge: bridging=" + (bpg.bridging() != null)
                + " endBlock=" + bpg.instance().getBlock(11, 64, 0).name()
                + " kit0=" + bkit.getItemStack(0).material().name() + "x" + bkit.getItemStack(0).amount()
                + " kit1=" + bkit.getItemStack(1).material().name());
        BridgingDrill bdRun = new BridgingDrill(false);
        bdRun.build(bdi);
        java.util.UUID brid = java.util.UUID.randomUUID();
        bdRun.observe(brid, new net.minestom.server.coordinate.Pos(0, 65, 0), 100);
        bdRun.observe(brid, new net.minestom.server.coordinate.Pos(5, 65, 0), 110);
        for (int i = 0; i < 11; i++) bdRun.blocksPlaced(brid);
        BridgingDrill.Crossing bc = bdRun.observe(brid, new net.minestom.server.coordinate.Pos(11, 65, 0), 160);
        System.out.println("[selftest] bridge crossing: ms=" + (bc == null ? "null" : bc.ms()) + " blocks="
                + (bc == null ? "-" : bc.blocks()) + " gap=" + (bc == null ? "-" : bc.gap())
                + " hud=" + bdRun.hud(brid) + " (expect 2500, 11, 10)");
        PracticeGame fjg = new PracticeGame(GameModes.byId("practice_fireballjump"));
        net.minestom.server.inventory.PlayerInventory fjkit =
                new net.minestom.server.inventory.PlayerInventory();
        fjg.fireballJump().applyKit(fjkit);
        System.out.println("[selftest] fireball jump: farPlatform=" + fjg.instance().getBlock(0, 64, -13).name()
                + " rim=" + fjg.instance().getBlock(3, 65, -13).name()
                + " landingOnFar=" + fjg.fireballJump().onFarSide(fjg.fireballJump().landing())
                + " spawnOnFar=" + fjg.fireballJump().onFarSide(fjg.fireballJump().spawn())
                + " kit0=" + fjkit.getItemStack(0).material().name() + "x" + fjkit.getItemStack(0).amount()
                + " kit8=" + fjkit.getItemStack(8).material().name() + "x" + fjkit.getItemStack(8).amount());
        FireballJumpDrill fjd = new FireballJumpDrill();
        java.util.UUID fu = java.util.UUID.randomUUID();
        fjd.onThrow(fu, 100);
        fjd.tick(fu, fjd.spawn(), true, 0.5, 105);
        boolean fjCross1 = fjd.tick(fu, fjd.landing(), true, 0.0, 160);
        boolean fjCross2 = fjd.tick(fu, fjd.landing(), true, 0.0, 162);   // still standing there: no second crossing
        System.out.println("[selftest] fireball jump scoring: first=" + fjCross1 + " second=" + fjCross2
                + " best=" + fjd.run(fu).bestMs + " boosts=" + fjd.run(fu).boosts
                + " hud=" + fjd.hud(fu) + " (expect true, false, 3000, 1)");
        PracticeGame bwg = new PracticeGame(GameModes.byId("practice_bow"));
        net.minestom.server.inventory.PlayerInventory bwkit2 =
                new net.minestom.server.inventory.PlayerInventory();
        bwg.bow().applyKit(bwkit2);
        net.minestom.server.item.ItemStack bbow = bwkit2.getItemStack(0);
        net.minestom.server.item.component.EnchantmentList bbowEn = bbow.get(
                net.minestom.server.component.DataComponents.ENCHANTMENTS);
        System.out.println("[selftest] npc skin names: " + LobbyNpcs.readSkinNames(
                java.nio.file.Path.of("run/plugins/Lattice/config.yml")).keySet());
        net.minestom.server.entity.PlayerSkin npcSkin = NpcSkins.defaultSkin();
        System.out.println("[selftest] npc skin: fetched=" + (npcSkin != null) + " texturesLength="
                + (npcSkin == null ? -1 : npcSkin.textures().length())
                + " (expect true, > 50)");
        System.out.println("[selftest] bow targets: " + bwg.bow().targetCount() + " (expect 4)");
        java.util.UUID bowU = java.util.UUID.randomUUID();
        bwg.bow().onShoot(bowU);
        bwg.bow().onShoot(bowU);
        boolean bowHit = bwg.bow().onArrowHit(bowU, 2, 26.3, 0, 26.0);
        System.out.println("[selftest] bow power: full=" + Bows.speed(20) + " half=" + Bows.power(10)
                + " tap=" + Bows.power(1) + " (expect 3.0, 0.5, 0.15)");
        System.out.println("[selftest] bow scoring: hit=" + bowHit + " hud=" + bwg.bow().hud(bowU)
                + " (expect hit=true, hits 1/2 (50%), longest 26, bands 0/0/1/0)");
        System.out.println("[selftest] bow drill: plinth=" + bwg.instance().getBlock(10, 64, 0).name()
                + " pad=" + bwg.instance().getBlock(0, 64, 0).name()
                + " rim=" + bwg.instance().getBlock(3, 65, 0).name()
                + " bow=" + bbow.material().name() + " infinity="
                + (bbowEn == null ? 0 : bbowEn.level(net.minestom.server.item.enchant.Enchantment.INFINITY))
                + " power=" + (bbowEn == null ? 0 : bbowEn.level(net.minestom.server.item.enchant.Enchantment.POWER))
                + " arrows=" + bwkit2.getItemStack(1).amount());
        PracticeGame fdg = new PracticeGame(GameModes.byId("practice_fireball"));
        net.minestom.server.inventory.PlayerInventory fdkit =
                new net.minestom.server.inventory.PlayerInventory();
        fdg.fireballDrill().applyKit(fdkit);
        net.minestom.server.item.ItemStack fdSword = fdkit.getItemStack(0);
        net.minestom.server.item.component.EnchantmentList fdEn = fdSword.get(
                net.minestom.server.component.DataComponents.ENCHANTMENTS);
        System.out.println("[selftest] fireball drill: pad=" + fdg.instance().getBlock(0, 64, 0).name()
                + " launcher=" + fdg.instance().getBlock(0, 64, -26).name()
                + " rim=" + fdg.instance().getBlock(0, 65, -17).name()
                + " sword=" + fdSword.material().name() + " unbreaking="
                + (fdEn == null ? 0 : fdEn.level(net.minestom.server.item.enchant.Enchantment.UNBREAKING)));
        PracticeGame gsg = new PracticeGame(GameModes.byId("practice_gamesense"));
        net.minestom.server.inventory.PlayerInventory gskit =
                new net.minestom.server.inventory.PlayerInventory();
        gsg.gameSense().applyKit(gskit);
        System.out.println("[selftest] game sense: pad=" + gsg.instance().getBlock(0, 64, 0).name()
                + " rim=" + gsg.instance().getBlock(4, 66, 0).name()
                + " kit4=" + gskit.getItemStack(4).material().name());
        PracticeGame bdg = new PracticeGame(GameModes.byId("practice_beddefence"));
        net.minestom.server.inventory.PlayerInventory bdkit =
                new net.minestom.server.inventory.PlayerInventory();
        bdg.bedDefence().applyKit(bdkit);
        System.out.println("[selftest] bed defence: bed=" + bdg.instance().getBlock(0, 65, 0).name()
                + "/" + bdg.instance().getBlock(1, 65, 0).name()
                + " shelf=" + bdg.instance().getBlock(-14, 64, 0).name()
                + " model=" + bdg.instance().getBlock(-12, 65, 0).name()
                + " kit0=" + bdkit.getItemStack(0).material().name() + "x" + bdkit.getItemStack(0).amount()
                + " kit1=" + bdkit.getItemStack(1).material().name()
                + " kit2=" + bdkit.getItemStack(2).material().name()
                + " kit8=" + bdkit.getItemStack(8).material().name());
        PracticeGame bcg = new PracticeGame(GameModes.byId("practice_blockclutch"));
        net.minestom.server.inventory.PlayerInventory bckit =
                new net.minestom.server.inventory.PlayerInventory();
        bcg.blockClutch().applyKit(bckit);
        System.out.println("[selftest] block clutch: floor=" + bcg.instance().getBlock(0, 71, 0).name()
                + " body=" + bcg.instance().getBlock(0, 70, 0).name()
                + " edge=" + bcg.instance().getBlock(-8, 71, 4).name()
                + " kit0=" + bckit.getItemStack(0).material().name() + "x" + bckit.getItemStack(0).amount()
                + " kit1=" + bckit.getItemStack(1).material().name());
        PracticeGame big = new PracticeGame(GameModes.byId("practice_blockin"));
        net.minestom.server.inventory.PlayerInventory bikit =
                new net.minestom.server.inventory.PlayerInventory();
        big.blockIn().applyKit(bikit);
        System.out.println("[selftest] block in: platform=" + big.instance().getBlock(0, 64, 0).name()
                + " defence=" + big.instance().getBlock(0, 67, 0).name()
                + " bed=" + big.instance().getBlock(0, 65, 0).name()
                + " kit0=" + bikit.getItemStack(0).material().name() + "x" + bikit.getItemStack(0).amount()
                + " kit1=" + bikit.getItemStack(1).material().name()
                + " kit2=" + bikit.getItemStack(2).material().name());
        BlockInDrill bid = new BlockInDrill();
        java.util.UUID bu = java.util.UUID.randomUUID();
        bid.onBreak(bu, 0, 67, 0, 100);
        int openAfterBreak = bid.holesOpen(bu);
        long sealed = bid.onPlace(bu, 0, 67, 0, 160);
        System.out.println("[selftest] block in scoring: openAfterBreak=" + openAfterBreak + " sealedMs=" + sealed
                + " completed=" + bid.completed(bu) + " best=" + bid.bestMs(bu) + " hud=" + bid.hud(bu)
                + " (expect 1, 3000, 1, 3000)");
        System.out.println("[selftest] bed defence levels: startLevel=" + bdg.bedDefence().level()
                + " completeAtStart=" + bdg.bedDefence().complete(bdg.instance()));
        for (String row : BedDefenceDrill.LEVEL1) {
            String[] c = row.split(",");
            bdg.instance().setBlock(BedDefenceDrill.BED_X + Integer.parseInt(c[0]),
                    BedDefenceDrill.BED_Y + Integer.parseInt(c[1]),
                    BedDefenceDrill.BED_Z + Integer.parseInt(c[2]),
                    net.minestom.server.instance.block.Block.fromKey("minecraft:red_wool"));
        }
        boolean lvl1Done = bdg.bedDefence().complete(bdg.instance());
        bdg.bedDefence().advance(bdg.instance());
        boolean clearedCell = bdg.instance().getBlock(0, 66, 0).air();
        System.out.println("[selftest] bed defence built: completeAfterBuild=" + lvl1Done
                + " nextLevel=" + bdg.bedDefence().level()
                + " modelCell=" + bdg.instance().getBlock(-13, 65, 0).name()
                + " clearedCell=" + clearedCell + " hud='" + bdg.bedDefence().hud(java.util.UUID.randomUUID()) + "'"
                + " (expect true, 2, minecraft:red_wool, true)");
        PracticeGame pgJoin = new PracticeGame(GameModes.byId("practice_bow"));
        Bot pracBot = new Bot("PracBot");
        pgJoin.join(pracBot.entity());
        System.out.println("[selftest] practice join: players=" + pgJoin.players()
                + " kit0=" + pracBot.entity().getInventory().getItemStack(0).material().name()
                + " state=" + pgJoin.state() + " (expect 1, bow, PLAYING)");
        pracBot.remove();
        FireballDrill frd = new FireballDrill();
        frd.start();
        for (int i = 0; i < 60; i++) frd.tick(bdi, new java.util.ArrayList<>(), new java.util.Random(1));
        System.out.println("[selftest] fireball drill loop: launchedWithNoPlayers=" + frd.launched()
                + " hud=" + frd.hud(java.util.UUID.randomUUID()) + " (expect 0, Deflected 0 | Hit 0 | Streak 0 (best 0))");
        BedDefenceDrill bdd = new BedDefenceDrill();
        net.minestom.server.instance.InstanceContainer bdi2 =
                net.minestom.server.MinecraftServer.getInstanceManager().createInstanceContainer();
        bdd.build(bdi2);
        java.util.UUID du = java.util.UUID.randomUUID();
        int dt = 100;
        for (String row : BedDefenceDrill.LEVEL1) {
            String[] c = row.split(",");
            bdd.placed(du, BedDefenceDrill.BED_X + Integer.parseInt(c[0]),
                    BedDefenceDrill.BED_Y + Integer.parseInt(c[1]),
                    BedDefenceDrill.BED_Z + Integer.parseInt(c[2]), dt);
            dt += 5;
        }
        long bddMs = bdd.finish(du, 160);
        System.out.println("[selftest] bed defence clock: ms=" + bddMs + " done=" + bdd.done(du)
                + " best=" + bdd.bestMs(du) + " (expect 3000, 1, 3000)");
        GameSenseDrill gsd = new GameSenseDrill();
        System.out.println("[selftest] game sense quiz: scenarios=" + gsd.questionCount()
                + " hud=" + gsd.hud(java.util.UUID.randomUUID()));
        BlockClutchDrill bcd = new BlockClutchDrill();
        System.out.println("[selftest] block clutch scoring: hud=" + bcd.hud(java.util.UUID.randomUUID()));
        Bot rb = BotRegistry.spawn(game.arena().instance(), game.teamSpawn(upTeam));
        rb.setBrain(new WanderBrain(new java.util.Random(3), 0.25, 20));
        net.minestom.server.coordinate.Pos beforeW = rb.entity().getPosition();
        for (int i = 0; i < 20; i++) rb.tickBrain();
        System.out.println("[selftest] wander brain: moved=" + (rb.entity().getPosition().distance(beforeW) > 0.1)
                + " brain=" + (rb.brain() != null));
        int rosterAfterSpawn = BotRegistry.count();
        BotRegistry.clear();
        System.out.println("[selftest] bot roster: spawned=" + rb.name().length() + "-char name, count="
                + rosterAfterSpawn + " afterClear=" + BotRegistry.count() + " (expect >0, 1, 0)");
        System.out.println("[selftest] bot name gen: " + new NameGenerator(new java.util.Random(7)).next()
                + " / " + Bot.random(new java.util.Random(11)).name());

        // bot settings: load/save, switches applied, the GUI toggles, average skill roll and preview commands
        java.nio.file.Path tmpBotCfg = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"),
                "lattice-bots-" + java.util.UUID.randomUUID() + ".yml");
        BotSettings bs = new BotSettings(tmpBotCfg);
        boolean bsDefaults = bs.averageSkill == BotSettings.DEFAULT_SKILL && bs.perceivedLatency && bs.blockPlay
                && bs.fireballPlay && bs.bedRaid && !bs.diagonalStance;
        bs.averageSkill = 0.72;
        bs.blockPlay = false;
        bs.diagonalStance = true;
        bs.save();
        BotSettings bs2 = new BotSettings(tmpBotCfg);
        boolean bsPersist = Math.abs(bs2.averageSkill - 0.72) < 1e-9 && !bs2.blockPlay && bs2.diagonalStance
                && bs2.perceivedLatency && bs2.fireballPlay && bs2.bedRaid;
        bs2.apply();
        boolean bsApplied = !net.h2020.minestom.ai.combat.CombatTuning.blockPlay
                && net.h2020.minestom.ai.perception.LagView.enabled
                && net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance
                && net.h2020.minestom.ai.combat.CombatTuning.fireballPlay
                && net.h2020.minestom.ai.combat.CombatTuning.bedRaid;
        bs2.reset();
        boolean bsReset = bs2.averageSkill == BotSettings.DEFAULT_SKILL
                && net.h2020.minestom.ai.combat.CombatTuning.blockPlay
                && !net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance
                && net.h2020.minestom.ai.combat.CombatTuning.fireballPlay
                && net.h2020.minestom.ai.combat.CombatTuning.bedRaid;
        BotSettingsMenu bsMenu = new BotSettingsMenu(bs2);
        Bot menuBot = new Bot("MenuBot");
        menuBot.spawn(Lobby.instance(), Lobby.spawn());
        bsMenu.open(menuBot.entity());
        net.minestom.server.inventory.AbstractInventory openedMenu = menuBot.entity().getOpenInventory();
        boolean menuOpen = openedMenu instanceof net.minestom.server.inventory.Inventory mi && bsMenu.isMenu(mi);
        net.minestom.server.inventory.Inventory menuInv = openedMenu instanceof net.minestom.server.inventory.Inventory mi ? mi : null;
        boolean menuClick = menuInv != null && BotSettingsMenu.handleClick(menuBot.entity(), menuInv, 21,
                net.minestom.server.inventory.click.ClickType.LEFT_CLICK) && !bs2.blockPlay;
        if (menuInv != null) BotSettingsMenu.handleClick(menuBot.entity(), menuInv, 40,
                net.minestom.server.inventory.click.ClickType.LEFT_CLICK);
        boolean menuReset = bs2.blockPlay;
        menuBot.entity().closeInventory();
        menuBot.remove();
        net.h2020.minestom.ai.api.bot.BotSkill rolledHigh =
                net.h2020.minestom.ai.api.bot.BotSkill.roll(0.86, new java.util.Random(3));
        net.h2020.minestom.ai.api.bot.BotSkill rolledMix =
                net.h2020.minestom.ai.api.bot.BotSkill.roll(-1, new java.util.Random(3));
        BotRegistry.setAverageSkill(0.86);
        Bot skillBot = BotRegistry.spawn(game.arena().instance(), game.teamSpawn(upTeam));
        boolean skillSpawn = skillBot.profile().skill.overall > rolledMix.overall - 0.01
                && skillBot.profile().skill.overall >= 0.03 && skillBot.profile().skill.overall <= 0.98;
        BotRegistry.remove(skillBot);
        BotRegistry.setAverageSkill(-1);
        BotRegistry.setAverageSkill(BotSettings.DEFAULT_SKILL);

        Bot prevBot = BotRegistry.spawnNamed(game.arena().instance(), game.teamSpawn(upTeam), "PreviewBot", "REACH");
        boolean namedOk = prevBot != null && "PreviewBot".equals(prevBot.name()) && "REACH".equals(prevBot.cheat());
        net.minestom.server.command.CommandManager cm = MinecraftServer.getCommandManager();
        net.minestom.server.command.ConsoleSender console = cm.getConsoleSender();
        java.nio.file.Path realBotCfg = BotsModule.settings() == null ? null : BotsModule.settings().file();
        if (BotsModule.settings() != null && tmpBotCfg.getParent() != null) {
            try {
                BotsModule.settings().setFile(tmpBotCfg);
            } catch (Throwable ignored) { }
        }
        boolean cmdLook = cm.execute(console, "lattice bot look PreviewBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean cmdPreview = cm.execute(console, "lattice bot preview PreviewBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean cmdHelp = cm.execute(console, "lattice bot help").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean cmdWhy = cm.execute(console, "lattice bot why").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean cmdSkill = cm.execute(console, "lattice bot skill 0.66").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && Math.abs(BotRegistry.averageSkill() - 0.66) < 1e-9;
        boolean cmdSelf = prevBot != null && cm.execute(prevBot.entity(), "lattice bot self").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean cmdSettings = prevBot != null && cm.execute(prevBot.entity(), "lattice bot settings").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean cmdCheat = prevBot != null && cm.execute(console, "lattice bot cheat PreviewBot KILLAURA").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && "KILLAURA".equals(prevBot.cheat());
        if (prevBot != null) prevBot.entity().closeInventory();
        if (BotsModule.settings() != null && realBotCfg != null) {
            try {
                BotsModule.settings().setFile(tmpBotCfg);
                cm.execute(console, "lattice bot skill default");
                BotsModule.settings().setFile(realBotCfg);
            } catch (Throwable ignored) { }
        }
        BotRegistry.setAverageSkill(-1);
        try { java.nio.file.Files.deleteIfExists(tmpBotCfg); } catch (java.io.IOException ignored) { }
        if (prevBot != null) BotRegistry.remove(prevBot);
        System.out.println("[selftest] bot settings: defaults=" + bsDefaults + " persist=" + bsPersist
                + " applied=" + bsApplied + " reset=" + bsReset + " menuOpen=" + menuOpen + " click=" + menuClick
                + " menuReset=" + menuReset + " rollHigh=" + (rolledHigh.overall > 0.5) + " spawn=" + skillSpawn
                + " named=" + namedOk
                + " cmds look=" + cmdLook + " preview=" + cmdPreview + " help=" + cmdHelp + " why=" + cmdWhy
                + " skill=" + cmdSkill + " self=" + cmdSelf + " settings=" + cmdSettings + " cheat=" + cmdCheat
                + " (expect all true)");
        Bot lb = BotRegistry.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.coordinate.Pos beforeL = lb.entity().getPosition();
        net.minestom.server.entity.Player lbRaw = lb.entity();
        boolean lbOnlineLookup = net.minestom.server.MinecraftServer.getConnectionManager()
                .getOnlinePlayerByUuid(lb.uuid()) == lbRaw;
        boolean lbMoved = false;
        for (int i = 0; i < 1600 && !lbMoved; i++) {
            net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
            lb.tickBrain();
            lbMoved = lb.entity().getPosition().distance(beforeL) > 0.05;
        }
        boolean lbBrain = lb.brain() instanceof net.h2020.minestom.ai.brain.LobbyBrain;
        boolean lbRegistered = net.h2020.minestom.ai.BotAI.brainOf(lb.player()) == lb.brain();
        boolean lbSkin = lb.entity().getSkin() != null;
        boolean lbInLobby = Lobby.instance().getPlayers().contains(lbRaw) && !lb.removed();
        Bot noWorld = new Bot("NoWorldBot");
        boolean noWorldSafe = true;
        try {
            noWorld.setBrain(new net.h2020.minestom.ai.brain.LobbyBrain());
            for (int i = 0; i < 5; i++) noWorld.tickBrain();
        } catch (Throwable t) {
            noWorldSafe = false;
            System.out.println("[selftest] no-world bot error: " + t);
        }
        noWorld.remove();
        System.out.println("[selftest] bot lobby: spawned=" + (lb.name() != null && lb.name().length() >= 3)
                + " brain=" + (lb.brain() == null ? "null" : lb.brain().getClass().getSimpleName())
                + " brainOf=" + lbRegistered + " onlineLookup=" + lbOnlineLookup
                + " skin=" + lbSkin + " inLobby=" + lbInLobby + " moved=" + lbMoved
                + " noWorldSafe=" + noWorldSafe
                + " (expect true LobbyBrain true true true true true true)");
        BotRegistry.clear();
        int lobbyBotTarget = LobbyBots.target();
        int lobbyFillAdded = LobbyBots.setCount(Lobby.instance(), Lobby.MAIN, 2);
        int lobbyFillCount = LobbyBots.countIn(Lobby.instance());
        int lobbyFillRemoved = LobbyBots.setCount(Lobby.instance(), Lobby.MAIN, 0);
        int lobbyFillLeft = LobbyBots.countIn(Lobby.instance());
        System.out.println("[selftest] lobby bot fill: target=" + lobbyBotTarget + " added=" + lobbyFillAdded
                + " count=" + lobbyFillCount + " removed=" + lobbyFillRemoved + " left=" + lobbyFillLeft
                + " (expect added+2, count=2, removed-2, left=0)");
        Bot sbot = new Bot("Selftest");
        sbot.spawn(game.arena().instance(), game.teamSpawn(upTeam));
        System.out.println("[selftest] bot: name=" + sbot.name() + " uuid=" + sbot.uuid()
                + " inInstance=" + game.arena().instance().getPlayers().contains(sbot.entity())
                + " online=" + (net.minestom.server.MinecraftServer.getConnectionManager()
                        .getOnlinePlayerByUuid(sbot.uuid()) == sbot.entity())
                + " alive=" + !sbot.removed());
        sbot.remove();
        // bedwars bot play: bots queued into a real game get a BedwarsBrain, a kit, and actually play
        if (map != null) {
            Arena pba = new Arena(map, MinecraftServer.getInstanceManager().createInstanceContainer(),
                    java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            BedwarsGame pbg = new BedwarsGame(pba);
            java.util.List<Bot> filled = SelfTestModule.fill(pbg, 2);
            Bot pbot1 = filled.size() > 0 ? filled.get(0) : null;
            Bot pbot2 = filled.size() > 1 ? filled.get(1) : null;
            int pQueued = pbg.gamePlayerCount();
            String pStateWait = pbg.gameState();
            if (pbot1 != null) waitInstance(pbot1.entity(), pba.instance(), 1500);
            if (pbot2 != null) waitInstance(pbot2.entity(), pba.instance(), 1500);
            boolean pWaitNoTeam = pbot1 != null && pbg.teamOf(pbot1.uuid()) == null;
            pbg.forceStart();
            String pt1 = pbot1 == null ? null : pbg.teamOf(pbot1.uuid());
            String pt2 = pbot2 == null ? null : pbg.teamOf(pbot2.uuid());
            net.minestom.server.coordinate.Pos ps1 = pbot1.entity().getPosition();
            net.minestom.server.coordinate.Pos ps2 = pbot2.entity().getPosition();
            int kitItems = 0;
            for (net.minestom.server.item.ItemStack st : pbot1.entity().getInventory().getItemStacks())
                if (!st.isAir()) kitItems++;
            boolean kit2 = false;
            for (net.minestom.server.item.ItemStack st : pbot2.entity().getInventory().getItemStacks())
                if (!st.isAir()) kit2 = true;
            for (int i = 0; i < 400; i++) {
                net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
                BotRegistry.tickAll();
                pbg.tick();
            }
            boolean b1Brain = pbot1.brain() instanceof net.h2020.minestom.ai.brain.BedwarsBrain;
            boolean b2Brain = pbot2.brain() instanceof net.h2020.minestom.ai.brain.BedwarsBrain;
            double pm1 = pbot1.entity().getPosition().distance(ps1);
            double pm2 = pbot2.entity().getPosition().distance(ps2);
            String task1 = b1Brain ? ((net.h2020.minestom.ai.brain.BedwarsBrain) pbot1.brain()).taskName() : "?";
            String task2 = b2Brain ? ((net.h2020.minestom.ai.brain.BedwarsBrain) pbot2.brain()).taskName() : "?";
            int placed = pbg.placedBlockCount();
            System.out.println("[selftest] bedwars bot play: queued=" + pQueued + " state=" + pStateWait + "->"
                    + pbg.gameState() + " teams=" + pt1 + "," + pt2
                    + " brains=" + b1Brain + "," + b2Brain
                    + " kit=" + kitItems + "," + kit2
                    + " moved=" + String.format(java.util.Locale.ROOT, "%.1f,%.1f", pm1, pm2)
                    + " tasks=" + task1 + "," + task2 + " placed=" + placed
                    + " (expect queued=2, brains true,true, kit>0, moved>0.5)");

            // controller/game wiring: a bot's melee goes through Polyp (health drops) and placement through the game
            Bot atk = new Bot("BotAtk");
            Bot vic = new Bot("BotVic");
            Bot placer = new Bot("BotPlace");
            atk.spawn(pba.instance(), pbg.teamSpawn("aqua"));
            vic.spawn(pba.instance(), pbg.teamSpawn("green"));
            placer.spawn(pba.instance(), pbg.teamSpawn("yellow"));
            pbg.join(atk.uuid());
            pbg.join(vic.uuid());
            pbg.join(placer.uuid());
            atk.entity().setHealth(20f);
            vic.entity().setHealth(20f);
            net.minestom.server.coordinate.Pos arenaSpawn = pbg.teamSpawn("aqua");
            atk.entity().teleport(arenaSpawn);
            vic.entity().teleport(new net.minestom.server.coordinate.Pos(arenaSpawn.x() + 1.0, arenaSpawn.y(),
                    arenaSpawn.z(), arenaSpawn.yaw(), 0));
            atk.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_SWORD));
            atk.controller().aimAt(vic.player(), net.h2020.minestom.ai.api.bot.AimIntent.COMBAT);
            for (int i = 0; i < 12; i++) atk.controller().tickBody();
            boolean atkTarget = atk.controller().targetedEntity() != null;
            // real viewer with a packet-capturing connection: the bot's swing must reach it as a swing packet
            CaptureConnection swingCap = new CaptureConnection();
            net.minestom.server.entity.Player swingViewer = new net.minestom.server.entity.Player(swingCap,
                    new net.minestom.server.network.player.GameProfile(java.util.UUID.randomUUID(), "SwingViewer"));
            // keep the raw viewer in the arena instance (a first real spawn is routed to the lobby otherwise)
            MinecraftServerPlayers.trackBot(swingViewer);
            swingViewer.setInstance(pba.instance(), new net.minestom.server.coordinate.Pos(
                    arenaSpawn.x(), arenaSpawn.y(), arenaSpawn.z() + 5.0)).join();
            if (swingViewer.getInstance() != pba.instance())
                swingViewer.setInstance(pba.instance(), new net.minestom.server.coordinate.Pos(
                        arenaSpawn.x(), arenaSpawn.y(), arenaSpawn.z() + 5.0)).join();
            atk.entity().addViewer(swingViewer);
            swingCap.packets.clear();
            double hpBefore = vic.entity().getHealth();
            atk.controller().setLeftHeld(true, 6);
            for (int i = 0; i < 6; i++) atk.controller().tickBody();
            double hpAfter = vic.entity().getHealth();
            boolean polypHit = hpAfter < hpBefore - 0.1;
            boolean attackSwung = hasSwingPacket(swingCap, atk.entity().getEntityId(),
                    net.minestom.server.entity.PlayerHand.MAIN);
            swingCap.packets.clear();
            atk.controller().swing();
            boolean fakeSwung = hasSwingPacket(swingCap, atk.entity().getEntityId(),
                    net.minestom.server.entity.PlayerHand.MAIN);
            net.minestom.server.coordinate.Pos kbStart = vic.entity().getPosition();
            for (int i = 0; i < 4; i++) vic.controller().tickBody();
            boolean kbMoved = vic.entity().getPosition().distance(kbStart) > 0.05;
            // stand on a buildable spot outside the team spawn's no-build box and place a wool block
            net.minestom.server.coordinate.Pos placeAt = null;
            int px = 0, py = 0, pz = 0;
            net.minestom.server.coordinate.Pos yspawn = pbg.teamSpawn("yellow");
            outer:
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                int x = (int) Math.floor(yspawn.x()) + dx, z = (int) Math.floor(yspawn.z()) + dz;
                int y = (int) Math.floor(yspawn.y());
                if (!pba.instance().getBlock(x, y - 1, z).solid()) continue;
                if (!pba.instance().getBlock(x, y, z).air() || !pba.instance().getBlock(x, y + 1, z).air()) continue;
                if (pbg.placeDenial(placer.entity(), new net.minestom.server.coordinate.BlockVec(x, y, z),
                        net.minestom.server.instance.block.Block.WHITE_WOOL) != null) continue;
                px = x; py = y; pz = z;
                placeAt = new net.minestom.server.coordinate.Pos(x + 0.5, y, z + 0.5);
                break outer;
            }
            if (placeAt == null) placeAt = yspawn;
            placer.entity().teleport(placeAt);
            placer.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.WHITE_WOOL, 2));
            placer.controller().selectHotbar(0);
            placer.controller().aimAt(new net.h2020.minestom.ai.compat.Location(
                    net.h2020.minestom.ai.compat.World.of(pba.instance()), px + 0.5, py - 0.5, pz + 0.5),
                    net.h2020.minestom.ai.api.bot.AimIntent.PRECISE);
            for (int i = 0; i < 16; i++) placer.controller().tickBody();
            int placePlaced = pbg.placedBlockCount();
            placer.entity().addViewer(swingViewer);
            swingCap.packets.clear();
            placer.controller().rightClick();
            boolean placedOne = pbg.placedBlockCount() > placePlaced;
            boolean placeSwung = hasSwingPacket(swingCap, placer.entity().getEntityId(),
                    net.minestom.server.entity.PlayerHand.MAIN);
            // aim back at the new block and hold left: the game allows only player-placed blocks, so this checks both
            placer.controller().aimAt(new net.h2020.minestom.ai.compat.Location(
                    net.h2020.minestom.ai.compat.World.of(pba.instance()), px + 0.5, py + 0.5, pz + 0.5),
                    net.h2020.minestom.ai.api.bot.AimIntent.PRECISE);
            for (int i = 0; i < 10; i++) placer.controller().tickBody();
            swingCap.packets.clear();
            placer.controller().setLeftHeld(true, 0);
            for (int i = 0; i < 80 && !pba.instance().getBlock(px, py, pz).air(); i++)
                placer.controller().tickBody();
            placer.controller().setLeftHeld(false, 0);
            boolean brokeOne = pba.instance().getBlock(px, py, pz).air() && !pbg.isPlaced(px, py, pz);
            boolean breakSwung = hasSwingPacket(swingCap, placer.entity().getEntityId(),
                    net.minestom.server.entity.PlayerHand.MAIN);
            System.out.println("[selftest] bot action wiring: attackTarget=" + atkTarget + " hp="
                    + String.format(java.util.Locale.ROOT, "%.1f->%.1f", hpBefore, hpAfter)
                    + " polypHit=" + polypHit + " knockback=" + kbMoved + " placed=" + placedOne
                    + " woolLeft=" + placer.entity().getInventory().getItemStack(0).amount()
                    + " broke=" + brokeOne
                    + " (expect true, decrease, true, true, true, 1, true)");
            System.out.println("[selftest] bot swing broadcast: attack=" + attackSwung
                    + " swing=" + fakeSwung + " place=" + placeSwung + " break=" + breakSwung
                    + " (expect all true)");
            pbg.leave(atk.uuid());
            pbg.leave(vic.uuid());
            pbg.leave(placer.uuid());
            atk.remove(); vic.remove(); placer.remove();
            MinecraftServerPlayers.untrackBot(swingViewer);
            swingViewer.remove();

            // bots see and place the right blocks: the kit sword/compass must not read as stone blocks, shop wool
            // must stay team-coloured through the compat view and a placement, and Inv.BLOCK must prefer wool
            Bot blockBot = new Bot("BotBlocks");
            blockBot.spawn(pba.instance(), pbg.teamSpawn("yellow"));
            blockBot.entity().teleport(pbg.teamSpawn("yellow")).join();
            String blockTeam = pbg.join(blockBot.uuid());
            String blockTeamName = blockTeam == null ? "yellow" : blockTeam;
            BedwarsKits.apply(pbg, blockTeamName, blockBot.uuid(), blockBot.entity().getInventory());
            net.h2020.minestom.ai.compat.inventory.PlayerInventory bInv = blockBot.player().getInventory();
            net.h2020.minestom.ai.compat.Material kitSword = bInv.getItem(0).getType();
            net.h2020.minestom.ai.compat.Material kitCompass = bInv.getItem(8).getType();
            boolean kitNotBlocks = !net.h2020.minestom.ai.inv.Items.isBuildBlock(bInv.getItem(0))
                    && !net.h2020.minestom.ai.inv.Items.isBuildBlock(bInv.getItem(8));
            net.minestom.server.inventory.PlayerInventory rawInv = blockBot.entity().getInventory();
            rawInv.setItemStack(5, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.IRON_INGOT, 4));
            boolean boughtWool = Shop.purchase(pbg, blockBot.uuid(), rawInv, ShopItem.WOOL) == null;
            net.minestom.server.item.Material teamWool = TeamColors.wool(blockTeamName);
            int rawWoolCount = Shop.count(rawInv, teamWool);
            int woolSlot = -1;
            for (int i = 0; i < 36; i++) {
                net.minestom.server.item.ItemStack st = rawInv.getItemStack(i);
                if (st != null && st.material() == teamWool) { woolSlot = i; break; }
            }
            boolean compatWool = woolSlot >= 0
                    && bInv.getItem(woolSlot).getType() == net.h2020.minestom.ai.compat.Material.WOOL;
            boolean equipWool = woolSlot >= 0
                    && net.h2020.minestom.ai.inv.Inv.equip(blockBot.player(), blockBot.controller(),
                            net.h2020.minestom.ai.inv.Inv.BLOCK, 1)
                    && blockBot.controller().heldSlot() == woolSlot;
            int beforePlace = pbg.placedBlockCount();
            rawInv.setItemStack(0, net.minestom.server.item.ItemStack.of(teamWool, 2));
            blockBot.entity().setHeldItemSlot((byte) 0);
            blockBot.entity().teleport(new net.minestom.server.coordinate.Pos(px + 0.5, py, pz + 0.5)).join();
            blockBot.controller().selectHotbar(0);
            blockBot.controller().aimAt(new net.h2020.minestom.ai.compat.Location(
                    net.h2020.minestom.ai.compat.World.of(pba.instance()), px + 0.5, py - 0.5, pz + 0.5),
                    net.h2020.minestom.ai.api.bot.AimIntent.PRECISE);
            for (int i = 0; i < 16; i++) blockBot.controller().tickBody();
            blockBot.controller().rightClick();
            net.minestom.server.instance.block.Block placedRaw = pba.instance().getBlock(px, py, pz);
            boolean placedTeamWool = pbg.placedBlockCount() > beforePlace
                    && placedRaw.compare(net.minestom.server.instance.block.Block.fromKey(teamWool.key().value()))
                    && !placedRaw.compare(net.minestom.server.instance.block.Block.STONE);
            net.minestom.server.item.ItemStack handAfter = rawInv.getItemStack(0);
            boolean handKept = handAfter != null && handAfter.material() == teamWool && handAfter.amount() == 1;
            if (!pba.instance().getBlock(px, py, pz).air()) {
                pba.instance().setBlock(px, py, pz, net.minestom.server.instance.block.Block.AIR);
                pbg.onBlockBroken(blockBot.entity(), new net.minestom.server.coordinate.BlockVec(px, py, pz),
                        placedRaw);
            }
            System.out.println("[selftest] bedwars bot blocks: kitSword=" + kitSword + " kitCompass=" + kitCompass
                    + " kitNotBlocks=" + kitNotBlocks + " bought=" + boughtWool + " wool=" + rawWoolCount
                    + " compatWool=" + compatWool + " equipSlot="
                    + (equipWool ? woolSlot : blockBot.controller().heldSlot())
                    + " placed=" + placedRaw.name() + " teamWool=" + teamWool.key().value()
                    + " placedTeamWool=" + placedTeamWool + " handKept=" + handKept
                    + " (expect WOOD_SWORD, COMPASS, true, true, 16, true, " + woolSlot + ", "
                    + teamWool.key().value() + ", true, true)");
            pbg.leave(blockBot.uuid());
            blockBot.remove();

            // bot movement collision + knockback physics on a clean stone platform
            net.minestom.server.instance.InstanceContainer mvInst =
                    MinecraftServer.getInstanceManager().createInstanceContainer();
            for (int mx0 = -4; mx0 <= 4; mx0++)
                for (int mz0 = -4; mz0 <= 4; mz0++)
                    mvInst.setBlock(mx0, 99, mz0, net.minestom.server.instance.block.Block.STONE);
            for (int mz0 = -2; mz0 <= 2; mz0++) {
                mvInst.setBlock(2, 100, mz0, net.minestom.server.instance.block.Block.STONE);
                mvInst.setBlock(2, 101, mz0, net.minestom.server.instance.block.Block.STONE);
            }
            Bot wallBot = new Bot("WallBot");
            wallBot.spawn(mvInst, new net.minestom.server.coordinate.Pos(0.5, 100, 0.5, -90f, 0f));
            wallBot.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100, 0.5, -90f, 0f)).join();
            wallBot.controller().aimRotation(-90f, 0f, net.h2020.minestom.ai.api.bot.AimIntent.NAVIGATE);
            wallBot.controller().setMovement(1, 0);
            for (int i = 0; i < 30; i++) wallBot.controller().tickBody();
            double wallX = wallBot.entity().getPosition().x();
            boolean wallBlocked = wallX <= 1.7 + 1e-3 && wallX > 1.4
                    && Math.abs(wallBot.entity().getPosition().y() - 100.0) < 1e-3;
            wallBot.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100.0, 0.5, -90f, 0f));
            wallBot.entity().setVelocity(new net.minestom.server.coordinate.Vec(100.0, 0, 0)); // 5 b/t burst
            for (int i = 0; i < 4; i++) wallBot.controller().tickBody();
            double burstX = wallBot.entity().getPosition().x();
            boolean wallNoTunnel = burstX <= 1.7 + 1e-3 && burstX > 1.4;
            wallBot.remove();
            // A* on the same world routes around the solid wall, never through its cells
            net.h2020.minestom.ai.nav.PathRequest wreq = new net.h2020.minestom.ai.nav.PathRequest(
                    net.h2020.minestom.ai.compat.World.of(mvInst), 0, 100, 0, 3.5, 100, 0.5);
            wreq.maxBridgeBlocks = 0; wreq.maxParkourGap = 0; wreq.breakBlocks = false; wreq.maxFall = 0;
            net.h2020.minestom.ai.nav.PathFinder wpf = new net.h2020.minestom.ai.nav.PathFinder(wreq);
            long pathDeadline = System.nanoTime() + 2_000_000_000L;
            while (wpf.status() == net.h2020.minestom.ai.nav.PathFinder.Status.RUNNING
                    && System.nanoTime() < pathDeadline) wpf.step(pathDeadline);
            net.h2020.minestom.ai.nav.Path wpath = wpf.result();
            boolean pathFound = wpath != null && !wpath.points.isEmpty() && !wpath.partial;
            boolean pathClear = pathFound;
            if (pathFound) for (net.h2020.minestom.ai.nav.PathPoint pp : wpath.points) {
                if (pp.bx == 2 && pp.bz >= -2 && pp.bz <= 2 && (pp.by == 100 || pp.by == 101)) pathClear = false;
            }
            System.out.println("[selftest] bot path wall: found=" + pathFound + " clear=" + pathClear
                    + " points=" + (wpath == null ? 0 : wpath.points.size()) + " (expect found=true, clear=true)");
            // one-block step: no auto-climb while walking, clears only with a jump (0.42 b/t vanilla arc)
            for (int mz0 = -2; mz0 <= 2; mz0++) {
                mvInst.setBlock(2, 100, mz0, net.minestom.server.instance.block.Block.AIR);
                mvInst.setBlock(2, 101, mz0, net.minestom.server.instance.block.Block.AIR);
            }
            mvInst.setBlock(2, 100, 0, net.minestom.server.instance.block.Block.STONE);
            Bot stepBot = new Bot("StepBot");
            stepBot.spawn(mvInst, new net.minestom.server.coordinate.Pos(0.5, 100, 0.5, -90f, 0f));
            stepBot.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100, 0.5, -90f, 0f)).join();
            stepBot.controller().aimRotation(-90f, 0f, net.h2020.minestom.ai.api.bot.AimIntent.NAVIGATE);
            stepBot.controller().setMovement(1, 0);
            for (int i = 0; i < 20; i++) stepBot.controller().tickBody();
            net.minestom.server.coordinate.Pos stepBlockedPos = stepBot.entity().getPosition();
            boolean stepBlocked = stepBlockedPos.x() <= 1.7 + 1e-3 && stepBlockedPos.x() > 1.4
                    && Math.abs(stepBlockedPos.y() - 100.0) < 1e-3;
            stepBot.controller().setJumping(true);
            boolean stepJumped = false;
            for (int i = 0; i < 60; i++) {
                stepBot.controller().tickBody();
                net.minestom.server.coordinate.Pos sPos = stepBot.entity().getPosition();
                if (sPos.y() >= 100.95 && stepBot.controller().onGround()) { stepJumped = true; break; }
            }
            stepBot.controller().setJumping(false);
            stepBot.controller().setMovement(0, 0);
            stepBot.remove();
            // Polyp knockback on bots: both bots are real Minestom Players with FakeConnections, so Polyp's
            // AttackSystem + KnockbackSystem treat the victim as any player and apply its normal velocity.
            Bot kbAtk = new Bot("KbAtk");
            Bot kbVic = new Bot("KbVic");
            kbAtk.spawn(mvInst, new net.minestom.server.coordinate.Pos(0.5, 100, -2.5, -90f, 0f));
            kbVic.spawn(mvInst, new net.minestom.server.coordinate.Pos(2.5, 100, -2.5, 0f, 0f));
            kbAtk.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100, -2.5, -90f, 0f)).join();
            kbVic.entity().teleport(new net.minestom.server.coordinate.Pos(2.5, 100, -2.5, 0f, 0f)).join();
            kbAtk.entity().setHealth(20f);
            kbVic.entity().setHealth(20f);
            kbAtk.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_SWORD));
            kbAtk.controller().aimAt(kbVic.player(), net.h2020.minestom.ai.api.bot.AimIntent.COMBAT);
            for (int i = 0; i < 12; i++) kbAtk.controller().tickBody();
            boolean kbTarget = kbAtk.controller().targetedEntity() != null;
            double kbHp0 = kbVic.entity().getHealth();
            net.minestom.server.coordinate.Pos kbPolypStart = kbVic.entity().getPosition();
            kbAtk.controller().leftClick();
            double kbHp1 = kbVic.entity().getHealth();
            net.minestom.server.coordinate.Vec kbApplied = kbVic.entity().getVelocity(); // b/s, set by Polyp
            boolean kbFlag = kbVic.controller().tookKnockback();
            double tps = net.minestom.server.property.ServerProperties.SERVER_TICKS_PER_SECOND.get();
            double expectVx = kbApplied.x() / tps;
            kbVic.controller().tickBody();
            double kbFirstDx = kbVic.entity().getPosition().x() - kbPolypStart.x();
            for (int i = 0; i < 9; i++) kbVic.controller().tickBody();
            double kbTotal = kbVic.entity().getPosition().x() - kbPolypStart.x();
            // Grounded victim: a 1.8 client uses ground friction (0.6*0.91) on the hit tick, then air drag.
            double expectKb = 0, termKb = expectVx;
            for (int i = 0; i < 10; i++) { expectKb += termKb; termKb *= (i == 0 ? 0.6 * 0.91 : 0.91); }
            boolean kbHit = kbHp1 < kbHp0 - 0.1;
            boolean kbOk = kbTarget && kbHit && kbFlag
                    && Math.abs(kbApplied.x() - 0.4 * tps) < 1e-3
                    && Math.abs(kbApplied.z()) < 1e-3
                    && kbApplied.y() > 0.3 * tps && kbApplied.y() <= 0.4 * tps + 1e-3
                    && Math.abs(kbFirstDx - expectVx) < 1e-3
                    && Math.abs(kbTotal - expectKb) < 0.02;
            kbAtk.remove(); kbVic.remove();
            System.out.println("[selftest] bot collision: wallX=" + String.format(java.util.Locale.ROOT, "%.3f", wallX)
                    + " blocked=" + wallBlocked + " burstX=" + String.format(java.util.Locale.ROOT, "%.3f", burstX)
                    + " noTunnel=" + wallNoTunnel
                    + " stepBlocked=" + stepBlocked + " jumped1Block=" + stepJumped
                    + " (expect blocked,noTunnel,stepBlocked=true, jumped1Block=true)");
            System.out.println("[selftest] bot knockback: polypHit=" + kbHit + " knockback=" + kbFlag
                    + " applied=" + String.format(java.util.Locale.ROOT, "%.3f,%.3f,%.3f",
                        kbApplied.x(), kbApplied.y(), kbApplied.z())
                    + " b/s (" + String.format(java.util.Locale.ROOT, "%.3f,%.3f",
                        kbApplied.x() / tps, kbApplied.y() / tps) + " b/t)"
                    + " dx1=" + String.format(java.util.Locale.ROOT, "%.3f", kbFirstDx)
                    + " total=" + String.format(java.util.Locale.ROOT, "%.3f", kbTotal)
                    + " expected=" + String.format(java.util.Locale.ROOT, "%.3f", expectKb)
                    + " ok=" + kbOk + " (expect polypHit=true knockback=true, x=0.400 b/t, x="
                    + String.format(java.util.Locale.ROOT, "%.3f", 0.4 * tps) + " b/s, ok=true)");

            Runnable ticksAgain = SelfTestModule.holdTicks();
            // Horizontal knockback against the real 1.8 client law: a grounded victim's first tick still uses
            // ground friction (0.6*0.91), then air drag; an airborne victim uses 0.91 from the first tick. The
            // user-visible symptom was bots sliding too far (2.714 vs 1.788 blocks over the first 10 ticks, and
            // 6.106 vs 4.024 on a sprint hit). Measure ground, sprint and airborne single hits as total travel.
            double groundDrag = 0.6 * 0.91;
            double expectGround = 0, termG = 0.4;
            for (int i = 0; i < 10; i++) { expectGround += termG; termG *= (i == 0 ? groundDrag : 0.91); }
            double expectSprint = expectGround * (0.9 / 0.4);
            double expectAirKb = 0, termA = 0.4;
            for (int i = 0; i < 10; i++) { expectAirKb += termA; termA *= 0.91; }
            Bot sprAtk = new Bot("KbSprAtk");
            Bot sprVic = new Bot("KbSprVic");
            sprAtk.spawn(mvInst, new net.minestom.server.coordinate.Pos(0.5, 100, 1.5, -90f, 0f));
            sprVic.spawn(mvInst, new net.minestom.server.coordinate.Pos(2.5, 100, 1.5, 0f, 0f));
            sprAtk.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100, 1.5, -90f, 0f)).join();
            sprVic.entity().teleport(new net.minestom.server.coordinate.Pos(2.5, 100, 1.5, 0f, 0f)).join();
            sprAtk.entity().setHealth(20f); sprVic.entity().setHealth(20f);
            sprAtk.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_SWORD));
            sprAtk.controller().aimAt(sprVic.player(), net.h2020.minestom.ai.api.bot.AimIntent.COMBAT);
            sprAtk.controller().setSprinting(true);
            for (int i = 0; i < 12; i++) sprAtk.controller().tickBody();
            boolean sprTarget = sprAtk.controller().targetedEntity() != null;
            boolean sprFlag = sprAtk.entity().isSprinting();
            double sprHp0 = sprVic.entity().getHealth();
            double sprX0 = sprVic.entity().getPosition().x();
            sprAtk.controller().leftClick();
            double sprHp1 = sprVic.entity().getHealth();
            net.minestom.server.coordinate.Vec sprApplied = sprVic.entity().getVelocity();
            boolean sprReset = !sprAtk.entity().isSprinting();
            for (int i = 0; i < 10; i++) sprVic.controller().tickBody();
            double sprTotal = sprVic.entity().getPosition().x() - sprX0;
            boolean sprOk = sprTarget && sprHp1 < sprHp0 - 0.1 && sprFlag && sprReset
                    && Math.abs(sprApplied.x() - 0.9 * tps) < 1e-3
                    && Math.abs(sprApplied.z()) < 1e-3
                    && Math.abs(sprTotal - expectSprint) < 0.02;
            sprAtk.remove(); sprVic.remove();
            Bot airAtk = new Bot("KbAirAtk");
            Bot airVic = new Bot("KbAirVic");
            airAtk.spawn(mvInst, new net.minestom.server.coordinate.Pos(0.5, 100, 1.5, -90f, 0f));
            airVic.spawn(mvInst, new net.minestom.server.coordinate.Pos(2.5, 101.0, 1.5, 0f, 0f));
            airAtk.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100, 1.5, -90f, 0f)).join();
            airVic.entity().teleport(new net.minestom.server.coordinate.Pos(2.5, 101.0, 1.5, 0f, 0f)).join();
            airAtk.entity().setHealth(20f); airVic.entity().setHealth(20f);
            airAtk.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_SWORD));
            airVic.controller().tickBody(); // starts at y=101 over a y=100 floor: airborne
            boolean airAirborne = !airVic.controller().onGround();
            airAtk.controller().aimAt(airVic.player(), net.h2020.minestom.ai.api.bot.AimIntent.COMBAT);
            for (int i = 0; i < 12; i++) airAtk.controller().tickBody();
            boolean airTarget = airAtk.controller().targetedEntity() != null;
            double airHp0 = airVic.entity().getHealth();
            double airVicX0 = airVic.entity().getPosition().x();
            airAtk.controller().leftClick();
            double airHp1 = airVic.entity().getHealth();
            net.minestom.server.coordinate.Vec airApplied = airVic.entity().getVelocity();
            for (int i = 0; i < 10; i++) airVic.controller().tickBody();
            double airTotal = airVic.entity().getPosition().x() - airVicX0;
            boolean airOk = airAirborne && airTarget && airHp1 < airHp0 - 0.1
                    && Math.abs(airApplied.x() - 0.4 * tps) < 1e-3
                    && Math.abs(airApplied.z()) < 1e-3
                    && Math.abs(airTotal - expectAirKb) < 0.02;
            airAtk.remove(); airVic.remove();
            boolean horizontalOk = sprOk && airOk && Math.abs(kbTotal - expectGround) < 0.02;
            System.out.println("[selftest] bot horizontal knockback: ground="
                    + String.format(java.util.Locale.ROOT, "%.3f", kbTotal)
                    + " sprint=" + String.format(java.util.Locale.ROOT, "%.3f", sprTotal)
                    + " airborne=" + String.format(java.util.Locale.ROOT, "%.3f", airTotal)
                    + " expected=" + String.format(java.util.Locale.ROOT, "%.3f,%.3f,%.3f",
                        expectGround, expectSprint, expectAirKb)
                    + " sprintX=" + String.format(java.util.Locale.ROOT, "%.3f", sprApplied.x() / tps)
                    + " b/t airX=" + String.format(java.util.Locale.ROOT, "%.3f", airApplied.x() / tps)
                    + " b/t ok=" + horizontalOk
                    + " (expect ground=1.788, sprint=4.024, airborne=2.714, ok=true)");

            // Vertical knockback against the vanilla 1.8 client law: the impulse moves the body up by vy, then
            // gravity (vy - 0.08)*0.98 runs at the end of each tick and |vy| < 0.005 zeroes, with ground/ceiling
            // collision clamping the sweep and jump input unable to override the impulse. Polyp's melee config
            // adds 0.4 vertical to half the victim's tracked motY; a grounded 1.8 victim's tracked motY is the
            // -0.0784 gravity step, so the wire value is 0.4 - 0.0392 = 0.3608 -> snapped 0.36075 b/t (7.215 b/s).
            // Measure tick-by-tick dy, peak and airtime for a grounded victim (also holding jump), an airborne
            // victim, a low-ceiling victim, a sprint hit, and the 0.42 jump apex.
            String vGError, vJError, vAError, vCError, vSError;
            double vGPeak, vGApplied, vJPeak, vJApplied, vAPeak, vAApplied, vCPeak, vCApplied, vSPeak, vSApplied;
            double vJpPeak;
            int vGTicks, vJTicks, vATicks, vCTicks, vSTicks, vJpTicks;
            boolean vGLanded, vJLanded, vALanded, vCLanded, vSLanded, vJpLanded;
            String vGArc, vJArc, vAArc, vCArc, vSArc, vJpArc, vJpError;
            {
                Bot[] p = spawnTestPair(mvInst, "VBotGAtk", "VBotGVic",
                        new net.minestom.server.coordinate.Pos(0.5, 100, 3.5, 180f, 0f),
                        new net.minestom.server.coordinate.Pos(0.5, 100, 2.5, 0f, 0f));
                Bot vAtk = p[0], vVic = p[1];
                vVic.controller().tickBody(); // settle onGround=true on the floor
                double vY0 = vVic.entity().getPosition().y();
                net.minestom.server.coordinate.Vec vAp = polypHit(vAtk, vVic, false);
                vGApplied = vAp == null ? Double.NaN : vAp.y() / tps;
                double[] m = measureVerticalArc(vVic, vY0, 40);
                double[] e = expectedVerticalArc(vY0, vGApplied, 100.0, Double.NaN, 40);
                vGError = arcError(m, e, 1e-6);
                vGPeak = m[1]; vGTicks = (int) m[0]; vGLanded = m[2] > 0.5;
                vGArc = fmtArc(m);
                boolean ok = vAp != null && Math.abs(vGApplied - 0.36075) < 1e-6 && vErrorEmpty(vGError);
                vAtk.remove(); vVic.remove();
                System.out.println("[selftest] bot vertical knockback: appliedY="
                        + String.format(java.util.Locale.ROOT, "%.6f", vGApplied)
                        + " b/t peak=" + String.format(java.util.Locale.ROOT, "%.6f", vGPeak)
                        + " ticks=" + vGTicks + " landed=" + vGLanded
                        + " arc=" + vGArc + " expectedPeak="
                        + String.format(java.util.Locale.ROOT, "%.6f", e[1]) + " ticks=" + (int) e[0]
                        + " err='" + vGError + "' ok=" + ok
                        + " (expect Polyp 1.8 vertical=0.360750, peak=0.964552, ticks=10, ok=true)");
            }
            {
                Bot[] p = spawnTestPair(mvInst, "VBotJAtk", "VBotJVic",
                        new net.minestom.server.coordinate.Pos(0.5, 100, 3.5, 180f, 0f),
                        new net.minestom.server.coordinate.Pos(0.5, 100, 2.5, 0f, 0f));
                Bot vAtk = p[0], vVic = p[1];
                vVic.controller().tickBody();
                vVic.controller().setJumping(true); // holding jump through the hit must not override the impulse
                double vY0 = vVic.entity().getPosition().y();
                net.minestom.server.coordinate.Vec vAp = polypHit(vAtk, vVic, false);
                vJApplied = vAp == null ? Double.NaN : vAp.y() / tps;
                double[] m = measureVerticalArc(vVic, vY0, 40);
                vVic.controller().setJumping(false);
                double[] e = expectedVerticalArc(vY0, vJApplied, 100.0, Double.NaN, 40);
                vJError = arcError(m, e, 1e-6);
                vJPeak = m[1]; vJTicks = (int) m[0]; vJLanded = m[2] > 0.5;
                vJArc = fmtArc(m);
                boolean ok = vAp != null && Math.abs(vJApplied - 0.36075) < 1e-6 && vErrorEmpty(vJError);
                vAtk.remove(); vVic.remove();
                System.out.println("[selftest] bot vertical knockback jump-held: appliedY="
                        + String.format(java.util.Locale.ROOT, "%.6f", vJApplied)
                        + " b/t peak=" + String.format(java.util.Locale.ROOT, "%.6f", vJPeak)
                        + " ticks=" + vJTicks + " landed=" + vJLanded
                        + " arc=" + vJArc + " expectedPeak="
                        + String.format(java.util.Locale.ROOT, "%.6f", e[1]) + " ticks=" + (int) e[0]
                        + " err='" + vJError + "' ok=" + ok
                        + " (expect same 0.360750 Polyp arc, not 0.42 jump, ok=true)");
            }
            {
                Bot[] p = spawnTestPair(mvInst, "VBotAAtk", "VBotAVic",
                        new net.minestom.server.coordinate.Pos(0.5, 100, 3.5, 180f, 0f),
                        new net.minestom.server.coordinate.Pos(0.5, 101.0, 2.5, 0f, 0f));
                Bot vAtk = p[0], vVic = p[1];
                vVic.controller().tickBody(); // y=101 over a y=100 floor: airborne, falling at -0.0784 b/t
                boolean air = !vVic.controller().onGround();
                double preVy = vVic.entity().getVelocity().y() / tps;
                double vY0 = vVic.entity().getPosition().y();
                net.minestom.server.coordinate.Vec vAp = polypHit(vAtk, vVic, false);
                vAApplied = vAp == null ? Double.NaN : vAp.y() / tps;
                double[] m = measureVerticalArc(vVic, vY0, 60);
                double[] e = expectedVerticalArc(vY0, vAApplied, 100.0, Double.NaN, 60);
                vAError = arcError(m, e, 1e-6);
                vAPeak = m[1]; vATicks = (int) m[0]; vALanded = m[2] > 0.5;
                vAArc = fmtArc(m);
                boolean ok = air && vAp != null && Math.abs(vAApplied - 0.36075) < 1e-6 && vErrorEmpty(vAError);
                vAtk.remove(); vVic.remove();
                System.out.println("[selftest] bot vertical knockback airborne: preVy="
                        + String.format(java.util.Locale.ROOT, "%.6f", preVy)
                        + " b/t appliedY=" + String.format(java.util.Locale.ROOT, "%.6f", vAApplied)
                        + " b/t peak=" + String.format(java.util.Locale.ROOT, "%.6f", vAPeak)
                        + " ticks=" + vATicks + " landed=" + vALanded + " arc=" + vAArc
                        + " expectedPeak=" + String.format(java.util.Locale.ROOT, "%.6f", e[1])
                        + " ticks=" + (int) e[0] + " err='" + vAError + "' ok=" + ok
                        + " (expect airborne arc matches Polyp 0.360750, peak=0.964552 above start, ticks=13, ok=true)");
            }
            {
                for (int ccz = 1; ccz <= 4; ccz++)
                    mvInst.setBlock(-3, 102, ccz, net.minestom.server.instance.block.Block.STONE);
                Bot[] p = spawnTestPair(mvInst, "VBotCAtk", "VBotCVic",
                        new net.minestom.server.coordinate.Pos(-2.5, 100, 4.5, 180f, 0f),
                        new net.minestom.server.coordinate.Pos(-2.5, 100, 3.5, 0f, 0f));
                Bot vAtk = p[0], vVic = p[1];
                vVic.controller().tickBody();
                double vY0 = vVic.entity().getPosition().y();
                net.minestom.server.coordinate.Vec vAp = polypHit(vAtk, vVic, false);
                vCApplied = vAp == null ? Double.NaN : vAp.y() / tps;
                double[] m = measureVerticalArc(vVic, vY0, 40);
                double ceilFoot = 102.0 - 1.8; // ceiling block at y=102, body height 1.8
                double[] e = expectedVerticalArc(vY0, vCApplied, 100.0, ceilFoot, 40);
                vCError = arcError(m, e, 1e-6);
                vCPeak = m[1]; vCTicks = (int) m[0]; vCLanded = m[2] > 0.5;
                vCArc = fmtArc(m);
                boolean ok = vAp != null && Math.abs(vCApplied - 0.36075) < 1e-6 && vErrorEmpty(vCError)
                        && Math.abs(vCPeak - 0.2) < 1e-6;
                vAtk.remove(); vVic.remove();
                for (int ccz = 1; ccz <= 4; ccz++)
                    mvInst.setBlock(-3, 102, ccz, net.minestom.server.instance.block.Block.AIR);
                System.out.println("[selftest] bot vertical knockback ceiling: appliedY="
                        + String.format(java.util.Locale.ROOT, "%.6f", vCApplied)
                        + " b/t peak=" + String.format(java.util.Locale.ROOT, "%.6f", vCPeak)
                        + " ticks=" + vCTicks + " landed=" + vCLanded + " arc=" + vCArc
                        + " expectedPeak=" + String.format(java.util.Locale.ROOT, "%.6f", e[1])
                        + " ticks=" + (int) e[0] + " err='" + vCError + "' ok=" + ok
                        + " (expect ceiling clamp peak=0.200000, ticks=3, ok=true)");
            }
            {
                Bot[] p = spawnTestPair(mvInst, "VBotSAtk", "VBotSVic",
                        new net.minestom.server.coordinate.Pos(0.5, 100, 3.5, 180f, 0f),
                        new net.minestom.server.coordinate.Pos(0.5, 100, 2.5, 0f, 0f));
                Bot vAtk = p[0], vVic = p[1];
                vVic.controller().tickBody();
                double vY0 = vVic.entity().getPosition().y();
                net.minestom.server.coordinate.Vec vAp = polypHit(vAtk, vVic, true);
                vSApplied = vAp == null ? Double.NaN : vAp.y() / tps;
                double[] m = measureVerticalArc(vVic, vY0, 60);
                double[] e = expectedVerticalArc(vY0, vSApplied, 100.0, Double.NaN, 60);
                vSError = arcError(m, e, 1e-6);
                vSPeak = m[1]; vSTicks = (int) m[0]; vSLanded = m[2] > 0.5;
                vSArc = fmtArc(m);
                boolean ok = vAp != null && Math.abs(vSApplied - 0.43075) < 1e-6 && vErrorEmpty(vSError);
                vAtk.remove(); vVic.remove();
                System.out.println("[selftest] bot vertical knockback sprint: appliedY="
                        + String.format(java.util.Locale.ROOT, "%.6f", vSApplied)
                        + " b/t peak=" + String.format(java.util.Locale.ROOT, "%.6f", vSPeak)
                        + " ticks=" + vSTicks + " landed=" + vSLanded + " arc=" + vSArc
                        + " expectedPeak=" + String.format(java.util.Locale.ROOT, "%.6f", e[1])
                        + " ticks=" + (int) e[0] + " err='" + vSError + "' ok=" + ok
                        + " (expect Hypixel sprint 0.360750+0.07=0.430750, peak=1.313563, ticks=12, ok=true)");
            }
            {
                Bot jumpBot = new Bot("VBotJump");
                net.minestom.server.coordinate.Pos jp =
                        new net.minestom.server.coordinate.Pos(0.5, 100, -3.5, 0f, 0f);
                jumpBot.spawn(mvInst, jp);
                jumpBot.entity().teleport(jp).join();
                jumpBot.controller().tickBody(); // settle onGround=true
                double jY0 = jumpBot.entity().getPosition().y();
                jumpBot.controller().setJumping(true);
                double[] m = measureVerticalArc(jumpBot, jY0, 40);
                jumpBot.controller().setJumping(false);
                jumpBot.remove();
                double[] e = expectedVerticalArc(jY0, 0.42, 100.0, Double.NaN, 40);
                vJpError = arcError(m, e, 1e-6);
                vJpPeak = m[1]; vJpTicks = (int) m[0]; vJpLanded = m[2] > 0.5;
                vJpArc = fmtArc(m);
                boolean ok = vErrorEmpty(vJpError) && vJpLanded;
                System.out.println("[selftest] bot vertical jump apex: peak="
                        + String.format(java.util.Locale.ROOT, "%.6f", vJpPeak)
                        + " ticks=" + vJpTicks + " landed=" + vJpLanded + " arc=" + vJpArc
                        + " expectedPeak=" + String.format(java.util.Locale.ROOT, "%.6f", e[1])
                        + " ticks=" + (int) e[0] + " err='" + vJpError + "' ok=" + ok
                        + " (expect 1.8 0.005 threshold peak=1.249187, ticks=12, ok=true)");
            }
            boolean verticalKbOk = vErrorEmpty(vGError) && vErrorEmpty(vJError)
                    && vErrorEmpty(vAError) && vErrorEmpty(vCError) && vErrorEmpty(vSError)
                    && vErrorEmpty(vJpError)
                    && Math.abs(vGApplied - 0.36075) < 1e-6 && Math.abs(vJApplied - 0.36075) < 1e-6
                    && Math.abs(vAApplied - 0.36075) < 1e-6 && Math.abs(vCApplied - 0.36075) < 1e-6
                    && Math.abs(vSApplied - 0.43075) < 1e-6
                    && vGLanded && vJLanded && vALanded && vCLanded && vSLanded && vJpLanded
                    && Math.abs(vCPeak - 0.2) < 1e-6;
            System.out.println("[selftest] bot vertical knockback all: grounded=" + vGPeak
                    + " jumpHeld=" + vJPeak + " airborne=" + vAPeak + " ceiling=" + vCPeak
                    + " sprint=" + vSPeak + " jumpApex=" + vJpPeak
                    + " ok=" + verticalKbOk + " (expect ok=true)");

            ticksAgain.run();
            // Large knockback physics on a clean 51x51 stone platform: the entity tick must not decay the
            // controller's velocity (BotPlayer owns movement), open-air travel matches vanilla 0.91 drag, the
            // bot's own airborne input cannot cancel the knockback arc, and an embedded body can still escape.
            net.minestom.server.instance.InstanceContainer kbInst =
                    MinecraftServer.getInstanceManager().createInstanceContainer();
            for (int kx = -25; kx <= 25; kx++)
                for (int kz = -25; kz <= 25; kz++)
                    kbInst.setBlock(kx, 99, kz, net.minestom.server.instance.block.Block.STONE);
            Bot bigBot = new Bot("BigKbBot");
            bigBot.spawn(kbInst, new net.minestom.server.coordinate.Pos(0.5, 110.0, 0.5, 0f, 0f));
            bigBot.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 110.0, 0.5, 0f, 0f)).join();
            bigBot.controller().tickBody();
            double bigX0 = bigBot.entity().getPosition().x();
            bigBot.entity().setVelocity(new net.minestom.server.coordinate.Vec(40.0, 8.0, 0)); // 2 b/t
            bigBot.entity().tick(0);
            net.minestom.server.coordinate.Vec bigAfterTick = bigBot.entity().getVelocity();
            double expectBig = 0, termBig = 2.0;
            for (int i = 0; i < 8; i++) { expectBig += termBig; termBig *= 0.91; }
            for (int i = 0; i < 8; i++) {
                bigBot.controller().tickBody();
                bigBot.entity().tick(0);
            }
            double bigDx = bigBot.entity().getPosition().x() - bigX0;
            boolean bigOk = Math.abs(bigAfterTick.x() - 40.0) < 1e-6
                    && Math.abs(bigDx - expectBig) < 0.01;
            bigBot.remove();
            System.out.println("[selftest] bot big knockback: tickVel="
                    + String.format(java.util.Locale.ROOT, "%.3f", bigAfterTick.x())
                    + " dx8=" + String.format(java.util.Locale.ROOT, "%.3f", bigDx)
                    + " expected=" + String.format(java.util.Locale.ROOT, "%.3f", expectBig)
                    + " ok=" + bigOk + " (expect tickVel=40.000, ok=true)");

            // Airborne input after an impulse must not cancel the knockback: forward held directly against the
            // velocity at 0.4/0.6 b/t knockback must still travel essentially the whole arc.
            Bot airKb = new Bot("AirKbBot");
            Bot airKbFree = new Bot("AirKbFree");
            airKb.spawn(kbInst, new net.minestom.server.coordinate.Pos(0.5, 110.0, 0.5, -90f, 0f)); // forward +x
            airKbFree.spawn(kbInst, new net.minestom.server.coordinate.Pos(0.5, 110.0, 3.5, -90f, 0f));
            airKb.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 110.0, 0.5, -90f, 0f)).join();
            airKbFree.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 110.0, 3.5, -90f, 0f)).join();
            airKb.controller().tickBody();
            airKbFree.controller().tickBody();
            airKb.controller().setMovement(1, 0);      // hold W: input pushes +x, against the -x impulse
            airKbFree.controller().setMovement(0, 0);
            double airX0 = airKb.entity().getPosition().x(), airFreeX0 = airKbFree.entity().getPosition().x();
            airKb.entity().setVelocity(new net.minestom.server.coordinate.Vec(-12.0, 8.0, 0));
            airKbFree.entity().setVelocity(new net.minestom.server.coordinate.Vec(-12.0, 8.0, 0));
            double expectAir = 0, expectAirOpposed = 0, termAir = 0.6, termAirOpposed = 0.6;
            for (int i = 0; i < 10; i++) {
                expectAir += termAir; termAir *= 0.91;
                expectAirOpposed += termAirOpposed - 0.02;
                termAirOpposed = (termAirOpposed - 0.02) * 0.91;
            }
            for (int i = 0; i < 10; i++) {
                airKb.controller().tickBody();
                airKb.entity().tick(0);
                airKbFree.controller().tickBody();
                airKbFree.entity().tick(0);
            }
            double airDx = airKb.entity().getPosition().x() - airX0;
            double airFreeDx = airKbFree.entity().getPosition().x() - airFreeX0;
            boolean airKbOk = Math.abs(-airFreeDx - expectAir) < 0.02
                    && Math.abs(-airDx - expectAirOpposed) < 0.05
                    && airDx < -3.0;
            airKb.remove(); airKbFree.remove();
            System.out.println("[selftest] bot knockback air input: opposed="
                    + String.format(java.util.Locale.ROOT, "%.3f", -airDx)
                    + " free=" + String.format(java.util.Locale.ROOT, "%.3f", -airFreeDx)
                    + " expected=" + String.format(java.util.Locale.ROOT, "%.3f", expectAirOpposed)
                    + " ok=" + airKbOk + " (expect opposed near 3.3, ok=true)");

            // A body embedded in a block (e.g. a block placed into it, or a short fall into the floor) must be
            // able to move/jump out instead of being clamped to zero in both directions for good.
            Bot embedFloor = new Bot("EmbedFloor");
            embedFloor.spawn(kbInst, new net.minestom.server.coordinate.Pos(0.5, 99.999, 9.5, -90f, 0f));
            embedFloor.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 99.999, 9.5, -90f, 0f)).join();
            embedFloor.controller().tickBody();
            embedFloor.controller().setJumping(true);
            double embMaxY = embedFloor.entity().getPosition().y();
            for (int i = 0; i < 40; i++) {
                embedFloor.controller().tickBody();
                embMaxY = Math.max(embMaxY, embedFloor.entity().getPosition().y());
                if (embedFloor.controller().onGround() && i > 2) break;
            }
            embedFloor.controller().setJumping(false);
            double embLandY = embedFloor.entity().getPosition().y();
            double embX0 = embedFloor.entity().getPosition().x();
            embedFloor.controller().setMovement(1, 0);
            for (int i = 0; i < 5; i++) embedFloor.controller().tickBody();
            double embDx = embedFloor.entity().getPosition().x() - embX0;
            embedFloor.controller().setMovement(0, 0);
            boolean embOk = embMaxY > 100.4 && Math.abs(embLandY - 100.0) < 1e-6 && embDx > 0.5;
            embedFloor.remove();
            Bot embedBlock = new Bot("EmbedBlock");
            embedBlock.spawn(kbInst, new net.minestom.server.coordinate.Pos(0.5, 100.0, 13.5, -90f, 0f));
            embedBlock.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 100.0, 13.5, -90f, 0f)).join();
            embedBlock.controller().tickBody();
            kbInst.setBlock(0, 100, 13, net.minestom.server.instance.block.Block.STONE);
            double embBX0 = embedBlock.entity().getPosition().x();
            embedBlock.controller().setMovement(1, 0);
            for (int i = 0; i < 10; i++) embedBlock.controller().tickBody();
            double embBDx = embedBlock.entity().getPosition().x() - embBX0;
            boolean embBok = embBDx > 0.5;
            embedBlock.remove();
            System.out.println("[selftest] bot embedded escape: floorMoved="
                    + String.format(java.util.Locale.ROOT, "%.3f", embDx)
                    + " floorMaxY=" + String.format(java.util.Locale.ROOT, "%.2f", embMaxY)
                    + " blockMoved=" + String.format(java.util.Locale.ROOT, "%.3f", embBDx)
                    + " ok=" + (embOk && embBok) + " (expect floorMaxY>100.4, blockMoved>0.5, ok=true)");

            // bot bridging parity: every technique crosses a real 6-block gap, places all 6 blocks, never falls
            final net.h2020.minestom.LatticeGame ruleStub = new net.h2020.minestom.LatticeGame() {
                @Override public String report() { return "selftest"; }
                @Override public void leave(java.util.UUID u) { }
            };
            String[] brTechs = {"NINJA", "SPEED", "NOOB", "BREEZILY", "SHIFT"};
            int brOkCount = 0;
            StringBuilder brLine = new StringBuilder();
            for (String brTechName : brTechs) {
                net.minestom.server.instance.InstanceContainer brInst =
                        MinecraftServer.getInstanceManager().createInstanceContainer();
                net.h2020.minestom.Games.current().add(brInst, ruleStub);
                for (int brx = -2; brx <= 14; brx++)
                    for (int brz = -2; brz <= 2; brz++)
                        brInst.setBlock(brx, 119, brz, net.minestom.server.instance.block.Block.STONE);
                for (int brx = 4; brx <= 9; brx++)
                    for (int brz = -2; brz <= 2; brz++)
                        brInst.setBlock(brx, 119, brz, net.minestom.server.instance.block.Block.AIR);
                Bot brBot = new Bot("Br" + brTechName);
                brBot.spawn(brInst, new net.minestom.server.coordinate.Pos(0.5, 120, 0.5, -90f, 0f));
                brBot.entity().teleport(new net.minestom.server.coordinate.Pos(0.5, 120, 0.5, -90f, 0f)).join();
                brBot.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                        net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.WHITE_WOOL, 64));
                brBot.controller().selectHotbar(0);
                brBot.setBrain(new net.h2020.minestom.ai.brain.BridgeBrain(1, 0, 6,
                        net.h2020.minestom.ai.motor.Bridger.Tech.valueOf(brTechName)));
                boolean brCrossed = false, brFell = false;
                for (int bt = 0; bt < 1400; bt++) {
                    brBot.tickBrain();
                    if (bt % 20 == 19) net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
                    net.minestom.server.coordinate.Pos brPos = brBot.entity().getPosition();
                    if (brPos.y() < 115) { brFell = true; break; }
                    if (brPos.x() >= 10.1 && brBot.controller().onGround()) { brCrossed = true; break; }
                }
                int brGap = 0;
                for (int brx = 4; brx <= 9; brx++)
                    if (!brInst.getBlock(brx, 119, 0).air()) brGap++;
                boolean brGood = brCrossed && !brFell && brGap == 6;
                if (brGood) brOkCount++;
                if (brLine.length() > 0) brLine.append(' ');
                brLine.append(brTechName).append('=').append(brGap).append("/6")
                        .append(brCrossed ? "+" : "-").append(brFell ? "fall" : "");
                brBot.remove();
            }
            System.out.println("[selftest] bot bridge: ok=" + brOkCount + "/" + brTechs.length + " " + brLine
                    + " (expect 5/5, every tech 6/6+ and no fall)");

            // sneak at the edge: 1.8 scales input to ~0.065 b/t, reports client motion, and clamps the body to
            // the block footprint (it can lean out to the edge but not walk off)
            net.minestom.server.instance.InstanceContainer snInst =
                    MinecraftServer.getInstanceManager().createInstanceContainer();
            net.h2020.minestom.Games.current().add(snInst, ruleStub);
            for (int snx = 0; snx <= 3; snx++)
                for (int snz = -1; snz <= 1; snz++)
                    snInst.setBlock(snx, 119, snz, net.minestom.server.instance.block.Block.STONE);
            Bot snBot = new Bot("SneakEdge");
            snBot.spawn(snInst, new net.minestom.server.coordinate.Pos(2.5, 120, 0.5, -90f, 0f));
            snBot.entity().teleport(new net.minestom.server.coordinate.Pos(2.5, 120, 0.5, -90f, 0f)).join();
            snBot.controller().aimRotation(-90f, 0f, net.h2020.minestom.ai.api.bot.AimIntent.NAVIGATE);
            snBot.controller().setSneaking(true);
            snBot.controller().setMovement(1, 0);
            double snVel = 0;
            for (int st = 0; st < 45; st++) {
                snBot.controller().tickBody();
                snVel = Math.max(snVel, Math.abs(snBot.controller().velocity().getX()));
            }
            net.minestom.server.coordinate.Pos snPos = snBot.entity().getPosition();
            boolean snHeld = snPos.x() > 4.20 && snPos.x() <= 4.301
                    && Math.abs(snPos.y() - 120) < 1e-6 && snBot.controller().onGround();
            boolean snOk = snHeld && snVel > 0.02 && snVel < 0.05;
            System.out.println("[selftest] bot sneak edge: x="
                    + String.format(java.util.Locale.ROOT, "%.3f", snPos.x())
                    + " y=" + String.format(java.util.Locale.ROOT, "%.2f", snPos.y())
                    + " held=" + snHeld + " vel=" + String.format(java.util.Locale.ROOT, "%.3f", snVel)
                    + " ok=" + snOk + " (expect clamped <=4.300, y=120, vel~0.035)"); 

            // placing while airborne: jump in front of a wall and click its east face mid-jump
            net.minestom.server.instance.InstanceContainer airInst =
                    MinecraftServer.getInstanceManager().createInstanceContainer();
            net.h2020.minestom.Games.current().add(airInst, ruleStub);
            for (int ax = 4; ax <= 7; ax++)
                for (int az = -1; az <= 1; az++)
                    airInst.setBlock(ax, 119, az, net.minestom.server.instance.block.Block.STONE);
            airInst.setBlock(5, 120, 0, net.minestom.server.instance.block.Block.STONE);
            airInst.setBlock(5, 121, 0, net.minestom.server.instance.block.Block.STONE);
            Bot airBot = new Bot("AirPlace");
            airBot.spawn(airInst, new net.minestom.server.coordinate.Pos(6.4, 120, 0.5, 90f, 60f));
            airBot.entity().teleport(new net.minestom.server.coordinate.Pos(6.4, 120, 0.5, 90f, 60f)).join();
            airBot.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.WHITE_WOOL, 4));
            airBot.controller().selectHotbar(0);
            airBot.controller().aimRotation(90f, 60f, net.h2020.minestom.ai.api.bot.AimIntent.PRECISE);
            airBot.controller().tickBody();
            airBot.controller().setJumping(true);
            airBot.controller().tickBody();
            airBot.controller().tickBody();
            boolean airAbove = !airBot.controller().onGround() && airBot.entity().getPosition().y() > 120.2;
            net.h2020.minestom.ai.compat.block.BlockFace airFace = airBot.controller().targetedFace();
            net.h2020.minestom.ai.compat.block.Block airTb = airBot.controller().targetedBlock();
            int airTX = airTb == null ? 0 : airTb.getX() + (airFace == null ? 0 : airFace.getModX());
            int airTY = airTb == null ? 0 : airTb.getY() + (airFace == null ? 0 : airFace.getModY());
            int airTZ = airTb == null ? 0 : airTb.getZ() + (airFace == null ? 0 : airFace.getModZ());
            airBot.controller().rightClick();
            boolean airPlaced = airTb != null && airFace == net.h2020.minestom.ai.compat.block.BlockFace.EAST
                    && airInst.getBlock(airTX, airTY, airTZ).compare(
                            net.minestom.server.instance.block.Block.fromKey("minecraft:white_wool"));
            boolean botAirOk = airAbove && airPlaced;
            System.out.println("[selftest] bot air place: airborne=" + airAbove + " face=" + airFace
                    + " placed=" + airPlaced + " at=" + airTX + "," + airTY + "," + airTZ
                    + " ok=" + botAirOk + " (expect airborne=true, face=EAST, placed=true)");
            airBot.controller().setJumping(false);
            airBot.remove();

            // a bot picks up a forge drop through the server's pickup scan (generator collection needs this)
            for (int ax = 0; ax <= 3; ax++)
                for (int az = -1; az <= 1; az++)
                    if (snInst.getBlock(ax, 119, az).air())
                        snInst.setBlock(ax, 119, az, net.minestom.server.instance.block.Block.STONE);
            Bot pickBot = new Bot("PickupBot");
            pickBot.spawn(snInst, new net.minestom.server.coordinate.Pos(1.5, 120, 0.5));
            pickBot.entity().teleport(new net.minestom.server.coordinate.Pos(1.5, 120, 0.5)).join();
            pickBot.entity().getInventory().clear();
            net.minestom.server.entity.ItemEntity dropItem = new net.minestom.server.entity.ItemEntity(
                    net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_INGOT, 2));
            dropItem.setPickupDelay(java.time.Duration.ZERO);
            dropItem.setInstance(snInst, pickBot.entity().getPosition().add(0, 0.2, 0));
            pickBot.entity().update(System.currentTimeMillis());
            int pickIron = net.h2020.minestom.ai.brain.bedwars.ShopPlanner.iron(pickBot.player());
            boolean pickOk = pickIron == 2 && dropItem.isRemoved();
            System.out.println("[selftest] bot pickup: iron=" + pickIron + " removed=" + dropItem.isRemoved()
                    + " ok=" + pickOk + " (expect iron=2, removed=true)");
            dropItem.remove();
            pickBot.remove();

            // right-click use item: a golden apple applies its effects and consumes one, like a client use
            Bot useBot = new Bot("ItemUseBot");
            useBot.spawn(snInst, new net.minestom.server.coordinate.Pos(1.5, 120, 0.5));
            useBot.entity().teleport(new net.minestom.server.coordinate.Pos(1.5, 120, 0.5)).join();
            useBot.entity().getInventory().clear();
            useBot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.GOLDEN_APPLE, 2));
            useBot.controller().selectHotbar(0);
            for (int i = 0; i < 60 && useBot.entity().getInventory().getItemStack(0).amount() == 2; i++) {
                useBot.controller().setRightHeld(true);
                useBot.controller().tickBody();
                useBot.entity().tick(System.currentTimeMillis());
            }
            boolean useConsumed = useBot.entity().getInventory().getItemStack(0).amount() == 1;
            boolean useRegen = useBot.player().hasPotionEffect(
                    net.h2020.minestom.ai.compat.potion.PotionEffectType.REGENERATION);
            System.out.println("[selftest] bot item use: appleLeft="
                    + useBot.entity().getInventory().getItemStack(0).amount()
                    + " regen=" + useRegen + " ok=" + (useConsumed && useRegen)
                    + " (expect appleLeft=1, regen=true)");
            useBot.remove();

            // shop plan tools: a rusher with 50 iron and a wool-wrapped bed buys wool + shears before leaving
            Bot planBot = new Bot("PlanProbe");
            planBot.spawn(snInst, new net.minestom.server.coordinate.Pos(1.5, 120, 0.5));
            planBot.entity().getInventory().clear();
            planBot.entity().getInventory().setItemStack(1, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.IRON_INGOT, 50));
            java.util.List<net.h2020.minestom.ai.api.game.BedwarsShopItem> toolPlan =
                    net.h2020.minestom.ai.brain.bedwars.ShopPlanner.plan(planBot.player(),
                            net.h2020.minestom.ai.brain.bedwars.Role.RUSHER, true, 10, false, true, null, false, true);
            boolean planWool = false, planTool = false;
            for (net.h2020.minestom.ai.api.game.BedwarsShopItem it : toolPlan) {
                if (it == net.h2020.minestom.ai.api.game.BedwarsShopItem.WOOL) planWool = true;
                if (it == net.h2020.minestom.ai.api.game.BedwarsShopItem.SHEARS
                        || it == net.h2020.minestom.ai.api.game.BedwarsShopItem.PICKAXE) planTool = true;
            }
            System.out.println("[selftest] bot shop plan: items=" + toolPlan + " wool=" + planWool
                    + " tool=" + planTool + " ok=" + (planWool && planTool) + " (expect wool and shears/pickaxe)");
            planBot.remove();

            // shop before rush: a rusher at its shop with 12 iron buys wool through the Minestom shop, then rushes
            net.h2020.minestom.ai.api.bot.BotSkill rskill = new net.h2020.minestom.ai.api.bot.BotSkill(
                    0.80, 0.8, 190, 10.0, 0.6f, net.h2020.minestom.ai.api.bot.BotSkill.BridgeStyle.SPEED,
                    0.95, 0.7, 0.2);
            for (int sx = -87; sx <= -83; sx++)
                for (int sz = -33; sz <= -29; sz++)
                    pba.instance().setBlock(sx, 64, sz, net.minestom.server.instance.block.Block.STONE);
            Bot shopBot = new Bot("ShopTest", rskill);
            pbg.teams().get("gray").add(shopBot.uuid());
            shopBot.spawn(pba.instance(), new net.minestom.server.coordinate.Pos(-85.0, 65, -31.5));
            shopBot.entity().teleport(new net.minestom.server.coordinate.Pos(-85.0, 65, -31.5)).join();
            shopBot.entity().getInventory().clear();
            shopBot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.WOODEN_SWORD));
            shopBot.entity().getInventory().setItemStack(1, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.IRON_INGOT, 12));
            shopBot.controller().selectHotbar(0);
            net.h2020.minestom.ai.api.game.Game sgm = net.h2020.minestom.ai.api.H2020.find(
                    net.h2020.minestom.ai.api.game.GameManager.class).gameOf(shopBot.player());
            net.h2020.minestom.ai.brain.BedwarsBrain sbrain = new net.h2020.minestom.ai.brain.BedwarsBrain(
                    (net.h2020.minestom.ai.api.game.BedwarsView) sgm);
            shopBot.setBrain(sbrain);
            boolean sawShop = false, sawRushFromShop = false;
            int maxWool = 0, minIron = 12;
            for (int i = 0; i < 500; i++) {
                shopBot.tickBrain();
                net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
                if (sbrain.task() instanceof net.h2020.minestom.ai.brain.bedwars.ShopTask) sawShop = true;
                if (sbrain.task() instanceof net.h2020.minestom.ai.brain.bedwars.RushTask) sawRushFromShop = true;
                maxWool = Math.max(maxWool, net.h2020.minestom.ai.brain.bedwars.ShopPlanner.wool(shopBot.player()));
                minIron = Math.min(minIron, net.h2020.minestom.ai.brain.bedwars.ShopPlanner.iron(shopBot.player()));
                if (sawShop && sawRushFromShop && maxWool >= 16) break;
            }
            boolean shopOk = sawShop && sawRushFromShop && maxWool >= 16 && minIron < 12;
            System.out.println("[selftest] bot shop before rush: shop=" + sawShop + " rush=" + sawRushFromShop
                    + " wool=0->" + maxWool + " iron=12->" + minIron + " ok=" + shopOk
                    + " (expect shop=true, rush=true, wool>=16, iron<12)");
            shopBot.remove();
            pbg.teams().get("gray").remove(shopBot.uuid());

            // rush a bed: a rusher 13 blocks from BLUE's bed targets that bed, moves and bridges toward it
            for (int bx2 = 26; bx2 <= 32; bx2++)
                for (int bz2 = -68; bz2 <= -61; bz2++)
                    pba.instance().setBlock(bx2, 64, bz2, net.minestom.server.instance.block.Block.STONE);
            Bot rushBot = new Bot("RushTest", rskill);
            pbg.teams().get("gray").add(rushBot.uuid());
            rushBot.spawn(pba.instance(), new net.minestom.server.coordinate.Pos(29.5, 65, -63.0));
            rushBot.entity().teleport(new net.minestom.server.coordinate.Pos(29.5, 65, -63.0)).join();
            rushBot.entity().getInventory().clear();
            rushBot.entity().getInventory().setItemStack(0, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.GRAY_WOOL, 32));
            rushBot.entity().getInventory().setItemStack(1, net.minestom.server.item.ItemStack.of(
                    net.minestom.server.item.Material.WOODEN_SWORD));
            rushBot.controller().selectHotbar(0);
            net.h2020.minestom.ai.api.game.Game rmgm = net.h2020.minestom.ai.api.H2020.find(
                    net.h2020.minestom.ai.api.game.GameManager.class).gameOf(rushBot.player());
            net.h2020.minestom.ai.brain.BedwarsBrain rbrain = new net.h2020.minestom.ai.brain.BedwarsBrain(
                    (net.h2020.minestom.ai.api.game.BedwarsView) rmgm);
            rushBot.setBrain(rbrain);
            net.minestom.server.coordinate.Pos rStart = rushBot.entity().getPosition();
            int placedBeforeRush = pbg.placedBlockCount();
            boolean sawRush = false, rushTargetBed = false;
            String rushedTeam = "-";
            double rushMoved = 0;
            for (int i = 0; i < 300; i++) {
                rushBot.tickBrain();
                net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
                net.h2020.minestom.ai.brain.bedwars.BwTask rt = rbrain.task();
                if (rt instanceof net.h2020.minestom.ai.brain.bedwars.RushTask) {
                    sawRush = true;
                    net.h2020.minestom.ai.api.game.TeamColor tg =
                            ((net.h2020.minestom.ai.brain.bedwars.RushTask) rt).target;
                    if (tg != null) {
                        rushedTeam = tg.name().toLowerCase(java.util.Locale.ROOT);
                        rushTargetBed = tg != net.h2020.minestom.ai.api.game.TeamColor.GRAY
                                && pbg.hasBed(rushedTeam);
                    }
                }
                rushMoved = Math.max(rushMoved, rushBot.entity().getPosition().distance(rStart));
                if (sawRush && rushTargetBed && rushMoved >= 2 && pbg.placedBlockCount() - placedBeforeRush >= 1)
                    break;
            }
            int rushPlaced = pbg.placedBlockCount() - placedBeforeRush;
            boolean rushOk = sawRush && rushTargetBed && rushMoved >= 2 && rushPlaced >= 1;
            System.out.println("[selftest] bot rush: task=" + rbrain.taskName() + " target=" + rushedTeam
                    + " bedAlive=" + rushTargetBed + " moved="
                    + String.format(java.util.Locale.ROOT, "%.1f", rushMoved)
                    + " placed=" + rushPlaced + " ok=" + rushOk
                    + " (expect rush-<team>, bedAlive=true, moved>=2, placed>=1)");
            rushBot.remove();
            pbg.teams().get("gray").remove(rushBot.uuid());

            pbg.shutdown();
            waitInstance(pbot1.entity(), Lobby.instanceFor(Lobby.BEDWARS), 1500);
            waitInstance(pbot2.entity(), Lobby.instanceFor(Lobby.BEDWARS), 1500);
            for (int i = 0; i < 80; i++) {
                net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
                BotRegistry.tickAll();
                if (pbot1.brain() instanceof net.h2020.minestom.ai.brain.LobbyBrain
                        && pbot2.brain() instanceof net.h2020.minestom.ai.brain.LobbyBrain) break;
                if (i % 10 == 9) {
                    try { Thread.sleep(5); } catch (InterruptedException ignored) { break; }
                }
            }
            boolean home1 = pbot1.entity().getInstance() == Lobby.instanceFor(Lobby.BEDWARS);
            boolean home2 = pbot2.entity().getInstance() == Lobby.instanceFor(Lobby.BEDWARS);
            boolean lobbyBrain1 = pbot1.brain() instanceof net.h2020.minestom.ai.brain.LobbyBrain;
            boolean lobbyBrain2 = pbot2.brain() instanceof net.h2020.minestom.ai.brain.LobbyBrain;
            System.out.println("[selftest] bedwars bot end: home=" + home1 + "," + home2
                    + " lobbyBrain=" + lobbyBrain1 + "," + lobbyBrain2 + " (expect true,true,true,true)");
            BotRegistry.remove(pbot1);
            BotRegistry.remove(pbot2);
        }
        PracticeGame pg = new PracticeGame(GameModes.byId("practice_bridge"));
        pg.tick(); pg.tick();
        System.out.println("[selftest] practice: platform=" + pg.instance().getBlock(0, 64, 0).name()
                + " state=" + pg.state() + " ticks=" + pg.ticks() + " playing=" + pg.playingTicks());

        // skywars skeleton on a map whose cage data is out of range: spawns must come from the island bounds
        MapInfo sw = catalog.resolve("skywars/Mountain Top");
        if (sw != null) {
            Arena a3 = new Arena(sw, MinecraftServer.getInstanceManager().createInstanceContainer(),
                    java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            System.out.println("[selftest] skywars arena world: " + a3.loadReport());
            SkywarsGame g3 = new SkywarsGame(a3);
            java.util.UUID p1 = java.util.UUID.randomUUID(), p2 = java.util.UUID.randomUUID(), p3 = java.util.UUID.randomUUID();
            int i1 = g3.join(p1), i2 = g3.join(p2), i3 = g3.join(p3);
            net.minestom.server.coordinate.Pos cageSpawn = g3.spawnFor(p1);
            System.out.println("[selftest] skywars cages after 3 joins: " + g3.cageCount() + ", floor block=" +
                    a3.instance().getBlock((int) Math.floor(cageSpawn.x()), (int) Math.floor(cageSpawn.y()) - 1,
                            (int) Math.floor(cageSpawn.z())).name());
            g3.forceStart();
            System.out.println("[selftest] skywars cages after start: " + g3.cageCount());
            g3.start();   // fills the chests and schedules
            g3.stop();    // drop the scheduled ticker so the loop below is exact
            System.out.println("[selftest] skywars chests filled: " + g3.chestCount());
            for (int i = 0; i < 180 * 20; i++) g3.tick();
            System.out.println("[selftest] skywars after 180s: refills=" + g3.refills() + " state=" + g3.state());
            System.out.println("[selftest] skywars sidebar lines: " + SkywarsScoreboard.lines(g3));
            boolean e1 = g3.playerDied(p1), e2 = g3.playerDied(p2);
            System.out.println("[selftest] skywars: spawns=" + g3.spawnCount() + " fromBounds=" + g3.spawnsFromBounds()
                    + " joined=" + i1 + "," + i2 + "," + i3 + " ended=" + (e1 || e2)
                    + " winner=" + (p3.equals(g3.winner())) + " state=" + g3.state());

            // skywars kit selector, kill credit and Doom dragon (900 s)
            java.util.UUID kitPick = java.util.UUID.randomUUID();
            SkywarsKits.select(kitPick, SkywarsKits.KNIGHT);
            net.minestom.server.inventory.Inventory km = KitMenu.build(kitPick, false);
            System.out.println("[selftest] skywars kit: selected=" + SkywarsKits.selected(kitPick)
                    + " menu=" + KitMenu.isMenu(km) + " kits=" + SkywarsKits.values().length);
            SkywarsGame g5 = new SkywarsGame(a3, false);
            Bot swKiller = new Bot("SwKiller");
            swKiller.spawn(a3.instance(), a3.defaultSpawn());
            Bot swVictim = new Bot("SwVictim");
            swVictim.spawn(a3.instance(), a3.defaultSpawn());
            g5.join(swKiller.uuid());
            g5.join(swVictim.uuid());
            g5.forceStart();
            for (int i = 0; i < 900 * 20; i++) g5.tick();
            int doom = g5.doomDragonCount();
            g5.recordDamage(swVictim.entity(), swKiller.entity());
            boolean swEnded = g5.handleDeath(swVictim.entity());
            System.out.println("[selftest] skywars doom/kill: dragon=" + doom + " kills="
                    + g5.kills(swKiller.uuid()) + " ended=" + swEnded + " alive=" + g5.alive().size()
                    + " state=" + g5.state() + " (expect 1, 1, true, 1, ENDING)");
            for (int i = 0; i < 210; i++) g5.tick();
            swKiller.remove();
            swVictim.remove();
        }

        // duels: two slots, a death decides it
        MapInfo dl = catalog.resolve("duels/Abstract");
        if (dl != null) {
            Arena a4 = new Arena(dl, MinecraftServer.getInstanceManager().createInstanceContainer(),
                    java.nio.file.Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            DuelsGame g4 = new DuelsGame(a4);
            java.util.UUID d1 = java.util.UUID.randomUUID(), d2 = java.util.UUID.randomUUID();
            int s1 = g4.join(d1), s2 = g4.join(d2);
            g4.forceStart();
            boolean ended = g4.playerDied(d1);
            System.out.println("[selftest] duels: slots=" + s1 + "," + s2 + " state=" + g4.state()
                    + " ended=" + ended + " winnerIsSecond=" + d2.equals(g4.winner()));

            // mode metadata and the round timer: a Sumo round runs 120 s and then ends (a draw)
            System.out.println("[selftest] duels modes: " + DuelsModes.ALL.size() + " boxingHits="
                    + DuelsModes.BOXING.hitTarget() + " mercy=" + DuelsModes.BOXING.mercy()
                    + " sumoWin=" + DuelsModes.SUMO.win() + " uhc=" + DuelsModes.UHC.uhc());
            DuelsGame g4b = new DuelsGame(a4, DuelsModes.SUMO);
            g4b.join(java.util.UUID.randomUUID());
            g4b.join(java.util.UUID.randomUUID());
            g4b.forceStart();
            for (int i = 0; i < 120 * 20; i++) g4b.tick();
            System.out.println("[selftest] duels round timer: state=" + g4b.state() + " winner=" + g4b.winner());
            System.out.println("[selftest] duels sidebar lines: " + DuelsScoreboard.lines(g4b));
            java.util.UUID lv1 = java.util.UUID.randomUUID(), lv2 = java.util.UUID.randomUUID();
            DuelsGame gLeave = new DuelsGame(a4, DuelsModes.CLASSIC);
            gLeave.join(lv1); gLeave.join(lv2); gLeave.forceStart();
            gLeave.leave(lv1);
            System.out.println("[selftest] duels leave: winnerIsOpponent=" + lv2.equals(gLeave.winner())
                    + " slot0=" + gLeave.slot(0));

            // duels kit: classic fills the hotbar and the armour slots
            net.minestom.server.inventory.PlayerInventory kit = new net.minestom.server.inventory.PlayerInventory();
            DuelsKits.apply(DuelsModes.CLASSIC, kit);
            System.out.println("[selftest] duels kit classic: slot0=" + kit.getItemStack(0).material().name()
                    + " helmet=" + kit.getEquipment(net.minestom.server.entity.EquipmentSlot.HELMET, (byte) 0).material().name()
                    + " rod=" + kit.getItemStack(1).material().name());
            StringBuilder kitCounts = new StringBuilder();
            for (DuelsModes.Mode km : DuelsModes.ALL) {
                net.minestom.server.inventory.PlayerInventory ki = new net.minestom.server.inventory.PlayerInventory();
                DuelsKits.apply(km, ki);
                int stacks = 0;
                for (int i = 0; i < ki.getSize(); i++) if (!ki.getItemStack(i).isAir()) stacks++;
                kitCounts.append(km.id().replace("duels_", "")).append("=").append(stacks).append(' ');
            }
            System.out.println("[selftest] duels kits applied: " + kitCounts);

            // nodebuff border: starts closing at 120 s, down to 7 across the rest of the round
            java.util.UUID bd1 = java.util.UUID.randomUUID(), bd2 = java.util.UUID.randomUUID();
            DuelsGame gBorder = new DuelsGame(a4, DuelsModes.NODEBUFF);
            gBorder.join(bd1); gBorder.join(bd2); gBorder.forceStart();
            for (int i = 0; i < 120 * 20; i++) gBorder.tick();
            double borderAt = gBorder.borderRadius();
            for (int i = 0; i < 390 * 20; i++) gBorder.tick();
            double borderHalf = Math.round(gBorder.borderRadius() * 100) / 100.0;
            System.out.println("[selftest] duels border: atStart=" + borderAt + " half=" + borderHalf
                    + " (expect the whole arena, then half way to 7)");

            // sumo: falling out is the loss
            java.util.UUID sm1 = java.util.UUID.randomUUID(), sm2 = java.util.UUID.randomUUID();
            DuelsGame gSumo = new DuelsGame(a4, DuelsModes.SUMO);
            gSumo.join(sm1); gSumo.join(sm2); gSumo.forceStart();
            boolean fell = gSumo.fell(sm1);
            System.out.println("[selftest] duels sumo fell: ended=" + fell + " winnerIsOpponent="
                    + sm2.equals(gSumo.winner()) + " state=" + gSumo.state());

            // boxing: 50 hits without reply is a mercy win; trading hits to 99-99 then one more is the 100-hit target
            java.util.UUID bx1 = java.util.UUID.randomUUID(), bx2 = java.util.UUID.randomUUID();
            DuelsGame gMercy = new DuelsGame(a4, DuelsModes.BOXING);
            gMercy.join(bx1); gMercy.join(bx2); gMercy.forceStart();
            int mercyAt = 0;
            for (int i = 1; i <= 60; i++) if (gMercy.onHit(bx1, bx2)) { mercyAt = i; break; }
            System.out.println("[selftest] duels boxing mercy: ended at hit " + mercyAt + " winnerFirst="
                    + bx1.equals(gMercy.winner()) + " (expect 50, true)");

            java.util.UUID bt1 = java.util.UUID.randomUUID(), bt2 = java.util.UUID.randomUUID();
            DuelsGame gTarget = new DuelsGame(a4, DuelsModes.BOXING);
            gTarget.join(bt1); gTarget.join(bt2); gTarget.forceStart();
            boolean endedAtTarget = false;
            for (int i = 0; i < 99; i++) { gTarget.onHit(bt1, bt2); gTarget.onHit(bt2, bt1); }
            endedAtTarget = gTarget.onHit(bt1, bt2);
            System.out.println("[selftest] duels boxing target: ended=" + endedAtTarget + " hits=" + gTarget.hits(bt1)
                    + "-" + gTarget.hits(bt2) + " winnerFirst=" + bt1.equals(gTarget.winner()) + " (expect true, 100-99, true)");

            // mode lookup, Boxing Speed II effect and the hunger pin flag
            Bot boxA = new Bot("BoxA"), boxB = new Bot("BoxB");
            boxA.spawn(a4.instance(), new net.minestom.server.coordinate.Pos(0, 64, 0));
            boxB.spawn(a4.instance(), new net.minestom.server.coordinate.Pos(0, 64, 0));
            DuelsGame gBox = new DuelsGame(a4, DuelsModes.BOXING);
            gBox.join(boxA.uuid()); gBox.join(boxB.uuid()); gBox.forceStart();
            DuelsKits.applyEffects(DuelsModes.BOXING, boxA.entity());
            net.minestom.server.potion.TimedPotion tpSpeed = boxA.entity().getEffect(
                    net.minestom.server.potion.PotionEffect.SPEED);
            int speedAmp = tpSpeed == null ? -1 : tpSpeed.potion().amplifier();
            System.out.println("[selftest] duels mode/effects: Sumo=" + DuelsModes.byId("Sumo").id()
                    + " boxingSpeed=" + speedAmp + " hungerBoxing=" + gBox.keepsHungerFull()
                    + " hungerClassic=" + new DuelsGame(a4, DuelsModes.CLASSIC).keepsHungerFull()
                    + " (expect duels_sumo, 1, true, false)");
            boxA.remove();
            boxB.remove();
        }

        boolean adminBots = cm.execute(console, "h2020 bots 0").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        Games registry = Games.current();
        java.util.Set<String> idsBefore = new java.util.LinkedHashSet<String>();
        if (registry != null) for (Object o : registry.all())
            if (o instanceof LatticeGame lg) idsBefore.add(lg.gameId());
        boolean adminHelp = cm.execute(console, "h2020 help").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminModes = cm.execute(console, "h2020 modes").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminGens = cm.execute(console, "h2020 genspeed").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminMessages = cm.execute(console, "h2020 messages").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminSidebar = cm.execute(console, "h2020 sidebar list").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminCreate = cm.execute(console, "h2020 create bedwars_eight_one Lighthouse").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        String newId = null;
        if (registry != null) for (Object o : registry.all())
            if (o instanceof LatticeGame lg && !idsBefore.contains(lg.gameId())) newId = lg.gameId();
        boolean adminStart = newId != null && cm.execute(console, "h2020 start " + newId).getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        LatticeGame created = newId == null || registry == null ? null
                : (registry.byId(newId) instanceof LatticeGame lg ? lg : null);
        boolean createdPlaying = created != null && "PLAYING".equals(created.gameState());
        boolean adminEnd = newId != null && cm.execute(console, "h2020 end " + newId).getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean endedGone = newId != null && registry != null && registry.byId(newId) == null;
        boolean adminTeamchest = cm.execute(console, "h2020 teamchest").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminPlace = cm.execute(console, "h2020 placecheck 0 200 0").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean adminDate = cm.execute(console, "h2020 date 07/14/20").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && LobbySidebar.lines(1).get(0).contains("07/14/20");
        boolean adminAddmode = cm.execute(console, "h2020 addmode testmode BEDWARS 2 2").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && GameModes.byId("testmode") != null;
        String oldConfigProp = System.getProperty("lattice.config");
        net.minestom.server.coordinate.Pos oldLobbySpawn = Lobby.spawn();
        java.nio.file.Path tmpSpawnConfig = java.nio.file.Path.of("run", "selftest-spawn.yml");
        boolean spawnPersisted = false;
        try {
            java.nio.file.Files.writeString(tmpSpawnConfig,
                    "maps:\n  main-lobby-world: swofty_lobby_main\ncore:\n  date: 07/14/20\n");
            System.setProperty("lattice.config", tmpSpawnConfig.toString());
            boolean spawnCmd = cm.execute(console, "h2020 setspawn 12.5 70.25 34.5 90").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            net.minestom.server.coordinate.Pos loaded = Lobby.savedSpawn();
            spawnPersisted = spawnCmd && loaded != null
                    && Math.abs(loaded.x() - 12.5) < 1e-6 && Math.abs(loaded.y() - 70.25) < 1e-6
                    && Math.abs(loaded.z() - 34.5) < 1e-6 && Math.round(loaded.yaw()) == 90
                    && Math.abs(Lobby.spawn().x() - 12.5) < 1e-6;
            System.out.println("[selftest] setspawn persisted: " + spawnPersisted
                    + " saved=" + (loaded == null ? "null" : loaded.x() + "," + loaded.y() + "," + loaded.z()
                    + " yaw=" + loaded.yaw())
                    + " key=" + Lobby.spawnKey() + " (expect true, 12.5,70.25,34.5 yaw=90)");
        } catch (Throwable t) {
            System.out.println("[selftest] setspawn persisted: false (" + t + ")");
        } finally {
            if (oldConfigProp == null) System.clearProperty("lattice.config");
            else System.setProperty("lattice.config", oldConfigProp);
            Lobby.setSpawn(oldLobbySpawn);
            try { java.nio.file.Files.deleteIfExists(tmpSpawnConfig); } catch (Throwable ignored) { }
        }
        System.out.println("[selftest] h2020 admin: help=" + adminHelp + " modes=" + adminModes
                + " genspeed=" + adminGens + " messages=" + adminMessages + " sidebar=" + adminSidebar
                + " create=" + adminCreate + " start=" + adminStart + " playing=" + createdPlaying
                + " end=" + adminEnd + " removed=" + endedGone + " teamchest=" + adminTeamchest
                + " placecheck=" + adminPlace + " date=" + adminDate + " addmode=" + adminAddmode
                + " botsHook=" + adminBots + " (expect all true)");

        // server management commands: registration, permission gates and the main behaviours
        Bot mgmtBot = new Bot("MgmtBot");
        mgmtBot.spawn(Lobby.instance(), Lobby.spawn());
        Bot kickBot = new Bot("KickBot");
        kickBot.spawn(Lobby.instance(), Lobby.spawn());
        Bot killBot = new Bot("KillBot");
        killBot.spawn(Lobby.instance(), Lobby.spawn());
        net.minestom.server.entity.Player mp = mgmtBot.entity();
        net.minestom.server.command.CommandManager mcm = MinecraftServer.getCommandManager();
        net.minestom.server.command.ConsoleSender mconsole = mcm.getConsoleSender();
        String[] mgmtNames = {"tps", "op", "deop", "gamemode", "tp", "give", "kill", "time", "weather",
                "difficulty", "gamerule", "list", "say", "tell", "msg", "heal", "feed", "fly", "speed",
                "spawnpoint", "worldspawn", "setworldspawn", "kick", "ban", "pardon", "whitelist", "stop",
                "save-all", "plugins", "modules", "help", "seed", "xp"};
        int mgmtRegistered = 0;
        for (String n : mgmtNames) if (mcm.commandExists(n)) mgmtRegistered++;
        boolean gmSyntax = false;
        net.minestom.server.command.builder.Command gmCmd = mcm.getCommand("gamemode");
        if (gmCmd != null) {
            int suggestions = 0;
            for (net.minestom.server.command.builder.CommandSyntax syn : gmCmd.getSyntaxes())
                if (syn.hasSuggestion()) suggestions++;
            gmSyntax = suggestions >= 2;
        }
        boolean mgmtDenyOp = mcm.execute(mp, "op MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && !ManagementState.isOp(mp.getUuid());
        boolean mgmtDenyBan = mcm.execute(mp, "ban SelftestDenied").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && !ManagementState.isBanned(null, "SelftestDenied");
        boolean mgmtDenyStop = mcm.execute(mp, "stop").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS && MinecraftServer.isStarted();
        boolean mgmtDenyRank = mcm.execute(mp, "h2020 rank MgmtBot ADMIN").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mcm.execute(mp, "lattice rank MgmtBot ADMIN").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && Profiles.get(mp).rank == Rank.NONE;
        Profiles.Profile mgmtProf = Profiles.get(mp);
        mgmtProf.rank = Rank.ADMIN;
        boolean mgmtRankOp = ManagementCommands.isOperator(mp);
        mgmtProf.rank = Rank.NONE;
        boolean mgmtNormalPlayer = !ManagementCommands.isOperator(mp);
        // offline UUID derivation and null/all-zero login profile normalization (AsyncPlayerPreLoginEvent path)
        java.util.UUID sovacosOffline = java.util.UUID.nameUUIDFromBytes(
                "OfflinePlayer:Sovacos".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        net.minestom.server.network.player.GameProfile zeroGp =
                new net.minestom.server.network.player.GameProfile(new java.util.UUID(0L, 0L), "Sovacos");
        net.minestom.server.network.player.GameProfile realGp =
                new net.minestom.server.network.player.GameProfile(sovacosOffline, "Sovacos");
        boolean mgmtOfflineUuid = ManagementCommands.offlineUuid("Sovacos").equals(sovacosOffline)
                && sovacosOffline.toString().equals("7e646ec5-19ad-3fd2-9099-6ac1ae59e7d1")
                && ManagementCommands.isZeroUuid(new java.util.UUID(0L, 0L)) && ManagementCommands.isZeroUuid(null)
                && !ManagementCommands.isZeroUuid(sovacosOffline);
        net.minestom.server.network.player.GameProfile fixedZero = ManagementCommands.normalizeGameProfile(zeroGp);
        net.minestom.server.network.player.GameProfile keptReal = ManagementCommands.normalizeGameProfile(realGp);
        boolean mgmtUuidFix = fixedZero.uuid().equals(sovacosOffline) && "Sovacos".equals(fixedZero.name())
                && keptReal == realGp;
        // op-by-username fallback: an op entry keyed by an unrelated UUID still matches the player's username
        net.minestom.server.entity.Player kp = kickBot.entity();
        java.util.UUID nameOnlyOpId = java.util.UUID.randomUUID();
        boolean kickWasNormal = !ManagementCommands.isOperator(kp) && !ManagementState.isOp(kp.getUuid());
        ManagementState.op(nameOnlyOpId, kp.getUsername());
        boolean mgmtOpByName = kickWasNormal
                && ManagementState.isOpByName(kp.getUsername().toUpperCase(java.util.Locale.ROOT))
                && ManagementCommands.isOperator(kp);
        ManagementState.deop(nameOnlyOpId, kp.getUsername());
        boolean mgmtOpByNameCleared = !ManagementCommands.isOperator(kp);
        boolean mgmtOp = mcm.execute(mconsole, "op MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && ManagementState.isOp(mp.getUuid()) && mp.getPermissionLevel() >= 2;
        boolean mgmtGmSelf = mcm.execute(mp, "gamemode creative").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mp.getGameMode() == net.minestom.server.entity.GameMode.CREATIVE;
        boolean mgmtGmTarget = mcm.execute(mconsole, "gamemode survival MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mp.getGameMode() == net.minestom.server.entity.GameMode.SURVIVAL;
        boolean mgmtGiveCmd = mcm.execute(mconsole, "give MgmtBot diamond 5").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        int mgmtDiamonds = 0;
        for (net.minestom.server.item.ItemStack st : mp.getInventory().getItemStacks())
            if (st != null && st.material() == net.minestom.server.item.Material.DIAMOND) mgmtDiamonds += st.amount();
        boolean mgmtGive = mgmtGiveCmd && mgmtDiamonds >= 5;
        double tpX = Lobby.spawn().x() + 5, tpY = Lobby.spawn().y(), tpZ = Lobby.spawn().z();
        mcm.execute(mconsole, "tp MgmtBot " + tpX + " " + tpY + " " + tpZ);
        boolean mgmtTpOk = false;
        for (int i = 0; i < 100 && !mgmtTpOk; i++) {
            net.minestom.server.coordinate.Pos pnow = mp.getPosition();
            if (Math.abs(pnow.x() - tpX) < 0.5 && Math.abs(pnow.z() - tpZ) < 0.5) { mgmtTpOk = true; break; }
            try { Thread.sleep(10); } catch (InterruptedException ignored) { }
        }
        long oldTime = Lobby.instance().getTime();
        boolean mgmtTimeCmd = mcm.execute(mconsole, "time set 6000").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        long nowTime = ((Lobby.instance().getTime() % 24000L) + 24000L) % 24000L;
        boolean mgmtTime = mgmtTimeCmd && Math.abs(nowTime - 6000) <= 50;
        boolean mgmtWeather = mcm.execute(mconsole, "weather rain").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && Lobby.instance().getWeather().isRaining();
        mcm.execute(mconsole, "weather clear");
        net.minestom.server.world.Difficulty oldDiff = MinecraftServer.getDifficulty();
        boolean mgmtDiff = mcm.execute(mconsole, "difficulty hard").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && MinecraftServer.getDifficulty() == net.minestom.server.world.Difficulty.HARD;
        MinecraftServer.setDifficulty(oldDiff);
        String oldRule = ManagementCommands.gameruleValue("keepInventory");
        boolean mgmtRule = mcm.execute(mconsole, "gamerule keepInventory true").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && "true".equals(ManagementCommands.gameruleValue("keepInventory"));
        mp.setHealth(4f);
        boolean mgmtHeal = mcm.execute(mconsole, "heal MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS && mp.getHealth() >= 19f;
        mp.setFood(3);
        boolean mgmtFeed = mcm.execute(mconsole, "feed MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS && mp.getFood() == 20;
        boolean mgmtFly = mcm.execute(mconsole, "fly on MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mp.isAllowFlying() && mp.isFlying();
        mcm.execute(mconsole, "fly off MgmtBot");
        boolean mgmtSpeed = mcm.execute(mconsole, "speed 2 MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && Math.abs(mp.getAttribute(net.minestom.server.entity.attribute.Attribute.MOVEMENT_SPEED)
                .getBaseValue() - 0.2) < 1e-6;
        boolean mgmtSpawnCmd = mcm.execute(mconsole, "spawnpoint MgmtBot 10 70 10").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        net.minestom.server.coordinate.Pos mgmtRp = mp.getRespawnPoint();
        boolean mgmtSpawn = mgmtSpawnCmd && mgmtRp != null && Math.abs(mgmtRp.x() - 10) < 1e-6
                && Math.abs(mgmtRp.y() - 70) < 1e-6 && Math.abs(mgmtRp.z() - 10) < 1e-6;
        int lvlBefore = mp.getLevel();
        boolean mgmtXp = mcm.execute(mconsole, "xp 5L MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mp.getLevel() == lvlBefore + 5;
        boolean mgmtKick = mcm.execute(mconsole, "kick KickBot selftest").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtBan = mcm.execute(mconsole, "ban BanTest selftest").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && ManagementState.isBanned(null, "BanTest");
        boolean mgmtPardon = mcm.execute(mconsole, "pardon BanTest").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && !ManagementState.isBanned(null, "BanTest");
        boolean mgmtWl = mcm.execute(mconsole, "whitelist add WhiteTest").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mcm.execute(mconsole, "whitelist on").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && ManagementState.whitelistEnabled() && ManagementState.isWhitelisted("WhiteTest")
                && mcm.execute(mconsole, "whitelist off").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mcm.execute(mconsole, "whitelist remove WhiteTest").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && !ManagementState.whitelistEnabled();
        boolean mgmtKill = mcm.execute(mconsole, "kill KillBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtList = mcm.execute(mconsole, "list").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtSay = mcm.execute(mconsole, "say selftest broadcast").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtTell = mcm.execute(mconsole, "tell MgmtBot hello").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mcm.execute(mconsole, "msg MgmtBot hello").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtSeed = mcm.execute(mconsole, "seed").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtTps = mcm.execute(mconsole, "tps").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtPlugins = mcm.execute(mconsole, "plugins").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mcm.execute(mconsole, "modules").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && ManagementCommands.moduleNames().size() >= 1;
        boolean mgmtHelp = mcm.execute(mconsole, "help").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && mcm.execute(mconsole, "help 2").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && ManagementCommands.helpLines(true).size() > ManagementCommands.helpLines(false).size();
        boolean mgmtSave = mcm.execute(mconsole, "save-all").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtWorldSpawn = mcm.execute(mp, "worldspawn").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean mgmtDeop = mcm.execute(mconsole, "deop MgmtBot").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                && !ManagementState.isOp(mp.getUuid()) && mp.getPermissionLevel() == 0;
        // cleanup so the selftest leaves no operator, ban, whitelist entry, gamerule override or bot behind
        ManagementState.deop(mp.getUuid(), mp.getUsername());
        mp.setPermissionLevel(0);
        mp.getAttribute(net.minestom.server.entity.attribute.Attribute.MOVEMENT_SPEED).setBaseValue(0.1);
        if (oldRule != null && ManagementCommands.canonicalRule("keepInventory") != null)
            ManagementState.setGamerule(ManagementCommands.canonicalRule("keepInventory"), oldRule);
        Lobby.instance().setTime(oldTime);
        mgmtBot.remove();
        kickBot.remove();
        killBot.remove();
        System.out.println("[selftest] management commands: registered=" + mgmtRegistered + "/" + mgmtNames.length
                + " gmSyntax=" + gmSyntax + " denyOpBanStop=" + mgmtDenyOp + "," + mgmtDenyBan + "," + mgmtDenyStop
                + " denyRank=" + mgmtDenyRank
                + " rankOp=" + mgmtRankOp + " normalPlayer=" + mgmtNormalPlayer
                + " offlineUuid=" + mgmtOfflineUuid + " uuidFix=" + mgmtUuidFix
                + " opByName=" + mgmtOpByName + "," + mgmtOpByNameCleared + " op=" + mgmtOp
                + " gamemode=" + mgmtGmSelf + "," + mgmtGmTarget + " give=" + mgmtGive + "(" + mgmtDiamonds + ")"
                + " tp=" + mgmtTpOk + " time=" + mgmtTime + " weather=" + mgmtWeather
                + " difficulty=" + mgmtDiff + " gamerule=" + mgmtRule + " heal=" + mgmtHeal + " feed=" + mgmtFeed
                + " fly=" + mgmtFly + " speed=" + mgmtSpeed + " spawnpoint=" + mgmtSpawn + " xp=" + mgmtXp
                + " kick=" + mgmtKick + " kill=" + mgmtKill + " ban=" + mgmtBan + "," + mgmtPardon
                + " whitelist=" + mgmtWl + " list=" + mgmtList + " say=" + mgmtSay + " tell=" + mgmtTell
                + " seed=" + mgmtSeed + " tps=" + mgmtTps + " plugins=" + mgmtPlugins + " help=" + mgmtHelp
                + " saveAll=" + mgmtSave + " worldspawn=" + mgmtWorldSpawn + " deop=" + mgmtDeop
                + " (expect all true, 33/33)");

        // spark profiler: boot wiring, /spark command registration and a health report through the platform
        boolean sparkEnabled = net.h2020.spark.Spark.isEnabled();
        boolean sparkCmd = mcm.commandExists("spark");
        boolean sparkRoot = mcm.execute(mconsole, "spark").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        boolean sparkHealthCmd = mcm.execute(mconsole, "spark health").getType()
                == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
        java.util.List<String> sparkOut = new java.util.concurrent.CopyOnWriteArrayList<String>();
        me.lucko.spark.common.command.sender.AbstractCommandSender<net.minestom.server.command.CommandSender> sparkCap =
                new me.lucko.spark.common.command.sender.AbstractCommandSender<net.minestom.server.command.CommandSender>(mconsole) {
                    @Override protected Object getObjectForComparison() { return sparkOut; }
                    @Override public String getName() { return "Console"; }
                    @Override public java.util.UUID getUniqueId() { return null; }
                    @Override public void sendMessage(net.kyori.adventure.text.Component message) {
                        sparkOut.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                                .plainText().serialize(message));
                    }
                    @Override public boolean hasPermission(String permission) { return true; }
                };
        boolean sparkHealth = false;
        try {
            net.h2020.spark.Spark.platform().executeCommand(sparkCap, new String[]{"health"})
                    .get(20, java.util.concurrent.TimeUnit.SECONDS);
            String sparkReport = String.join("\n", sparkOut);
            sparkHealth = sparkReport.contains("TPS") && sparkReport.contains("CPU usage");
        } catch (Throwable t) {
            sparkOut.add("error: " + t);
        }
        java.util.List<String> sparkCompletions =
                net.h2020.spark.Spark.platform().tabCompleteCommand(sparkCap, new String[0]);
        boolean sparkModules = sparkCompletions.contains("profiler") && sparkCompletions.contains("healthreport")
                && sparkCompletions.contains("tickmonitor");
        boolean sparkProfiler = false;
        try {
            sparkOut.clear();
            net.h2020.spark.Spark.platform().executeCommand(sparkCap, new String[]{"profiler", "start"})
                    .get(20, java.util.concurrent.TimeUnit.SECONDS);
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                String prof = String.join("\n", sparkOut);
                if (prof.contains("now running") || prof.contains("Profiler")) { sparkProfiler = true; break; }
                Thread.sleep(50);
            }
            net.h2020.spark.Spark.platform().executeCommand(sparkCap, new String[]{"profiler", "cancel"})
                    .get(20, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Throwable t) {
            sparkOut.add("profiler error: " + t);
        }
        System.out.println("[selftest] spark: enabled=" + sparkEnabled + " registered=" + sparkCmd
                + " root=" + sparkRoot + " healthCmd=" + sparkHealthCmd + " health=" + sparkHealth
                + " modules=" + sparkModules + "(" + sparkCompletions + ") profiler=" + sparkProfiler
                + " lines=" + sparkOut.size() + " (expect all true)");

        // config surface: bundled defaults are copied and every Spigot section is read, reloaded and applied
        {
            String oldCfgProp = System.getProperty("lattice.config");
            java.nio.file.Path cfgDir = java.nio.file.Path.of("run",
                    "selftest-config-" + java.util.UUID.randomUUID());
            java.nio.file.Path tmpCfg = cfgDir.resolve("config.yml");
            int mapsBefore = catalog.size();
            boolean configOk = false;
            boolean configRestored = false;
            net.h2020.minestom.LatticeConfig.Config defaults = net.h2020.minestom.LatticeConfig.get();
            boolean bundledDefaults = defaults.date.equals("07/14/20") && defaults.lobbyBots == 0 && !defaults.fillFull
                    && defaults.defaultRank == net.h2020.minestom.Rank.MVP_PLUS && defaults.lobbyCount == 12;
            try {
                java.nio.file.Files.createDirectories(cfgDir);
                java.nio.file.Files.writeString(tmpCfg,
                        "maps:\n"
                        + "  disabled-tags: [lobby]\n"
                        + "  main-lobby-world: test_hub\n"
                        + "core:\n"
                        + "  date: \"01/02/03\"\n"
                        + "  default-rank: VIP\n"
                        + "  default-plus-color: BLUE\n"
                        + "  default-level: 12\n"
                        + "  tab:\n"
                        + "    header: \"&aHeader\"\n"
                        + "    footer: \"&bFooter\"\n"
                        + "  lobby-number: 4\n"
                        + "  lobby-count: 5\n"
                        + "  lobby-bots: 7\n"
                        + "  fake-player-counts: true\n"
                        + "  background-games: 2\n"
                        + "  background-types: [solo_normal]\n"
                        + "  bot-fill:\n"
                        + "    enabled: false\n"
                        + "    min-seconds: 5\n"
                        + "    max-seconds: 9\n"
                        + "    speed: 2.5\n"
                        + "    cheater-percent: 35\n"
                        + "    cheat-types: [REACH, KILLAURA]\n"
                        + "  bot-churn:\n"
                        + "    requeue-chance: 0.11\n"
                        + "    lobby-chance: 0.22\n"
                        + "    leave-after-elimination: 0.33\n"
                        + "  npc-skins:\n"
                        + "    bedwars: \"TestSkin\"\n"
                        + "    skywars: \"OtherSkin\"\n"
                        + "  npc-positions:\n"
                        + "    skywars:\n"
                        + "      x: 4\n"
                        + "      y: 70\n"
                        + "      z: -2\n"
                        + "      yaw: 45\n"
                        + "  op-local-players: false\n"
                        + "  simulated-ping: true\n"
                        + "bots:\n"
                        + "  average-skill: 0.42\n"
                        + "  perceived-latency: false\n"
                        + "  combat-block-play: false\n"
                        + "  fireball-play: false\n"
                        + "  bed-raid: false\n"
                        + "  diagonal-stance: true\n"
                        + "bedwars:\n"
                        + "  min-players: 3\n"
                        + "  countdown: 7\n"
                        + "  full-countdown: 4\n"
                        + "  respawn-seconds: 2\n"
                        + "  island-radius: 9\n"
                        + "skywars:\n"
                        + "  min-players:\n"
                        + "    solo_normal: 3\n"
                        + "    solo_insane: 4\n"
                        + "watchdog:\n"
                        + "  probe: true\n");
                java.nio.file.Files.writeString(cfgDir.resolve("network.yml"),
                        "brand:\n"
                        + "  name: \"TEST.NET\"\n"
                        + "  tab-header: \"&cTH\"\n"
                        + "  tab-footer: \"&cTF\"\n"
                        + "  motd: \"&eMOTD-HERE\"\n"
                        + "  fake-player-counts: true\n"
                        + "  lobby-number: 6\n"
                        + "families:\n"
                        + "  BEDWARS:\n"
                        + "    display: \"BW TEST\"\n");
                java.nio.file.Files.writeString(cfgDir.resolve("messages.yml"),
                        "api:\n  playagain:\n    you-are-already-in: \"&cNOPE\"\n");
                java.nio.file.Files.writeString(cfgDir.resolve("sidebar.yml"),
                        "boards:\n"
                        + "  main:\n"
                        + "    enabled: true\n"
                        + "    title: \"&aCUSTOM\"\n"
                        + "    lines:\n"
                        + "      - \"Hello %rank%\"\n"
                        + "  bedwars-waiting:\n"
                        + "    enabled: true\n"
                        + "    title: \"&aBWWAIT\"\n"
                        + "    lines:\n"
                        + "      - \"Custom %map% %id%\"\n"
                        + "  bedwars-playing:\n"
                        + "    enabled: true\n"
                        + "    title: \"&aBWPLAY\"\n"
                        + "    lines:\n"
                        + "      - \"Custom %map% %id%\"\n");
                java.nio.file.Files.writeString(cfgDir.resolve("menus.yml"),
                        "bedwars_eight_one:\n"
                        + "  name: \"&dCustom Solo\"\n"
                        + "  subtitle: \"CS\"\n"
                        + "  description: \"custom desc\"\n"
                        + "  order: 99\n");
                System.setProperty("lattice.config", tmpCfg.toString());
                net.h2020.minestom.LatticeConfig.reload();
                net.h2020.minestom.LobbySidebar.applyConfig();

                net.h2020.minestom.LatticeConfig.Config c = net.h2020.minestom.LatticeConfig.get();
                boolean coreOk = c.date.equals("01/02/03")
                        && c.defaultRank == net.h2020.minestom.Rank.VIP
                        && c.defaultPlusColor.equals("BLUE") && c.defaultLevel == 12
                        && c.tabHeader.equals("\u00a7cTH") && c.tabFooter.equals("\u00a7cTF")
                        && c.lobbyNumber == 6 && c.lobbyCount == 5 && c.lobbyBots == 7
                        && c.fakePlayerCounts
                        && c.backgroundGames == 2 && c.backgroundTypes.equals(java.util.List.of("solo_normal"))
                        && !c.botFillEnabled && c.fillMinSeconds == 5 && c.fillMaxSeconds == 9
                        && c.fillSpeed == 2.5 && c.cheaterPercent == 35
                        && c.cheatTypes.equals(java.util.List.of("REACH", "KILLAURA"))
                        && c.requeueChance == 0.11 && c.lobbyChance == 0.22 && c.leaveAfterElimination == 0.33
                        && "TestSkin".equals(c.npcSkins.get("bedwars"))
                        && "OtherSkin".equals(c.npcSkins.get("skywars"))
                        && c.npcPosition("skywars", "swofty_lobby_skywars") != null
                        && c.npcPosition("skywars", "swofty_lobby_skywars")[0] == 4
                        && !c.opLocalPlayers && c.simulatedPing
                        && c.networkName.equals("TEST.NET") && c.motd.equals("&eMOTD-HERE")
                        && c.averageSkill == 0.42 && !c.perceivedLatency && !c.combatBlockPlay
                        && !c.fireballPlay && !c.bedRaid && c.diagonalStance
                        && c.bwCountdown == 7 && c.bwFullCountdown == 4 && c.bwRespawnSeconds == 2
                        && c.bwIslandRadius == 9 && c.bwMinPlayers == 3
                        && c.skywarsMinPlayers("solo_normal", 2) == 3
                        && c.skywarsMinPlayers("solo_insane", 2) == 4
                        && c.mainLobbyWorld.equals("test_hub") && c.disabledTags.contains("lobby")
                        && Boolean.TRUE.equals(c.watchdog.get("probe"));
                boolean mapsOk = catalog.size() < mapsBefore && catalog.lobbyChoices("BEDWARS").isEmpty();
                boolean appliedOk = net.h2020.minestom.BedwarsSettings.get().countdown == 7
                        && net.h2020.minestom.BedwarsSettings.get().islandRadius == 9
                        && net.h2020.minestom.BotQueueFiller.enabled() == false
                        && net.h2020.minestom.BotQueueFiller.fillSpeed() == 2.5
                        && net.h2020.minestom.BotQueueFiller.cheatTypes().size() == 2
                        && net.h2020.minestom.BotQueueFiller.backgroundTarget() == 2
                        && net.h2020.minestom.LobbyBots.target() == 7
                        && net.h2020.minestom.PingSimulator.enabled()
                        && net.h2020.minestom.MinecraftServerPlayers.network() >= 90000
                        && net.h2020.minestom.BotsModule.settings() != null
                        && Math.abs(net.h2020.minestom.BotsModule.settings().averageSkill - 0.42) < 1e-9
                        && !net.h2020.minestom.ai.combat.CombatTuning.blockPlay
                        && !net.h2020.minestom.ai.perception.LagView.enabled
                        && net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance;
                boolean apiOk = net.h2020.api.core.Messages.get("api.playagain.you-are-already-in").equals("\u00a7cNOPE")
                        && net.h2020.api.game.Families.of(net.h2020.api.game.GameFamily.BEDWARS)
                                .displayName.equals("BW TEST")
                        && net.h2020.api.game.GameModes.display(net.h2020.api.game.GameType.BEDWARS_SOLO)
                                .name.equals("\u00a7dCustom Solo")
                        && net.h2020.minestom.GameModes.menuName(net.h2020.minestom.GameModes.byId(
                                "bedwars_eight_one")).equals("&dCustom Solo");

                net.h2020.minestom.LobbySidebar.applyConfig();
                net.h2020.minestom.LatticeConfig.Board mainBoard = net.h2020.minestom.LatticeConfig.get().board("main");
                boolean sidebarOk = mainBoard != null && mainBoard.custom && mainBoard.enabled
                        && mainBoard.renderTitle(new java.util.LinkedHashMap<>()).equals("\u00a7aCUSTOM")
                        && net.h2020.minestom.LobbySidebar.lines(1).get(0).startsWith("Hello ")
                        && net.h2020.minestom.BedwarsScoreboard.lines(game).get(0).startsWith("Custom ")
                        && net.h2020.minestom.LatticeConfig.get().board("bedwars-waiting").custom;
                boolean profilesOk = false;
                CaptureConnection cfgCap = new CaptureConnection();
                net.minestom.server.entity.Player cfgPlayer = new net.minestom.server.entity.Player(cfgCap,
                        new net.minestom.server.network.player.GameProfile(java.util.UUID.randomUUID(), "CfgPlayer"));
                cfgPlayer.setInstance(Lobby.instance(), Lobby.spawn()).join();
                net.h2020.minestom.Profiles.Profile cfgProfile = net.h2020.minestom.Profiles.get(cfgPlayer);
                profilesOk = cfgProfile.rank == net.h2020.minestom.Rank.VIP
                        && "BLUE".equals(cfgProfile.plusColor) && cfgProfile.networkLevel == 12
                        && cfgProfile.lobbyNumber == 6;
                cfgCap.packets.clear();
                net.h2020.minestom.LobbySidebar.show(cfgPlayer);
                boolean tabOk = hasPacket(cfgCap,
                        net.minestom.server.network.packet.server.play.PlayerListHeaderAndFooterPacket.class);
                net.h2020.minestom.LobbySidebar.hide(cfgPlayer);
                boolean lobbyMenuOk = false;
                try {
                    net.h2020.minestom.LobbyMenus.openLobbySelector(cfgPlayer);
                    net.minestom.server.inventory.AbstractInventory oi = cfgPlayer.getOpenInventory();
                    if (oi instanceof net.minestom.server.inventory.Inventory li) {
                        lobbyMenuOk = li.getItemStack(11).material() == net.minestom.server.item.Material.QUARTZ_BLOCK
                                && li.getItemStack(10).material() == net.minestom.server.item.Material.QUARTZ_BLOCK;
                        cfgPlayer.closeInventory();
                    }
                } catch (Throwable ignored) { }
                boolean reloadCmd = cm.execute(console, "lattice reload").getType()
                        == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                        && cm.execute(console, "h2020 reload").getType()
                        == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
                boolean localOpOk = net.h2020.minestom.ManagementCommands.isLoopback(
                                new java.net.InetSocketAddress("127.0.0.1", 0))
                        && !net.h2020.minestom.ManagementCommands.isLoopback(
                                new java.net.InetSocketAddress("8.8.8.8", 0));
                cfgProfile.real = false;
                cfgPlayer.remove();
                configOk = bundledDefaults && coreOk && mapsOk && appliedOk && apiOk && sidebarOk
                        && profilesOk && tabOk && reloadCmd && localOpOk;
                System.out.println("[selftest] config overrides: defaults=" + bundledDefaults
                        + " core=" + coreOk + " maps=" + mapsOk + " applied=" + appliedOk + " api=" + apiOk
                        + " sidebar=" + sidebarOk + " profiles=" + profilesOk + " tab=" + tabOk
                        + " lobbyMenu=" + lobbyMenuOk + " reloadCmd=" + reloadCmd
                        + " localOp=" + localOpOk + " (expect all true)");
            } catch (Throwable t) {
                System.out.println("[selftest] config overrides: false (" + t + ")");
                t.printStackTrace();
            } finally {
                if (oldCfgProp == null) System.clearProperty("lattice.config");
                else System.setProperty("lattice.config", oldCfgProp);
                net.h2020.minestom.LatticeConfig.reload();
                net.h2020.minestom.LobbySidebar.applyConfig();
                try {
                    if (java.nio.file.Files.isDirectory(cfgDir)) {
                        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(cfgDir)) {
                            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                                try { java.nio.file.Files.deleteIfExists(p); } catch (Throwable ignored) { }
                            });
                        }
                    }
                } catch (Throwable ignored) { }
                net.h2020.minestom.LatticeConfig.Config r = net.h2020.minestom.LatticeConfig.get();
                configRestored = !r.fakePlayerCounts && r.lobbyBots == 0
                        && !net.h2020.minestom.PingSimulator.enabled()
                        && net.h2020.minestom.BotQueueFiller.enabled()
                        && net.h2020.minestom.BedwarsSettings.get().countdown == 20;
                System.out.println("[selftest] config restore: " + configRestored
                        + " date=" + r.date + " lobbyBots=" + r.lobbyBots
                        + " ping=" + net.h2020.minestom.PingSimulator.enabled()
                        + " botFill=" + net.h2020.minestom.BotQueueFiller.enabled()
                        + " readiness=" + configOk + " (expect true)");
            }
        }

        // map editor and map-admin commands (main AdminCommand parity): schema writes, picker coordinates, hub hooks
        MapEditService editor = MapEditService.instance();
        String specMap = map.family().toLowerCase(java.util.Locale.ROOT) + "/" + map.name();
        java.nio.file.Path realMapDir = catalog.folderOf(map);
        byte[] mapYmlBackup = null;
        java.nio.file.Path schemaRoot = null;
        java.nio.file.Path schemaDir = null;
        java.nio.file.Path editorCfgDir = null;
        String savedCfgProp = System.getProperty("lattice.config");
        net.minestom.server.coordinate.Pos savedLobby = Lobby.spawn();
        Bot editBot = null;
        Bot editOp = null;
        boolean editEntered = false, editExited = false, editMenu = false, editHubMenu = false;
        boolean schemaRoundTrip = false, pickerOk = false, headOk = false, scalarOk = false, boundsOk = false;
        boolean pairOk = false, bedOk = false, removeOk = false, tagOk = false, summaryOk = false;
        boolean teamshiftSwapOk = false, teamshiftRotateOk = false, teamshiftOffsetOk = false;
        boolean setpoiCmdOk = false, setlobbySpawnOk = false, setlobbyNpcOk = false;
        boolean coordsAfterSetpoi = false;
        boolean arenaCmdOk = false, sparCmdOk = false, gensCmdOk = false, teamchestCmdOk = false;
        boolean fillCmdOk = false, maplistCmdOk = false, tagsCmdOk = false, modesCmdOk = false;
        boolean editSelftestCmd = false, editLeaveCmd = false;
        try {
            if (realMapDir != null && java.nio.file.Files.isRegularFile(realMapDir.resolve("map.yml")))
                mapYmlBackup = java.nio.file.Files.readAllBytes(realMapDir.resolve("map.yml"));
            if (editor == null) throw new IllegalStateException("no MapEditService instance");
            // 1. schema round-trip on a copy of the map: points, scalar, bounds, pair, bed, generators, tags
            schemaRoot = java.nio.file.Files.createTempDirectory("lattice-mapedit-");
            schemaDir = schemaRoot.resolve(map.family().toLowerCase(java.util.Locale.ROOT))
                    .resolve(map.name());
            java.nio.file.Files.createDirectories(schemaDir);
            if (realMapDir != null)
                java.nio.file.Files.copy(realMapDir.resolve("map.yml"), schemaDir.resolve("map.yml"));
            MapCatalog schemaCat = new MapCatalog(schemaRoot);
            editBot = new Bot("MapEditorBot");
            editBot.spawn(Lobby.instance(), Lobby.spawn());
            net.minestom.server.coordinate.Pos stand = new net.minestom.server.coordinate.Pos(10.5, 70.0, -4.5, 90f, 0f);
            editBot.entity().teleport(stand).join();
            MapEditor.Point editPicked = MapEditService.picker(editBot.entity());
            pickerOk = Math.abs(editPicked.x() - 10.5) < 1e-9 && Math.abs(editPicked.y() - 70.0) < 1e-9
                    && Math.abs(editPicked.z() + 4.5) < 1e-9 && Math.abs(editPicked.yaw() - 90f) < 1e-6;
            MapEditor.setPoint(schemaDir, "team.red.spawn", editPicked.x(), editPicked.y(), editPicked.z(), editPicked.yaw(), false);
            MapEditor.setPoint(schemaDir, "team.red.bed", editPicked.x(), editPicked.y(), editPicked.z(), 45f, true);
            schemaCat.reload();
            MapInfo afterPoint = schemaCat.resolve(map.name());
            double[] redSpawn = afterPoint == null ? null : afterPoint.point("team.red.spawn");
            schemaRoundTrip = redSpawn != null && Math.abs(redSpawn[0] - 10.5) < 1e-9
                    && Math.abs(redSpawn[1] - 70.0) < 1e-9 && Math.abs(redSpawn[2] + 4.5) < 1e-9
                    && Math.abs(redSpawn[3] - 90.0) < 1e-9;
            java.util.List<double[]> bed = afterPoint == null ? null : afterPoint.pointsOf("team.red.bed");
            headOk = bed != null && bed.size() == 2
                    && Math.abs(bed.get(0)[0] - 10.5) < 1e-9 && Math.abs(bed.get(1)[0] - 10.5) < 1e-9
                    && Math.abs(bed.get(1)[2] - (-4.5 - 1)) < 1e-9
                    && Math.abs(bed.get(1)[3] - 45.0) < 1e-9;
            scalarOk = MapEditor.setScalar(schemaDir, "build-limit", "123")
                    && MapEditor.setScalar(schemaDir, "build-floor", "42");
            boundsOk = MapEditor.setBounds(schemaDir, 1, 2, 3, true);
            pairOk = MapEditor.setPair(schemaDir, "team.blue.base",
                    new MapEditor.Point(0.5, 60, 0.5, 0f), new MapEditor.Point(10.5, 80, 10.5, 0f));
            bedOk = MapEditor.setBed(schemaDir, "team.blue.bed", 5, 66, 5, "east", false);
            MapEditor.writePoint(schemaDir, "gen.test", 1, 2, 3, 0f, false, -2);
            MapEditor.writePoint(schemaDir, "gen.test", 4, 5, 6, 0f, false, -2);
            boolean twoGens = MapEditor.readPoints(schemaDir).get("gen.test").size() == 2;
            boolean removed = MapEditor.removePoint(schemaDir, "gen.test", 0);
            removeOk = twoGens && removed && MapEditor.readPoints(schemaDir).get("gen.test").size() == 1;
            MapEditor.writeTags(schemaDir, java.util.Arrays.asList("dreams", "seasonal"));
            schemaCat.reload();
            MapInfo afterAll = schemaCat.resolve(map.name());
            summaryOk = afterAll != null && afterAll.buildLimit() == 123 && afterAll.buildFloor() == 42
                    && afterAll.boundsMax() != null && afterAll.boundsMax()[0] == 1
                    && afterAll.pointsOf("team.blue.base").size() == 2
                    && afterAll.pointsOf("team.blue.bed").size() == 2
                    && afterAll.pointsOf("gen.test").size() == 1;
            tagOk = afterAll != null && afterAll.tags().contains("dreams") && afterAll.tags().contains("seasonal")
                    && schemaCat.tagSummary().get("dreams")[0] == 1;

            // 2. teamshift on the copy: swap red/blue, rotate, offset
            MapEditor.Point oldRed = MapEditor.readPoints(schemaDir).get("team.red.spawn").get(0);
            MapEditor.Point oldBlue = MapEditor.readPoints(schemaDir).get("team.blue.spawn").get(0);
            MapAdmin.teamshift(console, new String[]{map.name(), "swap", "red", "blue"}, schemaCat, null);
            MapEditor.Point newRed = MapEditor.readPoints(schemaDir).get("team.red.spawn").get(0);
            MapEditor.Point newBlue = MapEditor.readPoints(schemaDir).get("team.blue.spawn").get(0);
            teamshiftSwapOk = near(newRed, oldBlue) && near(newBlue, oldRed);
            MapAdmin.teamshift(console, new String[]{map.name(), "rotate", "2"}, schemaCat, null);
            MapEditor.Point rotated = MapEditor.readPoints(schemaDir).get("team.red.spawn").get(0);
            teamshiftRotateOk = rotated != null && !near(rotated, newRed);
            MapAdmin.teamshift(console, new String[]{map.name(), "offset", "red", "2", "0", "-3"}, schemaCat, null);
            MapEditor.Point offset = MapEditor.readPoints(schemaDir).get("team.red.spawn").get(0);
            teamshiftOffsetOk = offset != null && near(offset, new MapEditor.Point(
                    rotated.x() + 2, rotated.y(), rotated.z() - 3, rotated.yaw()));
            // maptag on the copy
            MapAdmin.maptag(console, new String[]{map.name(), "dreams,seasonal"}, schemaCat);
            schemaCat.reload();
            tagOk = tagOk && schemaCat.resolve(map.name()) != null
                    && schemaCat.resolve(map.name()).tags().contains("seasonal");
            MapAdmin.maptag(console, new String[]{map.name(), "-"}, schemaCat);
            schemaCat.reload();
            tagOk = tagOk && schemaCat.resolve(map.name()).tags().isEmpty();

            // 3. editor menu selftest + hub pages
            String menuLine = editor.selftest(map.name());
            editMenu = menuLine.contains("deadItems=0") && menuLine.contains("orphanActions=0")
                    && menuLine.contains("fastallItem=") && !menuLine.contains("fastallItem=NONE");
            String hubLine = editor.selftest("main");
            editHubMenu = hubLine.startsWith("Lobby editor pages for main:");

            // 4. /lattice edit enters and exits the editor on a real player
            editOp = new Bot("MapOpBot");
            editOp.spawn(Lobby.instance(), Lobby.spawn());
            editOp.entity().setPermissionLevel(4);
            editSelftestCmd = cm.execute(console, "lattice edit " + specMap + " selftest").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            editEntered = cm.execute(editOp.entity(), "lattice edit " + specMap).getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            boolean inEditor = editor.inSession(editOp.entity()) && editor.sessionCount() >= 1
                    && editOp.entity().getInstance() != Lobby.instance()
                    && editOp.entity().getGameMode() == net.minestom.server.entity.GameMode.CREATIVE
                    && editOp.entity().isFlying()
                    && editOp.entity().getInventory().getItemStack(0).material() == net.minestom.server.item.Material.BOOK
                    && editOp.entity().getInventory().getItemStack(1).material() == net.minestom.server.item.Material.BLAZE_ROD
                    && editOp.entity().getInventory().getItemStack(7).material() == net.minestom.server.item.Material.PAPER
                    && editOp.entity().getInventory().getItemStack(8).material() == net.minestom.server.item.Material.COMPASS;
            editLeaveCmd = cm.execute(editOp.entity(), "lattice edit leave").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            editExited = editLeaveCmd && !editor.inSession(editOp.entity())
                    && waitInstance(editOp.entity(), Lobby.instance(), 1000)
                    && editOp.entity().getGameMode() == net.minestom.server.entity.GameMode.SURVIVAL;
            System.out.println("[selftest] map editor open/leave: entered=" + editEntered + " inEditor=" + inEditor
                    + " left=" + editLeaveCmd + " exited=" + editExited + " selftestCmd=" + editSelftestCmd
                    + " (expect all true)");

            // 5. /lattice setpoi from a standing player: position and head yaw written, round-trip through MapCatalog
            editOp.entity().teleport(new net.minestom.server.coordinate.Pos(11.25, 70.0, -7.5, 90f, 0f)).join();
            boolean setpoiExec = cm.execute(editOp.entity(), "lattice setpoi " + specMap + " team.red.spawn").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            MapInfo afterSetpoi = catalog.resolve(specMap);
            double[] sp2 = afterSetpoi == null ? null : afterSetpoi.point("team.red.spawn");
            coordsAfterSetpoi = sp2 != null && Math.abs(sp2[0] - 11.25) < 1e-9
                    && Math.abs(sp2[1] - 70.0) < 1e-9 && Math.abs(sp2[2] + 7.5) < 1e-9
                    && Math.abs(sp2[3] - 90.0) < 1e-9;
            setpoiCmdOk = setpoiExec && coordsAfterSetpoi;
            if (realMapDir != null && mapYmlBackup != null) {
                java.nio.file.Files.write(realMapDir.resolve("map.yml"), mapYmlBackup);
                catalog.reload();
            }

            // 6. /lattice setlobby spawn and npc against a temp config (backed up/restored)
            editorCfgDir = java.nio.file.Files.createTempDirectory("lattice-editor-cfg-");
            java.nio.file.Path editorCfg = editorCfgDir.resolve("config.yml");
            java.nio.file.Files.writeString(editorCfg,
                    "maps:\n  main-lobby-world: swofty_lobby_main\ncore:\n  date: 07/14/20\n");
            System.setProperty("lattice.config", editorCfg.toString());
            LatticeConfig.reload();
            editOp.entity().teleport(new net.minestom.server.coordinate.Pos(5.5, 70.0, 6.5, 180f, 0f)).join();
            boolean lobbyCmd = cm.execute(editOp.entity(), "lattice setlobby spawn").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            net.minestom.server.coordinate.Pos spAfter = Lobby.spawn();
            setlobbySpawnOk = lobbyCmd && spAfter != null
                    && Math.abs(spAfter.x() - 5.5) < 1e-6 && Math.abs(spAfter.y() - 70.0) < 1e-6
                    && Math.abs(spAfter.z() - 6.5) < 1e-6 && Math.round(spAfter.yaw()) == 180
                    && Lobby.savedSpawn() != null;
            net.h2020.minestom.LobbyNpcs mainNpcs = Lobby.npcsFor(Lobby.MAIN);
            net.minestom.server.coordinate.Pos oldNpc = mainNpcs == null ? null : mainNpcs.positions().get("bedwars");
            boolean npcCmd = cm.execute(editOp.entity(), "lattice setlobby npc bedwars").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            net.minestom.server.coordinate.Pos newNpc = mainNpcs == null ? null : mainNpcs.positions().get("bedwars");
            double[] cfgNpc = LatticeConfig.get().npcPosition("bedwars", Lobby.spawnKey(Lobby.MAIN));
            setlobbyNpcOk = npcCmd && newNpc != null
                    && Math.abs(newNpc.x() - 5.5) < 0.05 && Math.abs(newNpc.z() - 6.5) < 0.05
                    && cfgNpc != null && Math.abs(cfgNpc[0] - 5.5) < 0.05;
            if (mainNpcs != null && oldNpc != null) mainNpcs.move("bedwars", oldNpc);
            if (savedCfgProp == null) System.clearProperty("lattice.config");
            else System.setProperty("lattice.config", savedCfgProp);
            LatticeConfig.reload();
            Lobby.setSpawn(savedLobby);

            // 7. /lattice arena, spar, gens, teamchest, fill, maplist, tags, modes
            arenaCmdOk = cm.execute(console, "lattice arena status").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && cm.execute(console, "lattice arena bot MapOpBot").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && net.h2020.minestom.PvpArena.isArena(editOp.entity().getInstance())
                    && cm.execute(console, "lattice arena reset").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && cm.execute(console, "lattice arena bot MapOpBot").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && cm.execute(console, "lattice arena status").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            sparCmdOk = cm.execute(console, "lattice spar off").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && !net.h2020.api.core.DemoFlags.sparMode
                    && cm.execute(console, "lattice spar").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && net.h2020.api.core.DemoFlags.sparMode
                    && cm.execute(console, "lattice spar off").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            gensCmdOk = cm.execute(console, "lattice gens").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            teamchestCmdOk = cm.execute(console, "lattice teamchest").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            maplistCmdOk = cm.execute(console, "lattice maplist bedwars_eight_one").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            tagsCmdOk = cm.execute(console, "lattice tags").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            modesCmdOk = cm.execute(console, "lattice modes").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && cm.execute(console, "h2020 edit").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && cm.execute(console, "h2020 tags").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS
                    && cm.execute(console, "h2020 teamshift").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            java.util.Set<String> idsBeforeFill = new java.util.HashSet<String>();
            Games reg = Games.current();
            if (reg != null) for (Object o : reg.all())
                if (o instanceof LatticeGame lg) idsBeforeFill.add(lg.gameId());
            fillCmdOk = cm.execute(console, "lattice fill bedwars_eight_one 1").getType()
                    == net.minestom.server.command.builder.CommandResult.Type.SUCCESS;
            if (reg != null) for (Object o : new java.util.ArrayList<Object>(reg.all())) {
                if (o instanceof LatticeGame lg && !idsBeforeFill.contains(lg.gameId())) {
                    cm.execute(console, "h2020 end " + lg.gameId());
                }
            }
        } catch (Throwable t) {
            System.out.println("[selftest] map editor failed: " + t);
            t.printStackTrace();
        } finally {
            if (realMapDir != null && mapYmlBackup != null) {
                try {
                    java.nio.file.Files.write(realMapDir.resolve("map.yml"), mapYmlBackup);
                    catalog.reload();
                } catch (Throwable ignored) { }
            }
            if (editBot != null) editBot.remove();
            if (editOp != null) {
                if (editor != null && editor.inSession(editOp.entity())) editor.leave(editOp.entity());
                editOp.remove();
            }
            if (savedCfgProp != null) System.setProperty("lattice.config", savedCfgProp);
            else System.clearProperty("lattice.config");
            try { LatticeConfig.reload(); } catch (Throwable ignored) { }
            Lobby.setSpawn(savedLobby);
            if (schemaRoot != null) try (java.util.stream.Stream<java.nio.file.Path> w = java.nio.file.Files.walk(schemaRoot)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { java.nio.file.Files.deleteIfExists(p); } catch (Throwable ignored) { } });
            } catch (Throwable ignored) { }
            if (editorCfgDir != null) try (java.util.stream.Stream<java.nio.file.Path> w = java.nio.file.Files.walk(editorCfgDir)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { java.nio.file.Files.deleteIfExists(p); } catch (Throwable ignored) { } });
            } catch (Throwable ignored) { }
        }
        System.out.println("[selftest] map editor schema: roundTrip=" + schemaRoundTrip + " picker=" + pickerOk
                + " headYaw=" + headOk + " scalar=" + scalarOk + " bounds=" + boundsOk + " pair=" + pairOk
                + " bed=" + bedOk + " remove=" + removeOk + " tags=" + tagOk + " summary=" + summaryOk
                + " (expect all true)");
        System.out.println("[selftest] map editor menu: arena=" + editMenu + " hub=" + editHubMenu
                + " (expect true true)");
        System.out.println("[selftest] map admin teamshift: swap=" + teamshiftSwapOk + " rotate=" + teamshiftRotateOk
                + " offset=" + teamshiftOffsetOk + " (expect true true true)");
        System.out.println("[selftest] map admin commands: setpoi=" + setpoiCmdOk
                + " setlobbySpawn=" + setlobbySpawnOk + " setlobbyNpc=" + setlobbyNpcOk
                + " arena=" + arenaCmdOk + " spar=" + sparCmdOk + " gens=" + gensCmdOk
                + " teamchest=" + teamchestCmdOk + " fill=" + fillCmdOk + " maplist=" + maplistCmdOk
                + " tags=" + tagsCmdOk + " modesAndH2020=" + modesCmdOk + " (expect all true)");

        BatchOneSelfTest.run(catalog, cm, console);
        BatchTwoSelfTest.run(catalog);
        BatchThreeSelfTest.run(catalog, cm, console);

        // replay module: legacy id mapping, JSONL parse/verify, menu and a real playback tick against a fake player
        net.h2020.replay.ReplaySelfTest.run();

        // and once more on the real server clock: start the task and let the server tick it for a second
        int before = game.ticks();
        game.start();
        try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
        System.out.println("[selftest] scheduler ticked " + (game.ticks() - before)
                + " times in one second (server clock)");
        System.exit(0);
    }

    /** Drive one synthetic move through Polyp's fall tracker (PlayerMoveEvent is its client-move input). */
    private static void selftestMove(net.minestom.server.entity.Player p,
                                     net.minestom.server.coordinate.Pos to, boolean onGround) {
        net.minestom.server.event.EventDispatcher.call(
                new net.minestom.server.event.player.PlayerMoveEvent(p, to, onGround));
    }

    /** Drop {@code p} straight down {@code blocks} via Polyp's fall tracker, landing at its current position. */
    private static void selftestDrop(net.minestom.server.entity.Player p, double blocks) {
        net.minestom.server.coordinate.Pos base = p.getPosition();
        io.github.term4.polyp.mechanics.damage.types.fall.FallDamage.resetFallDistance(p);
        selftestMove(p, base.add(0, blocks, 0), false);
        selftestMove(p, base, false);
        selftestMove(p, base, true);
    }

    /** Click a game-menu slot on a fresh main-lobby bot and check it switched to the family lobby's spawn. */
    private static boolean gameMenuTeleports(int slot, String family) {
        Bot b = new Bot("MenuTele" + slot);
        b.spawn(Lobby.instance(), Lobby.spawn());
        LobbyMenus.openGameMenu(b.entity());
        net.minestom.server.inventory.AbstractInventory open = b.entity().getOpenInventory();
        boolean ok = open instanceof net.minestom.server.inventory.Inventory inv && LobbyMenus.isMenu(inv);
        if (ok) LobbyMenus.click(b.entity(), (net.minestom.server.inventory.Inventory) open, slot);
        net.minestom.server.instance.InstanceContainer target = Lobby.instanceFor(family);
        net.minestom.server.coordinate.Pos sp = Lobby.spawnFor(family);
        ok = ok && sp != null && waitInstance(b.entity(), target, 500)
                && b.entity().getPosition().distance(sp) < 2.0;
        b.remove();
        return ok;
    }

    private static Bot[] spawnTestPair(net.minestom.server.instance.Instance inst, String atkName, String vicName,
                                       net.minestom.server.coordinate.Pos aPos, net.minestom.server.coordinate.Pos vPos) {
        Bot atk = new Bot(atkName);
        Bot vic = new Bot(vicName);
        atk.spawn(inst, aPos);
        vic.spawn(inst, vPos);
        atk.entity().teleport(aPos).join();
        vic.entity().teleport(vPos).join();
        atk.entity().setHealth(20f);
        vic.entity().setHealth(20f);
        atk.entity().setItemInHand(net.minestom.server.entity.PlayerHand.MAIN,
                net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.IRON_SWORD));
        return new Bot[]{atk, vic};
    }

    /** Aim an attacker at the victim, wait for the aim to settle, and click once; returns the velocity Polyp wrote (b/s). */
    private static net.minestom.server.coordinate.Vec polypHit(Bot atk, Bot vic, boolean sprint) {
        atk.controller().setSprinting(sprint);
        atk.controller().aimAt(vic.player(), net.h2020.minestom.ai.api.bot.AimIntent.COMBAT);
        for (int i = 0; i < 12; i++) atk.controller().tickBody();
        if (atk.controller().targetedEntity() == null) return null;
        atk.controller().leftClick();
        return vic.entity().getVelocity();
    }

    /** Tick a bot until it lands (or maxTicks); returns {ticks, peakDy, landedFlag, dy1, dy2, ...}. */
    private static double[] measureVerticalArc(Bot victim, double startY, int maxTicks) {
        java.util.ArrayList<Double> rel = new java.util.ArrayList<>();
        double peak = 0;
        int ticks = 0;
        boolean landed = false;
        for (int i = 0; i < maxTicks; i++) {
            victim.controller().tickBody();
            ticks++;
            double dy = victim.entity().getPosition().y() - startY;
            rel.add(dy);
            if (dy > peak) peak = dy;
            if (victim.controller().onGround()) { landed = true; break; }
        }
        double[] out = new double[3 + rel.size()];
        out[0] = ticks; out[1] = peak; out[2] = landed ? 1 : 0;
        for (int i = 0; i < rel.size(); i++) out[3 + i] = rel.get(i);
        return out;
    }

    /**
     * Analytic vanilla 1.8 vertical arc: each tick zeroes |vy| &lt; 0.005, adds vy to y (clamped by ceiling then
     * floor), then applies gravity (vy - 0.08) * 0.98. Returns {ticks, peakDy, landedFlag, dy1, dy2, ...}.
     */
    private static double[] expectedVerticalArc(double startY, double v0, double floorY, double ceilingFootY,
                                                int maxTicks) {
        java.util.ArrayList<Double> rel = new java.util.ArrayList<>();
        double y = startY, vy = v0, peak = 0;
        int ticks = 0;
        boolean landed = false;
        boolean hasCeil = !Double.isNaN(ceilingFootY);
        for (int i = 0; i < maxTicks; i++) {
            if (Math.abs(vy) < 0.005) vy = 0;
            ticks++;
            double next = y + vy;
            boolean hitCeil = false;
            if (hasCeil && next > ceilingFootY) { next = ceilingFootY; hitCeil = true; }
            if (next <= floorY) {
                y = floorY;
                rel.add(y - startY);
                if (y - startY > peak) peak = y - startY;
                landed = true;
                break;
            }
            y = next;
            rel.add(y - startY);
            if (y - startY > peak) peak = y - startY;
            if (hitCeil && vy > 0) vy = 0;
            vy = (vy - 0.08) * 0.98;
        }
        double[] out = new double[3 + rel.size()];
        out[0] = ticks; out[1] = peak; out[2] = landed ? 1 : 0;
        for (int i = 0; i < rel.size(); i++) out[3 + i] = rel.get(i);
        return out;
    }

    /** Empty when the measured arc matches the expected one in length, landing flag, peak and every tick's dy. */
    private static String arcError(double[] got, double[] want, double tol) {
        if (got.length != want.length)
            return "len " + (got.length - 3) + "!=" + (want.length - 3);
        if (got[2] != want[2]) return "landed " + got[2] + "!=" + want[2];
        if (Math.abs(got[1] - want[1]) > tol)
            return String.format(java.util.Locale.ROOT, "peak %.6f!=%.6f", got[1], want[1]);
        for (int i = 3; i < got.length; i++)
            if (Math.abs(got[i] - want[i]) > tol)
                return String.format(java.util.Locale.ROOT, "tick%d %.6f!=%.6f", i - 2, got[i], want[i]);
        return "";
    }

    private static boolean vErrorEmpty(String err) { return err == null || err.isEmpty(); }

    private static boolean near(MapEditor.Point a, MapEditor.Point b) {
        if (a == null || b == null) return false;
        double dyaw = Math.abs(a.yaw() - b.yaw());
        dyaw = Math.min(dyaw, 360.0 - dyaw);
        return Math.abs(a.x() - b.x()) < 0.002 && Math.abs(a.y() - b.y()) < 0.002
                && Math.abs(a.z() - b.z()) < 0.002 && dyaw <= 7.5 + 1e-6;
    }

    private static String fmtArc(double[] arc) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 3; i < arc.length; i++) {
            if (i > 3) sb.append(',');
            sb.append(String.format(java.util.Locale.ROOT, "%.6f", arc[i]));
        }
        return sb.append(']').toString();
    }

    private static boolean waitInstance(net.minestom.server.entity.Player p,
                                        net.minestom.server.instance.Instance target, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (p.getInstance() == target) return true;
            try { Thread.sleep(10); } catch (InterruptedException ignored) { return p.getInstance() == target; }
        }
        return p.getInstance() == target;
    }

    private static boolean waitAt(net.minestom.server.entity.Player p,
                                  net.minestom.server.coordinate.Pos at, double eps, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (p.getPosition().distance(at) <= eps) return true;
            try { Thread.sleep(10); } catch (InterruptedException ignored) { return false; }
        }
        return p.getPosition().distance(at) <= eps;
    }

    /** Total amount of DroppedItemEntity nearby with the given material. */
    private static int droppedAmount(net.minestom.server.instance.Instance instance,
                                     net.minestom.server.coordinate.Pos at,
                                     net.minestom.server.item.Material material) {
        int total = 0;
        for (net.minestom.server.entity.Entity e : instance.getNearbyEntities(at, 3.0)) {
            if (e instanceof DroppedItemEntity d && !d.isRemoved()
                    && d.getItemStack().material() == material) total += d.getItemStack().amount();
        }
        return total;
    }

    private static boolean hasBlockChange(CaptureConnection conn, int x, int y, int z, int stateId) {
        for (net.minestom.server.network.packet.server.SendablePacket pkt : conn.packets) {
            if (pkt instanceof net.minestom.server.network.packet.server.play.BlockChangePacket bc
                    && bc.blockPosition().blockX() == x && bc.blockPosition().blockY() == y
                    && bc.blockPosition().blockZ() == z && bc.blockStateId() == stateId)
                return true;
        }
        return false;
    }

    private static boolean hasPacket(CaptureConnection conn, Class<?> type) {
        for (net.minestom.server.network.packet.server.SendablePacket pkt : conn.packets)
            if (type.isInstance(pkt)) return true;
        return false;
    }

    private static boolean hasSwingPacket(CaptureConnection conn, int entityId,
                                          net.minestom.server.entity.PlayerHand hand) {
        for (net.minestom.server.network.packet.server.SendablePacket raw : conn.packets) {
            net.minestom.server.network.packet.server.SendablePacket pkt = raw;
            if (pkt instanceof net.minestom.server.network.packet.server.CachedPacket cp) {
                try {
                    pkt = cp.packet(net.minestom.server.network.ConnectionState.PLAY);
                } catch (Throwable ignored) {
                    continue;
                }
            }
            if (pkt instanceof net.minestom.server.network.packet.server.play.SwingAnimationPacket sw
                    && sw.entityId() == entityId && sw.hand() == hand) return true;
        }
        return false;
    }

    private static boolean chatHas(CaptureConnection conn, String line) {
        for (net.minestom.server.network.packet.server.SendablePacket pkt : conn.packets) {
            if (pkt instanceof net.minestom.server.network.packet.server.play.SystemChatPacket sc
                    && net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                            .serialize(sc.message()).equals(line))
                return true;
        }
        return false;
    }

    /** A connection that keeps the packets sent to a test player, for the block-resync check. */
    private static final class CaptureConnection extends net.minestom.server.network.player.PlayerConnection {
        final java.util.List<net.minestom.server.network.packet.server.SendablePacket> packets =
                new java.util.concurrent.CopyOnWriteArrayList<net.minestom.server.network.packet.server.SendablePacket>();
        @Override public void sendPacket(net.minestom.server.network.packet.server.SendablePacket packet) {
            packets.add(packet);
        }
        @Override public java.net.SocketAddress getRemoteAddress() {
            return new java.net.InetSocketAddress("127.0.0.1", 0);
        }
    }

    /** Write one legacy block into a raw slime section at local (x,y,z). */
    private static void bsPut(SlimeReader.Section s, int x, int y, int z, int id, int data) {
        int i = y * 256 + z * 16 + x;
        s.blocks[i] = id;
        int idx = i >> 1, shift = (i & 1) * 4;
        s.data[idx] = (byte) ((s.data[idx] & ~(0xF << shift)) | ((data & 0xF) << shift));
    }

    /** True when a Minestom block encodes back to the expected legacy id + data. */
    private static boolean bsPacked(net.minestom.server.instance.block.Block block, int id, int data) {
        int[] got = net.h2020.api.core.LegacyIds.blockPacked(block);
        return got[0] == id && got[1] == data;
    }
}
