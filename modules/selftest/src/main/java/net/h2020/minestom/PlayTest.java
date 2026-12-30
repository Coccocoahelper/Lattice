package net.h2020.minestom;

import net.h2020.minestom.via.LegacyTestClient;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.damage.DamageType;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Whole games as a person plays them, through real 1.8 connections: join by command, start, fall into the void, buy,
 * lose the connection and come back, watch, lose, win, play again, and stand in the lobby afterwards with nothing left
 * over. {@code -Dlattice.play=bedwars,skywars,duels,practice}.
 */
final class PlayTest {

    private static int failures;
    private static MapCatalog catalog;

    private PlayTest() { }

    static boolean run(MapCatalog maps) {
        String what = System.getProperty("lattice.play");
        if (what == null || what.isBlank()) return false;
        catalog = maps;
        try {
            Path cfg = Files.createTempFile("playtest", ".yml");
            Files.writeString(cfg, "core:\n  bot-fill:\n    speed: 12\nbedwars:\n  countdown: 6\n");
            System.setProperty("lattice.config", cfg.toString());
            LatticeConfig.reload();
            Files.deleteIfExists(cfg);
            Thread.sleep(3000);
            for (String part : what.split(",")) {
                System.out.println("[play] == " + part);
                try {
                    switch (part) {
                        case "bedwars" -> bedwars();
                        case "skywars" -> lastOne("solo_normal", "SKYWARS");
                        case "skyteams" -> lastOne("teams_insane", "SKYWARS");
                        case "duels" -> { for (GameModes.Mode m : GameModes.all()) if (m.family().equals("DUELS")) lastOne(m.id(), "DUELS"); }
                        case "practice" -> practice();
                        case "challenge" -> challenge();
                        case "rights" -> rights();
                        case "replay" -> replay();
                        case "menus" -> menus();
                        case "rough" -> rough();
                        case "crowd" -> crowd();
                        case "items" -> items();
                        case "build" -> build();
                        case "enchant" -> enchant();
                        case "liquids" -> liquids();
                        case "private" -> closed();
                        case "abandoned" -> abandoned();
                        case "teams" -> { friends(); teams("teams_normal"); teams("bedwars_eight_two"); }
                        case "mates" -> { for (String mode : System.getProperty("lattice.play.mates", "teams_normal,bedwars_eight_two").split(",")) TeamMatesTest.run(mode); }
                        case "hands" -> hands();
                        case "memory" -> memory();
                        case "load" -> load();
                        default -> check(false, "unknown part " + part);
                    }
                } catch (Throwable t) {
                    failures++;
                    t.printStackTrace(System.out);
                }
            }
        } catch (Throwable t) {
            failures++;
            t.printStackTrace(System.out);
        }
        System.out.println("[play] " + (failures == 0 ? "PASSED" : "FAILED: " + failures + " checks"));
        return true;
    }

    private static void bedwars() throws Exception {
        try (LegacyTestClient w = new LegacyTestClient("PlayWatch")) {
            LegacyTestClient c = new LegacyTestClient("PlayOne");
            Player p = player("PlayOne"), watcher = player("PlayWatch");
            inLobby(c, p, "after login");
            BedwarsGame g = (BedwarsGame) join(c, p, "bedwars_eight_one");
            check(c.gameMode != 3 && !p.getInventory().getItemStack(8).isAir(), "waiting: a leave item in the last slot");
            await(() -> g.state() == BedwarsGame.State.PLAYING, 40);
            Thread.sleep(1500);
            String team = g.teamOf(p.getUuid());
            check(team != null && c.gameMode == 0 && c.health == 20f, "start: team " + team + ", mode " + c.gameMode + ", health " + c.health);
            check(near(c, g.teamSpawn(team), 3), "start: the client stands at its team's spawn");
            check(c.own.containsValue(268), "start: wooden sword in the hotbar, " + c.own);

            // the shop, bought with a click
            Pos npc = onTick(() -> { p.getInventory().addItemStack(ItemStack.of(Material.IRON_INGOT, 64)); return g.npcFor(team, BedwarsGame.NpcKind.ITEM_SHOP).getPosition(); });
            onTick(() -> { p.teleport(npc.add(1.5, 0, 0)); return null; });
            Thread.sleep(700);
            c.entity(g.npcFor(team, BedwarsGame.NpcKind.ITEM_SHOP).getEntityId(), 0);
            await(() -> c.windowId != 0, 3);
            check(c.windowId != 0 && c.window.size() > 20, "shop: opens with " + c.window.size() + " slots, " + c.windowTitle);
            c.click(19, 0, 0);
            await(() -> count(p, "WOOL") >= 16, 3);
            check(count(p, "WOOL") == 16 && count(p, "IRON_INGOT") == 60, "shop: 16 wool for 4 iron, " + count(p, "WOOL") + " wool, " + count(p, "IRON_INGOT") + " iron left");
            c.closeWindow();

            Thread.sleep(300);
            check(c.own.containsValue(35), "shop: the client has the wool in a slot " + c.own.values().stream().filter(i -> i > 0).toList());
            onTick(() -> { p.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.SPEED, 1, 60)); return null; });
            Thread.sleep(600);
            check(Math.abs(c.walkSpeed - 0.14) < 1e-6, "speed II: the client walks at " + c.walkSpeed);
            await(() -> p.getActiveEffects().isEmpty(), 5);
            Thread.sleep(300);
            check(Math.abs(c.walkSpeed - 0.1) < 1e-6, "speed over: the client walks at " + c.walkSpeed);

            // the void, with the bed still there
            stepOff(p);
            fall(c, () -> c.gameMode == 3 || g.respawning(p.getUuid()));
            check(g.respawning(p.getUuid()), "void: waits for the respawn");
            await(() -> !g.respawning(p.getUuid()), 9);
            Thread.sleep(700);
            check(c.gameMode == 0 && c.health == 20f && near(c, g.teamSpawn(team), 3) && count(p, "WOOL") == 0 && p.getGameMode() == GameMode.SURVIVAL,
                    "void: back at the spawn, mode " + c.gameMode + ", health " + c.health + ", wool " + count(p, "WOOL"));

            // somebody watches
            w.say("/spectate PlayOne");
            await(() -> watcher.getInstance() == g.instance(), 5);
            Thread.sleep(700);
            check(watcher.getInstance() == g.instance() && g.teamOf(watcher.getUuid()) == null, "spectate: in the game's world without a team");
            check(!c.players.values().stream().anyMatch(s -> s.name.equals("PlayWatch") && !s.invisible), "spectate: the player does not see the watcher");
            Player watched = watcher;
            onTick(() -> { watched.teleport(p.getPosition().add(1, 0, 0)); return null; });
            Thread.sleep(300);
            float before = p.getHealth();
            w.entity(p.getEntityId(), 1);
            Thread.sleep(300);
            check(p.getHealth() >= before, "spectate: a watcher's hit does nothing");
            w.say("/lobby");
            await(() -> Lobby.isInLobby(watcher), 5);
            Thread.sleep(600);
            inLobby(w, watcher, "after watching");

            // the connection drops and comes back
            c.close();
            await(() -> !p.isOnline(), 5);
            Thread.sleep(300);
            check(!g.eliminated(team) && g.canRejoin(p.getUuid()), "lost connection: the team keeps its place");
            Thread.sleep(1500);
            LegacyTestClient d = new LegacyTestClient("PlayOne");
            Player q = player("PlayOne");
            await(() -> d.chat.stream().anyMatch(l -> l.contains("rejoin")), 5);
            check(d.chat.stream().anyMatch(l -> l.contains("rejoin")), "login again: the rejoin line is shown");
            d.say("/rejoin");
            await(() -> q.getInstance() == g.instance(), 5);
            Thread.sleep(700);
            check(team.equals(g.teamOf(q.getUuid())) && d.gameMode == 0 && near(d, g.teamSpawn(team), 3), "rejoin: back on " + g.teamOf(q.getUuid()) + ", mode " + d.gameMode);

            // out for good
            w.say("/spectate PlayOne");
            onTick(() -> g.breakBed(team));
            stepOff(q);
            fall(d, () -> g.isOut(q.getUuid()) || g.eliminated(team));
            Thread.sleep(800);
            check(g.eliminated(team) && !q.isDead(), "final death: the team is out");
            check(q.getInstance() == g.instance() && d.health > 0, "final death: still watching the game, mode " + d.gameMode + ", health " + d.health);
            Thread.sleep(3000);
            d.say("/playagain");
            LatticeGame[] next = new LatticeGame[1];
            await(() -> (next[0] = game(q)) != null && next[0] != g, 10);
            check(next[0] != null && next[0] != g && next[0].gameModeId().equals("bedwars_eight_one"), "play again: a new game of the same mode, last line " + d.chat.getLast());
            BedwarsGame n = (BedwarsGame) next[0];
            Thread.sleep(800);
            clean(q, "waiting for the next game", false);
            await(() -> n.state() == BedwarsGame.State.PLAYING, 40);
            Thread.sleep(1000);
            String mine = n.teamOf(q.getUuid());
            check(mine != null && d.gameMode == 0 && near(d, n.teamSpawn(mine), 3), "next game: starts on " + mine);

            // and a win
            for (String t : new java.util.ArrayList<>(n.teams().keySet())) if (!t.equals(mine)) {
                onTick(() -> n.breakBed(t));
                for (java.util.UUID id : n.teamIds(t)) onTick(() -> { kill(id); return null; });
            }
            await(() -> n.state() == BedwarsGame.State.ENDING, 10);
            Thread.sleep(500);
            check(n.state() == BedwarsGame.State.ENDING && d.title.contains("VICTORY"), "win: " + n.state() + ", title " + d.title);
            await(() -> Lobby.isInLobby(q), 40);
            Thread.sleep(800);
            check(Lobby.isInLobby(q), "win: back in a lobby when it is over");
            inLobby(d, q, "after the win");
            await(() -> BotRegistry.count() == 0 || game(q) == null && onlyWatched(g), 20);
            d.close();
        }
    }

    private static boolean onlyWatched(BedwarsGame g) { return g.state() != BedwarsGame.State.WAITING; }

    /** SkyWars and Duels: the last one alive wins. */
    private static void lastOne(String mode, String family) throws Exception {
        System.out.println("[play] -- " + mode);
        try (LegacyTestClient c = new LegacyTestClient("PlayOne"); LegacyTestClient w = new LegacyTestClient("PlayWatch")) {
            Player p = player("PlayOne"), watcher = player("PlayWatch");
            inLobby(c, p, "after login");
            LatticeGame g = join(c, p, mode);
            Thread.sleep(500);
            if (!family.equals("DUELS")) clean(p, "waiting", false);
            await(() -> g.gameState().equals("PLAYING"), 50);
            Thread.sleep(1200);
            check(g.gameState().equals("PLAYING") && c.gameMode == 0 && c.health >= 20f, "start: " + g.gameState() + ", mode " + c.gameMode + ", health " + c.health);
            check(others(g, p) > 0, "start: " + others(g, p) + " others");
            // lose
            stepOff(p);
            fall(c, () -> !g.gameState().equals("PLAYING") || g.isGhost(p) || c.health <= 0 || game(p) != g);
            Thread.sleep(1000);
            if (c.health <= 0) { c.respawn(); Thread.sleep(700); }
            check(!p.isDead() && c.health > 0, "lost: not stuck on the death screen, health " + c.health + ", mode " + c.gameMode + ", " + g.gameState());
            if (g.gameState().equals("ENDING")) {
                await(() -> game(p) != g, 20);
                Thread.sleep(800);
            }
            c.say("/playagain");
            LatticeGame[] next = new LatticeGame[1];
            await(() -> (next[0] = game(p)) != null && next[0] != g, 12);
            check(next[0] != null && next[0] != g && next[0].gameModeId().equals(mode), "play again: a new game of the same mode");
            if (next[0] == null) return;
            LatticeGame n = next[0];
            Thread.sleep(500);
            if (!family.equals("DUELS")) clean(p, "waiting for the next game", false);
            await(() -> n.gameState().equals("PLAYING"), 50);
            Thread.sleep(1200);
            check(c.gameMode == 0 && c.health >= 20f, "next game: mode " + c.gameMode + ", health " + c.health);
            w.say("/spectate PlayOne");
            onTick(() -> { p.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.SPEED, 1, 2000)); p.setHealth(9f); p.setFireTicks(200); return null; });
            for (int round = 0; round < 12 && n.gameState().equals("PLAYING"); round++) {
                for (Player o : new java.util.ArrayList<>(n.instance().getPlayers())) if (o != p && !n.isGhost(o)) onTick(() -> { kill(o.getUuid()); return null; });
                Thread.sleep(1500);
            }
            check(n.gameState().equals("ENDING") || game(p) != n, "win: " + n.gameState() + ", title " + c.title);
            await(() -> Lobby.isInLobby(p), 25);
            Thread.sleep(1000);
            check(Lobby.isInLobby(p), "win: back in a lobby when it is over");
            inLobby(c, p, "after the win");
            {
                await(() -> Lobby.isInLobby(watcher), 5);
                Thread.sleep(700);
                inLobby(w, watcher, "for the watcher after the end");
            }
            // leaving in the middle
            LatticeGame m = join(c, p, mode);
            await(() -> m.gameState().equals("PLAYING"), 50);
            Thread.sleep(600);
            c.say("/lobby");
            Thread.sleep(300);
            check(game(p) == m, "leave: asks first");
            c.say("/lobby");
            await(() -> Lobby.isInLobby(p), 5);
            Thread.sleep(800);
            inLobby(c, p, "after leaving a running game");
        }
        await(() -> BotRegistry.count() == 0, 50);
        StringBuilder where = new StringBuilder();
        for (Bot b : BotRegistry.all()) {
            LatticeGame g = game(b.entity());
            where.append(' ').append(b.entity().getUsername()).append('@').append(g == null ? Lobby.familyOf(b.entity().getInstance()) : g.gameModeId() + " " + g.gameState() + " ghost " + g.isGhost(b.entity()));
        }
        check(BotRegistry.count() == 0, "no bots are left: " + BotRegistry.count() + where);
    }

    /** What a player does with their hands in Bed Wars, and what their own client is told about it. */
    /** The nearest place in the base, away from generators and shops, with {@code free} open blocks to the east of it. */
    private static Pos openFloor(Player p, BedwarsGame g, String team, int free) {
        var world = g.instance();
        Pos home = g.teamSpawn(team);
        for (int r = free > 1 ? 3 : 7; r < 22; r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
            y:
            for (int y = home.blockY() + 2; y > home.blockY() - 5; y--) {
                int x = home.blockX() + dx, z = home.blockZ() + dz;
                for (int i = 0; i <= free; i++) for (int h = 0; h < (free > 1 ? 4 : 2); h++)
                    if (!world.getBlock(x + i, y - 1, z).solid() || !world.getBlock(x + i, y + h, z).air()) continue y;
                // with room round the last block when there has to be more than one
                int side = free > 1 ? 1 : 0;
                for (int i = 1; i <= free + side; i++) for (int s = -side; s <= side; s++) for (int h = 0; h <= 3 * side; h++) {
                    var b = new net.minestom.server.coordinate.BlockVec(x + i, y + h, z + s);
                    if (!world.getBlock(b).air() || g.placeDenial(p, b, net.minestom.server.instance.block.Block.WHITE_WOOL) != null) continue y;
                }
                return new Pos(x + 0.5, y, z + 0.5);
            }
        }
        throw new IllegalStateException("no open floor");
    }

    private static int around(net.minestom.server.instance.Instance world, Pos at, int r, String part) {
        int n = 0;
        for (int x = -r; x <= r; x++) for (int y = -3; y <= 10; y++) for (int z = -r; z <= r; z++)
            if (world.getBlock(at.blockX() + x, at.blockY() + y, at.blockZ() + z).name().contains(part)) n++;
        return n;
    }

    /** The special items of the shop, each used with the packets of a 1.8 client. */
    private static void items() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            BedwarsGame g = (BedwarsGame) join(c, p, "bedwars_eight_one");
            await(() -> g.state() == BedwarsGame.State.PLAYING, 40);
            Thread.sleep(1500);
            String team = g.teamOf(p.getUuid());
            var world = g.instance();
            Pos at = openFloor(p, g, team, 3);
            int x = at.blockX(), y = at.blockY(), z = at.blockZ();
            c.hold(1);

            give(p, at, Material.WATER_BUCKET, 1);
            c.useOn(x + 2, y - 1, z, 1);
            c.use();
            await(() -> world.getBlock(x + 2, y, z).name().contains("water"), 2);
            Thread.sleep(300);
            int told = c.block(x + 2, y, z) >> 4;
            check(world.getBlock(x + 2, y, z).name().contains("water") && (told == 8 || told == 9), "water: " + world.getBlock(x + 2, y, z).name() + ", client " + told);
            check(count(p, "WATER_BUCKET") == 0 && count(p, "BUCKET") == 0, "water: the bucket is used up, " + p.getInventory().getItemStack(1).material().name());

            give(p, at, Material.SPONGE, 4);
            c.useOn(x + 1, y - 1, z, 1);
            await(() -> !world.getBlock(x + 2, y, z).name().contains("water"), 5);
            check(!world.getBlock(x + 2, y, z).name().contains("water") && count(p, "SPONGE") == 3, "sponge: takes the water, " + count(p, "SPONGE") + " left");
            await(() -> !world.getBlock(x + 1, y, z).name().contains("sponge"), 12);
            Thread.sleep(300);
            check(world.getBlock(x + 1, y, z).air() && c.block(x + 1, y, z) == 0, "sponge: goes away, " + world.getBlock(x + 1, y, z).name() + ", client " + c.block(x + 1, y, z));

            give(p, at, Material.CHEST, 2);
            int wool = around(world, at, 5, "wool"), ladder = around(world, at, 5, "ladder");
            c.useOn(x + 3, y - 1, z, 1);
            await(() -> around(world, at, 5, "ladder") >= ladder + 4, 8);
            Thread.sleep(1500);
            check(around(world, at, 5, "wool") > wool + 20 && around(world, at, 5, "ladder") >= ladder + 4 && p.getInventory().getItemStack(1).amount() == 1,
                    "tower: " + (around(world, at, 5, "wool") - wool) + " wool, " + (around(world, at, 5, "ladder") - ladder) + " ladders, " + p.getInventory().getItemStack(1).amount() + " left");

            // its blocks are blocks of a player: they can be broken again
            net.minestom.server.coordinate.BlockVec wall = new net.minestom.server.coordinate.BlockVec(x + 2, y, z);
            check(world.getBlock(wall).name().contains("wool") && g.canBreak(p, wall, world.getBlock(wall)), "tower: can be broken, " + world.getBlock(wall).name());

            Pos high = g.teamSpawn(team);
            var polyp = io.github.term4.polyp.Polyp.getInstance();
            System.out.println("[play]   known as an old client: " + (polyp.clientInfo() != null && polyp.clientInfo().isLegacy(p)));
            java.util.concurrent.atomic.AtomicInteger flown = new java.util.concurrent.atomic.AtomicInteger();
            MinecraftServer.getGlobalEventHandler().addListener(net.minestom.server.event.entity.EntitySpawnEvent.class, e -> {
                String type = e.getEntity().getEntityType().name();
                if (e.getInstance() == world && (type.contains("fireball") || type.contains("pearl"))) flown.incrementAndGet();
            });
            for (Material m : new Material[]{Material.FIRE_CHARGE, Material.ENDER_PEARL}) {
                flown.set(0);
                give(p, at.withPitch(80), m, 3);
                c.moveTo(at.x(), at.y(), at.z(), at.yaw(), 80, true);
                Thread.sleep(700);
                c.useOn(x, y - 1, z, 1);
                // a fireball counts as used on the block for the client, a pearl does not
                if (m == Material.ENDER_PEARL) c.use();
                Thread.sleep(900);
                check(flown.get() == 1 && p.getInventory().getItemStack(1).amount() == 2, "thrown at the ground: " + m.name() + ", " + flown.get()
                        + " in the air, " + p.getInventory().getItemStack(1).amount() + " left");
            }
            give(p, high, Material.IRON_GOLEM_SPAWN_EGG, 1);
            c.useOn(high.blockX(), high.blockY() - 1, high.blockZ(), 1);
            await(() -> world.getEntities().stream().anyMatch(e -> e.getEntityType() == net.minestom.server.entity.EntityType.IRON_GOLEM), 3);
            Thread.sleep(500);
            check(world.getEntities().stream().filter(e -> e.getEntityType() == net.minestom.server.entity.EntityType.IRON_GOLEM).count() == 1
                    && count(p, "SPAWN_EGG") == 0, "golem: stands there, client sees " + c.mobLabels.values());

            give(p, high.withPitch(60), Material.SNOWBALL, 1);
            c.moveTo(high.x(), high.y(), high.z(), high.yaw(), 60, true);
            c.use();
            await(() -> world.getEntities().stream().anyMatch(e -> e.getEntityType() == net.minestom.server.entity.EntityType.SILVERFISH), 3);
            check(world.getEntities().stream().anyMatch(e -> e.getEntityType() == net.minestom.server.entity.EntityType.SILVERFISH), "bedbug: crawls where the snowball lands");

            give(p, high, Material.EGG, 1);
            int laid = 0;
            float mid = (float) Math.toDegrees(Math.atan2(high.x(), -high.z()));
            StringBuilder each = new StringBuilder();
            int up = 7; // not out of a roof
            while (up > 0 && !(world.getBlock(high.add(0, up, 0)).air() && world.getBlock(high.add(0, up + 1, 0)).air() && world.getBlock(high.add(0, up + 2, 0)).air())) up--;
            Pos sky = high.add(0, up, 0);
            for (int i = 0; i < 6 && laid < 9; i++) {
                float yaw = mid + i * 60;
                // from above the houses of the base
                give(p, sky, Material.EGG, 1);
                int before = around(world, high, 24, "wool");
                c.moveTo(sky.x(), sky.y(), sky.z(), yaw, 0, true);
                c.use();
                Thread.sleep(2400);
                laid = around(world, high, 24, "wool") - before;
                each.append(' ').append(laid);
                check(p.getInventory().getItemStack(1).isAir(), "bridge egg: used up");
            }
            check(laid > 8, "bridge egg: blocks behind it, from the middle round:" + each + " on " + g.gameMap());
            // over nothing: a way to walk on
            var empty = onTick(() -> MinecraftServer.getInstanceManager().createInstanceContainer());
            for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 4; cz++) empty.loadChunk(cx, cz).join();
            onTick(() -> { p.setNoGravity(true); p.setInstance(empty, new Pos(0.5, 100, 0.5, 0, 0)); return null; });
            Thread.sleep(700);
            onTick(() -> { BridgeEggGadget.launch(p, team, null); return null; });
            Thread.sleep(2600);
            int cells = 0, end = 3;
            for (int far = 3; far < 40; far++) for (int up1 = 60; up1 < 104; up1++) if (!empty.getBlock(0, up1, far).air()) { end = far; cells++; break; }
            check(cells > 8 && end - 2 == cells, "bridge egg: a way of " + cells + " blocks with " + (end - 2 - cells) + " holes");
            onTick(() -> { p.setNoGravity(false); p.setInstance(world, high); return null; });
            Thread.sleep(700);

            give(p, high, Material.MILK_BUCKET, 1);
            c.use();
            Thread.sleep(2200);
            check(count(p, "BUCKET") == 0, "milk: drunk, " + p.getInventory().getItemStack(1).material().name() + " left in the hand");

            give(p, high, Material.COMPASS, 1);
            c.use();
            await(() -> c.windowId != 0, 2);
            check(c.windowId != 0, "compass: opens " + c.windowTitle);
            c.closeWindow();
            c.say("/lobby");
            Thread.sleep(500);
        }
    }

    private static void give(Player p, Pos at, Material m, int n) throws Exception {
        onTick(() -> { p.teleport(at); p.setHealth(20); p.getInventory().setItemStack(1, ItemStack.of(m, n)); return null; });
        Thread.sleep(500);
    }

    private static void hands() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            BedwarsGame g = (BedwarsGame) join(c, p, "bedwars_eight_one");
            await(() -> g.state() == BedwarsGame.State.PLAYING, 40);
            Thread.sleep(1500);
            String team = g.teamOf(p.getUuid());
            var world = g.instance();
            Pos at = openFloor(p, g, team, 1);
            int x = at.blockX(), y = at.blockY(), z = at.blockZ();
            onTick(() -> { p.teleport(at.withYaw(-90).withPitch(60)); p.getInventory().setItemStack(1, ItemStack.of(Material.WHITE_WOOL, 16)); return null; });
            Thread.sleep(500);
            c.hold(1);
            c.useOn(x + 1, y - 1, z, 1);
            await(() -> !world.getBlock(x + 1, y, z).air(), 2);
            Thread.sleep(200);
            check(world.getBlock(x + 1, y, z).name().contains("wool") && c.block(x + 1, y, z) >> 4 == 35 && count(p, "WHITE_WOOL") == 15,
                    "place: " + world.getBlock(x + 1, y, z).name() + ", client " + (c.block(x + 1, y, z) >> 4) + ", " + count(p, "WHITE_WOOL") + " left");
            // the own block, dug by hand
            c.dig(0, x + 1, y, z, 1);
            Thread.sleep(1400);
            c.dig(2, x + 1, y, z, 1);
            await(() -> world.getBlock(x + 1, y, z).air(), 2);
            Thread.sleep(300);
            check(world.getBlock(x + 1, y, z).air() && c.block(x + 1, y, z) == 0, "break: " + world.getBlock(x + 1, y, z).name() + ", client " + c.block(x + 1, y, z));
            c.moveTo(x + 1.5, y, z + 0.5, -90, 60, true);
            await(() -> count(p, "WHITE_WOOL") == 16, 4);
            c.moveTo(x + 0.5, y, z + 0.5, -90, 60, true);
            check(count(p, "WHITE_WOOL") == 16, "break: the wool comes back, " + count(p, "WHITE_WOOL"));
            // the map itself
            c.blocks.clear();
            var floor = world.getBlock(x + 1, y - 1, z);
            c.dig(0, x + 1, y - 1, z, 1);
            Thread.sleep(2500);
            c.dig(2, x + 1, y - 1, z, 1);
            Thread.sleep(500);
            check(world.getBlock(x + 1, y - 1, z).compare(floor) && c.block(x + 1, y - 1, z) > 0, "map block: stays " + floor.name() + ", client told " + (c.block(x + 1, y - 1, z) >> 4));
            // a place that is not allowed: the client drew the block already and has to be told
            double[] fp = g.arena().map().point("team." + team + ".generator");
            Pos forge = new Pos(fp[0], fp[1], fp[2]);
            onTick(() -> { p.teleport(forge.add(0, 1.5, 0)); return null; });
            Thread.sleep(400);
            int fx = forge.blockX(), fz = forge.blockZ(), top = forge.blockY();
            while (top > forge.blockY() - 4 && world.getBlock(fx + 1, top, fz).air()) top--;
            int fy = top;
            c.blocks.clear();
            c.hold(1);
            int had = count(p, "WHITE_WOOL");
            c.useOn(fx + 1, fy, fz, 1);
            Thread.sleep(500);
            check(world.getBlock(fx + 1, fy + 1, fz).air() && c.block(fx + 1, fy + 1, fz) == 0 && count(p, "WHITE_WOOL") == had,
                    "forge: no block there, client told " + c.block(fx + 1, fy + 1, fz) + ", " + had + " -> " + count(p, "WHITE_WOOL"));
            // chests: shift click the wool in and out
            onTick(() -> { p.teleport(at); return null; });
            Pos chest = g.teamChestPos(team);
            if (chest != null) {
                onTick(() -> { p.teleport(chest.add(0.5, 1.2, 0.5)); return null; });
                Thread.sleep(400);
                c.useOn(chest.blockX(), chest.blockY(), chest.blockZ(), 1);
                await(() -> c.windowId != 0, 3);
                Thread.sleep(200);
                check(c.windowId != 0, "chest: opens, " + c.windowTitle);
                c.click(27 + 27 + 1, 0, 1);
                await(() -> count(p, "WHITE_WOOL") == 0, 2);
                Thread.sleep(300);
                check(count(p, "WHITE_WOOL") == 0 && c.window.getOrDefault(0, -1) == 35 && c.own.getOrDefault(37, -1) == -1,
                        "chest: shift click puts the wool in, slot 0 shows " + c.window.get(0) + ", hotbar " + c.own.get(37));
                c.click(0, 0, 1);
                await(() -> count(p, "WHITE_WOOL") > 0, 2);
                Thread.sleep(300);
                check(count(p, "WHITE_WOOL") == had && c.window.getOrDefault(0, -1) == -1, "chest: and takes it out again, " + count(p, "WHITE_WOOL"));
                c.closeWindow();
                Thread.sleep(200);
            } else check(false, "chest: no team chest on this map");
            // drop and pick up, blaze rod of a fireball, pearl, TNT, apple
            onTick(() -> { p.teleport(at.withPitch(80)); p.getInventory().setItemStack(2, ItemStack.of(Material.FIRE_CHARGE, 2)); p.getInventory().setItemStack(3, ItemStack.of(Material.ENDER_PEARL, 1));
                p.getInventory().setItemStack(4, ItemStack.of(Material.TNT, 1)); p.getInventory().setItemStack(5, ItemStack.of(Material.GOLDEN_APPLE, 1)); return null; });
            Thread.sleep(400);
            check(c.own.getOrDefault(38, -1) == 385 && c.own.getOrDefault(39, -1) == 368 && c.own.getOrDefault(40, -1) == 46 && c.own.getOrDefault(41, -1) == 322,
                    "given items show up: " + c.own.get(38) + " " + c.own.get(39) + " " + c.own.get(40) + " " + c.own.get(41));
            int objects = c.objects;
            c.moveTo(at.x(), at.y(), at.z(), -90, -30, true);
            c.hold(2);
            c.use();
            await(() -> count(p, "FIRE_CHARGE") == 1, 2);
            check(count(p, "FIRE_CHARGE") == 1 && c.objects > objects, "fireball: thrown, " + count(p, "FIRE_CHARGE") + " left, objects " + objects + " -> " + c.objects);
            c.hold(5);
            c.use();
            await(() -> count(p, "GOLDEN_APPLE") == 0, 4);
            Thread.sleep(200);
            check(count(p, "GOLDEN_APPLE") == 0 && c.effects.contains(10), "golden apple: eaten, effects " + c.effects);
            c.hold(4);
            c.useOn(x + 1, y - 1, z, 1);
            Thread.sleep(400);
            check(count(p, "TNT") == 0 && world.getBlock(x + 1, y, z).air(), "TNT: lit when placed, block " + world.getBlock(x + 1, y, z).name());
            c.say("/lobby"); Thread.sleep(200); c.say("/lobby");
            await(() -> Lobby.isInLobby(p), 5);
            Thread.sleep(700);
            inLobby(c, p, "after everything");
            check(c.closedBy == null && c.malformed == 0, "the client is still connected: " + c.closedBy + ", malformed fields " + c.malformed);
        }
    }

    /** How long the server stands still while a map is built. */
    private static void load() {
        for (String family : new String[]{"BEDWARS", "SKYWARS", "DUELS"}) {
            java.util.List<Double> ms = new java.util.ArrayList<>();
            java.util.List<MapInfo> maps = catalog.arenas(family);
            for (int i = 0; i < 30; i++) {
                MapInfo map = maps.get(i * maps.size() / 30);
                var world = MinecraftServer.getInstanceManager().createInstanceContainer();
                ms.add(onTick(() -> {
                    long t = System.nanoTime();
                    new Arena(map, world, Games.current().slimeRoot());
                    return (System.nanoTime() - t) / 1e6;
                }));
                sleep(60);
                onTick(() -> { MinecraftServer.getInstanceManager().unregisterInstance(world); return null; });
            }
            java.util.List<Double> warm = new java.util.ArrayList<>(ms.subList(10, 30));
            java.util.Collections.sort(warm);
            System.out.printf(java.util.Locale.ROOT, "[play] %s: a map takes %.0f ms (half of them), %.0f ms at most%n", family, warm.get(10), warm.getLast());
        }
    }

    /** Game after game on one server: worlds and memory have to come back when a game is over. */
    private static void memory() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            int worlds = MinecraftServer.getInstanceManager().getInstances().size();
            for (int i = 1; i <= 24; i++) {
                LatticeGame g = join(c, p, i % 2 == 0 ? "bedwars_eight_one" : "solo_normal");
                await(() -> g.gamePlayerCount() >= g.minPlayers(), 10);
                onTick(() -> { g.forceStart(); return null; });
                Thread.sleep(500);
                onTick(() -> { g.shutdown(); return null; });
                await(() -> Lobby.isInLobby(p), 10);
                Thread.sleep(300);
                if (i % 8 != 0) continue;
                Thread.sleep(12000);
                System.gc();
                Thread.sleep(300);
                Runtime rt = Runtime.getRuntime();
                System.out.println("[play] after " + i + " games: " + (rt.totalMemory() - rt.freeMemory() >> 20) + " MB, "
                        + (MinecraftServer.getInstanceManager().getInstances().size() - worlds) + " worlds more, "
                        + Games.current().size() + " games kept");
            }
            Thread.sleep(6000);
            check(MinecraftServer.getInstanceManager().getInstances().size() <= worlds, "every game's world is gone");
        }
    }

    private static void practice() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            for (GameModes.Mode m : GameModes.all()) {
                if (!m.family().equals("PRACTICE")) continue;
                System.out.println("[play] -- " + m.id());
                LatticeGame g = join(c, p, m.id());
                Thread.sleep(2500);
                check(c.health > 0 && c.gameMode == 0, m.id() + ": mode " + c.gameMode + ", health " + c.health + ", " + g.gameState());
                double y = c.y;
                fall(c, () -> c.y > y - 2 && c.teleports > 0 || c.health <= 0);
                Thread.sleep(1500);
                if (c.health <= 0) { c.respawn(); Thread.sleep(500); }
                check(!p.isDead() && game(p) == g && Math.abs(c.y - y) < 12, m.id() + ": back after a fall, y " + y + " -> " + c.y);
                c.say("/lobby"); Thread.sleep(200); c.say("/lobby");
                await(() -> Lobby.isInLobby(p), 5);
                Thread.sleep(700);
                inLobby(c, p, "after " + m.id());
            }
        }
    }

    /** Sets a player over open void beside the map: the nearest column with nothing in it. */
    private static void stepOff(Player p) {
        Pos at = p.getPosition();
        for (int r = 2; r < 90; r++) for (int[] d : new int[][]{{r, 0}, {-r, 0}, {0, r}, {0, -r}}) {
            int x = at.blockX() + d[0], z = at.blockZ() + d[1];
            boolean open = p.getInstance().isChunkLoaded(x >> 4, z >> 4);
            for (int y = at.blockY() + 3; open && y >= Math.max(-64, at.blockY() - 150); y--) open = p.getInstance().getBlock(x, y, z).air();
            if (!open) continue;
            onTick(() -> { p.teleport(new Pos(x + 0.5, at.y(), z + 0.5)); return null; });
            sleep(300);
            return;
        }
        System.out.println("[play] no open column near " + at);
    }

    private static int others(LatticeGame g, Player p) {
        int n = 0;
        for (Player o : g.instance().getPlayers()) if (o != p) n++;
        return n;
    }

    private static void kill(java.util.UUID id) {
        Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(id);
        if (p != null && !p.isDead()) { p.setInvulnerable(false); p.damage(DamageType.OUT_OF_WORLD, 1000f); }
    }

    /** Walks sideways off whatever is below and falls, as the client would tell it. */
    private static void fall(LegacyTestClient c, BooleanSupplier done) throws Exception {
        int before = c.teleports;
        double x = c.x, z = c.z, y = c.y;
        for (int i = 0; i < 160 && !done.getAsBoolean(); i++) {
            if (c.teleports != before && i > 8) { before = c.teleports; y = c.y; x = c.x; z = c.z; }
            y -= 1.5;
            c.moveTo(x, y, z, 0, 0, false);
            Thread.sleep(50);
        }
    }

    /** A finished duel watched again: from the lobby, out of a running game, and left in every way there is. */
    private static void replay() throws Exception {
        LegacyTestClient a = new LegacyTestClient("PlayOne"), b = new LegacyTestClient("PlayTwo");
        Player one = player("PlayOne"), two = player("PlayTwo");
        Thread.sleep(800);
        a.say("/duel PlayTwo sumo");
        Thread.sleep(400);
        b.say("/duel accept PlayOne");
        await(() -> game(one) instanceof DuelsGame d && d.state() == DuelsGame.State.PLAYING, 15);
        // only games with a bot in them are recorded
        onTick(() -> BotRegistry.spawn(one.getInstance(), one.getPosition().add(1, 0, 0)));
        Thread.sleep(3000);
        b.say("/lobby");
        await(() -> Lobby.isInLobby(two), 6);
        Thread.sleep(1500);
        a.say("/lobby");
        await(() -> Lobby.isInLobby(one), 6);
        Thread.sleep(1500);
        java.io.File[] files = net.h2020.replay.Recorder.dir().listFiles((dir, n) -> n.startsWith("duel-") && n.endsWith(".jsonl"));
        check(files != null && files.length > 0, "replay: the duel was recorded");
        if (files == null || files.length == 0) return;
        String id = files[0].getName().replace(".jsonl", "");
        int worlds = net.minestom.server.MinecraftServer.getInstanceManager().getInstances().size();

        a.say("/lattice replay start ../replays/" + id);
        Thread.sleep(500);
        check(!net.h2020.replay.ReplayViewer.isWatching(one), "replay: a path is not a name");
        for (String way : new String[]{"/lattice replay stop", "/lobby", "/play solo_normal"}) {
            a.say("/lattice replay start " + id);
            await(() -> net.h2020.replay.ReplayViewer.isWatching(one), 10);
            Thread.sleep(1500);
            check(net.h2020.replay.ReplayViewer.isWatching(one) && !Lobby.isInLobby(one) && one.isAllowFlying(), "replay: watching " + id);
            a.say(way);
            await(() -> !net.h2020.replay.ReplayViewer.isWatching(one), 6);
            Thread.sleep(1200);
            check(!net.h2020.replay.ReplayViewer.isWatching(one), "replay: " + way + " ends it");
            if (way.startsWith("/play")) {
                check(game(one) != null, "replay: " + way + " leads into the game");
                clean(one, "in the game after a replay", false);
            } else inLobby(a, one, "after a replay, " + way);
        }

        LatticeGame running = game(one);
        a.say("/lattice replay start " + id);
        await(() -> net.h2020.replay.ReplayViewer.isWatching(one), 10);
        Thread.sleep(1000);
        check(running != null && running.gamePlayerCount() == 0, "replay: started in a game, the game is left, " + (running == null ? "-" : running.gamePlayerCount()) + " in it");
        a.close();
        await(() -> !one.isOnline(), 5);
        Thread.sleep(1500);
        check(!net.h2020.replay.ReplayViewer.isWatching(one), "replay: a lost connection ends it");
        int left = net.minestom.server.MinecraftServer.getInstanceManager().getInstances().size();
        check(left <= worlds + 1, "replay: worlds before " + worlds + ", after " + left);
        b.close();
        Thread.sleep(300);
    }

    private static String carried(Player p) {
        java.util.TreeMap<String, Integer> all = new java.util.TreeMap<>();
        for (ItemStack s : p.getInventory().getItemStacks()) if (!s.isAir()) all.merge(s.material().name(), s.amount(), Integer::sum);
        ItemStack held = p.getInventory().getCursorItem();
        if (!held.isAir()) all.merge(held.material().name(), held.amount(), Integer::sum);
        return all.toString();
    }

    /** Every kind of click on every slot of a menu: without money nothing may come out of it, and nothing of one's own go in. */
    private static void clickAll(LegacyTestClient c, Player p, String name, Runnable open, int size) throws Exception {
        String before = carried(p);
        int[][] ways = {{0, 0}, {1, 0}, {0, 1}, {1, 1}, {0, 2}, {4, 2}, {0, 4}, {1, 4}, {0, 6}, {2, 3}};
        int wrong = 0;
        for (int[] way : ways) {
            for (int slot = 0; slot < size + 36; slot++) {
                net.minestom.server.inventory.AbstractInventory now = p.getOpenInventory();
                if (now == null) {
                    onTick(() -> { open.run(); return null; });
                    await(() -> p.getOpenInventory() != null, 2);
                    Thread.sleep(60);
                }
                c.click(slot, way[0], way[1]);
                Thread.sleep(3);
            }
            Thread.sleep(150);
            onTick(() -> { p.closeInventory(); return null; });
            Thread.sleep(150);
            String after = carried(p);
            if (!after.equals(before) && wrong++ < 4) System.out.println("[play]   " + name + ", button " + way[0] + " mode " + way[1] + ": " + before + " -> " + after);
        }
        check(wrong == 0, "menus: " + name + ": every click leaves the items as they were");
    }

    private static void menus() throws Exception {
        LegacyTestClient c = new LegacyTestClient("PlayOne");
        Player p = player("PlayOne");
        Thread.sleep(800);
        ManagementState.deop(p.getUuid(), p.getUsername());
        p.setPermissionLevel(0);
        clickAll(c, p, "settings", () -> net.minestom.server.MinecraftServer.getCommandManager().execute(p, "settings"), 54);
        clickAll(c, p, "duel modes", () -> ModeMenu.open(p, "DUELS"), 54);
        if (!Lobby.isInLobby(p)) { c.say("/lobby"); await(() -> Lobby.isInLobby(p), 5); Thread.sleep(500); }
        clean(p, "in the lobby after the menus", true);

        BedwarsGame g = (BedwarsGame) join(c, p, "bedwars_eight_one");
        onTick(() -> { g.forceStart(); return null; });
        await(() -> g.gameState().equals("PLAYING"), 20);
        Thread.sleep(600);
        onTick(() -> { p.getInventory().addItemStack(ItemStack.of(net.minestom.server.item.Material.OAK_PLANKS, 20)); return null; });
        Thread.sleep(200);
        clickAll(c, p, "shop", () -> MenuStyle.open(p, "bedwars-shop", ShopMenu.home(p)), 54);
        clickAll(c, p, "upgrades", () -> MenuStyle.open(p, "bedwars-upgrades", UpgradeShopMenu.build(g, g.teamOf(p.getUuid()), 0)), 54);
        c.say("/lobby");
        Thread.sleep(500);
        c.close();
        Thread.sleep(300);
    }

    /** What a broken or unfriendly client does: nonsense, sizes that are not true, silence, a name already in use. */
    private static void rough() throws Exception {
        String bind = System.getProperty("lattice.via.bind");
        int port = Integer.parseInt(bind.substring(bind.lastIndexOf(':') + 1));
        byte[][] sent = {
                {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x07},           // a packet of two gigabytes
                {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 1}, // a number without an end
                {(byte) 0xFE, 0x01, (byte) 0xFA, 0, 11, 0, 77},                       // the server list ping of older clients
                "GET / HTTP/1.1\r\nHost: x\r\n\r\n".getBytes(),
                {0x06, 0x00, 0x2F, 0x01, 'x', 0x63, (byte) 0xDD},                     // a handshake that stops in the middle
                {0x02, 0x00, 0x7F},                                                   // a text longer than its packet
        };
        for (int i = 0; i < sent.length; i++) {
            boolean closed;
            try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) {
                s.setSoTimeout(Integer.getInteger("lattice.via.silent", 30_000) + 2000);
                s.getOutputStream().write(sent[i]);
                s.getOutputStream().flush();
                byte[] buffer = new byte[512];
                int n;
                while ((n = s.getInputStream().read(buffer)) > 0) { }
                closed = n < 0;
            } catch (java.net.SocketTimeoutException e) {
                closed = false;
            } catch (java.io.IOException e) {
                closed = true;
            }
            check(closed, "rough: nonsense " + i + " is hung up on");
        }

        java.util.List<java.net.Socket> silent = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) silent.add(new java.net.Socket("127.0.0.1", port));
        Thread.sleep(500);
        LegacyTestClient a = new LegacyTestClient("PlayOne");
        Player one = player("PlayOne");
        Thread.sleep(Integer.getInteger("lattice.via.silent", 30_000) + 1500);
        int open = 0;
        for (java.net.Socket s : silent) {
            s.setSoTimeout(50);
            try { if (s.getInputStream().read() >= 0) open++; } catch (java.net.SocketTimeoutException e) { open++; } catch (java.io.IOException e) { /* closed */ }
            s.close();
        }
        check(open == 0, "rough: 100 silent connections are closed, " + open + " left open");
        check(one.isOnline(), "rough: somebody in the lobby stays");

        a.big(1_900_000_000);
        await(() -> !one.isOnline(), 5);
        check(!one.isOnline(), "rough: a packet that says it unpacks to two gigabytes ends the connection");
        a.close();

        LegacyTestClient b = new LegacyTestClient("PlayTwo");
        Player first = player("PlayTwo");
        Thread.sleep(600);
        LegacyTestClient again = null;
        try { again = new LegacyTestClient("PlayTwo"); } catch (java.io.IOException e) { System.out.println("[play]   the second one got: " + e.getMessage()); }
        Thread.sleep(2500);
        long online = net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayers().stream().filter(p -> p.getUsername().equals("PlayTwo")).count();
        check(online == 1 && !first.isOnline(), "rough: a name in use twice, online " + online + ", the older one " + (first.isOnline() ? "stays" : "goes"));
        if (again != null) again.close();
        b.close();
        await(() -> net.minestom.server.MinecraftServer.getConnectionManager().getOnlinePlayers().stream().noneMatch(p -> p.getUsername().equals("PlayTwo")), 5);
        LegacyTestClient d = new LegacyTestClient("PlayTwo");
        check(player("PlayTwo") != null, "rough: afterwards the name can join again");
        d.close();
        Thread.sleep(300);
    }

    /** Many 1.8 clients at once, all of them walking: first in the lobby, then in games. The clients share the machine. */
    private static void crowd() throws Exception {
        int many = Integer.getInteger("lattice.play.crowd", 60);
        java.util.List<LegacyTestClient> all = new java.util.ArrayList<>();
        java.util.List<Player> players = new java.util.ArrayList<>();
        long t0 = System.nanoTime();
        for (int i = 0; i < many; i++) {
            all.add(new LegacyTestClient("Crowd" + i));
            players.add(player("Crowd" + i));
        }
        System.out.printf(java.util.Locale.ROOT, "[play] %d clients joined in %.1f s%n", many, (System.nanoTime() - t0) / 1e9);
        java.util.List<Double> ticks = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        MinecraftServer.getGlobalEventHandler().addListener(net.minestom.server.event.server.ServerTickMonitorEvent.class,
                e -> ticks.add(e.getTickMonitor().getTickTime()));
        boolean[] over = new boolean[1];
        Thread walk = Thread.ofPlatform().daemon().start(() -> {
            for (int n = 0; !over[0]; n++) {
                for (int i = 0; i < many; i++) {
                    LegacyTestClient c = all.get(i);
                    double a = n * 0.1 + i;
                    try { c.moveTo(c.x + Math.cos(a) * 0.2, c.y, c.z + Math.sin(a) * 0.2, (float) (n * 7 % 360), 0, true); } catch (java.io.IOException gone) { }
                }
                sleep(50);
            }
        });
        for (String where : new String[]{"lobby", "waiting", "games"}) {
            if (where.equals("waiting")) for (int i = 0; i < many; i++) all.get(i).say("/play " + (i % 2 == 0 ? "bedwars_eight_one" : "solo_normal"));
            if (where.equals("games")) onTick(() -> { for (Object g : Games.current().all()) ((LatticeGame) g).forceStart(); return null; });
            Thread.sleep(6000);
            ticks.clear();
            Thread.sleep(15000);
            java.util.List<Double> ms = new java.util.ArrayList<>(ticks);
            java.util.Collections.sort(ms);
            long on = players.stream().filter(Player::isOnline).count(), in = players.stream().filter(p -> game(p) != null).count();
            System.out.printf(java.util.Locale.ROOT, "[play] crowd, %s: %d online, %d in %d games, %d ticks, mean %.1f ms, 99%% < %.1f, longest %.1f%n",
                    where, on, in, Games.current().all().size(), ms.size(), ms.stream().mapToDouble(d -> d).average().orElse(0),
                    ms.get(ms.size() * 99 / 100), ms.getLast());
            check(on == many, "crowd: nobody lost in " + where);
            check(ms.size() > 280, "crowd: twenty ticks a second in " + where);
        }
        over[0] = true;
        walk.join();
        for (LegacyTestClient c : all) c.close();
        Thread.sleep(1500);
        check(players.stream().noneMatch(Player::isOnline), "crowd: all gone");
    }

    static String side(LatticeGame g, Player p) {
        return g instanceof BedwarsGame b ? b.teamOf(p.getUuid()) : g instanceof SkywarsGame s ? String.valueOf(s.teamIndex(p.getUuid())) : null;
    }

    /** Two of one team: they do not hurt each other, hear each other, and win together. */
    private static void teams(String mode) throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne"); LegacyTestClient d = new LegacyTestClient("PlayTwo")) {
            Player one = player("PlayOne"), two = player("PlayTwo");
            LatticeGame g = null;
            for (int go = 0; go < 2; go++) {
                g = join(c, one, mode);
                Thread.sleep(2500); // bots come in the meantime
                LatticeGame h = join(d, two, mode);
                check(g == h, mode + ": both come into the same game");
                LatticeGame now = g;
                await(() -> now.gameState().equals("PLAYING"), 50);
                Thread.sleep(800);
                if (side(g, one) != null && side(g, one).equals(side(g, two))) break;
                System.out.println("[play]   on teams " + side(g, one) + " and " + side(g, two) + ", once more");
                for (LegacyTestClient x : new LegacyTestClient[]{c, d}) { x.say("/lobby"); Thread.sleep(300); x.say("/lobby"); }
                Thread.sleep(1000);
            }
            check(side(g, one).equals(side(g, two)), mode + ": two who come together are on one team, " + side(g, one) + " and " + side(g, two));
            LatticeGame n = g;
            if (!side(g, one).equals(side(g, two))) return;
            Thread.sleep(6000);
            Pos at = one.getPosition();
            onTick(() -> { two.teleport(at.add(1, 0, 0)); two.setHealth(20f); one.getInventory().setItemStack(4, ItemStack.of(Material.DIAMOND_SWORD)); return null; });
            Thread.sleep(500);
            c.hold(4);
            c.moveTo(at.x(), at.y(), at.z(), -90, 10, true);
            for (int i = 0; i < 3; i++) { c.entity(two.getEntityId(), 1); Thread.sleep(550); }
            check(two.getHealth() >= 20f, mode + ": three hits on one's own team mate leave " + two.getHealth() + " health");
            d.chat.clear();
            c.say("over here");
            Thread.sleep(400);
            check(d.chat.stream().anyMatch(l -> l.contains("over here")), mode + ": the other one hears it: " + (d.chat.isEmpty() ? "-" : d.chat.getLast()));
            for (int round = 0; round < 14 && n.gameState().equals("PLAYING"); round++) {
                onTick(() -> {
                    if (n instanceof BedwarsGame b) for (String t : java.util.List.of("red", "blue", "green", "yellow", "aqua", "white", "pink", "gray")) if (!t.equals(side(n, one))) try { b.breakBed(t, one); } catch (Throwable ignored) { }
                    for (Player o : new java.util.ArrayList<>(n.instance().getPlayers())) if (o != one && o != two && !n.isGhost(o)) kill(o.getUuid());
                    return null;
                });
                Thread.sleep(1500);
            }
            Thread.sleep(500);
            check(!n.gameState().equals("PLAYING") && c.title.contains("VICTORY") && d.title.contains("VICTORY"), mode + ": both win, " + n.gameState() + ", " + c.title + " and " + d.title);
            await(() -> Lobby.isInLobby(one) && Lobby.isInLobby(two), 25);
            Thread.sleep(700);
            inLobby(c, one, "after " + mode);
            inLobby(d, two, "after " + mode);
        }
    }

    /** Two alone in a private game of doubles have to be against each other. */
    private static void friends() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne"); LegacyTestClient d = new LegacyTestClient("PlayTwo")) {
            Player one = player("PlayOne"), two = player("PlayTwo");
            c.say("/private 2 bedwars_eight_two");
            await(() -> game(one) != null, 10);
            Thread.sleep(300);
            LatticeGame g = game(one);
            d.say("/joincode " + g.privateCode());
            await(() -> g.gameState().equals("PLAYING"), 45);
            Thread.sleep(3000);
            check(g.gameState().equals("PLAYING") && !side(g, one).equals(side(g, two)), "private doubles for two: " + g.gameState() + ", teams " + side(g, one) + " and " + side(g, two));
        }
    }

    /** A game with a code: friends come in with it, others and bots do not. */
    /** A waiting game that its only player left is kept for the next one and closed after five minutes, not before. */
    private static void abandoned() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne"); LegacyTestClient d = new LegacyTestClient("PlayTwo")) {
            Player one = player("PlayOne"), two = player("PlayTwo");
            for (String mode : new String[]{"bedwars_eight_one", "solo_normal"}) {
                c.say("/play " + mode);
                await(() -> game(one) != null, 10);
                LatticeGame g = game(one);
                check(g != null && !g.gameState().equals("PLAYING"), "abandoned: in a waiting game of " + mode);
                if (g == null) return;
                Thread.sleep(1500);
                c.say("/lobby");
                await(() -> game(one) == null, 10);
                long left = System.currentTimeMillis();
                if (mode.equals("solo_normal")) {
                    d.say("/play " + mode);
                    await(() -> game(two) != null, 10);
                    check(game(two) == g, "abandoned: the next player gets into the same game");
                    d.say("/lobby");
                    await(() -> game(two) == null, 10);
                    left = System.currentTimeMillis();
                }
                await(() -> !Games.current().all().contains(g), 330);
                long s = (System.currentTimeMillis() - left) / 1000;
                check(!Games.current().all().contains(g) && s >= 290, "abandoned: " + mode + " " + (Games.current().all().contains(g) ? "still there" : "closed") + " after " + s + " s, " + g.gameState());
            }
        }
    }

    private static void closed() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne"); LegacyTestClient d = new LegacyTestClient("PlayTwo"); LegacyTestClient e = new LegacyTestClient("PlayThree")) {
            Player one = player("PlayOne"), two = player("PlayTwo"), three = player("PlayThree");
            c.say("/private 99");
            Thread.sleep(500);
            check(game(one) == null && c.chat.getLast().contains("Usage"), "private: 99 players: " + c.chat.getLast());
            int before = Games.current().all().size();
            for (int i = 0; i < 6; i++) {
                LatticeGame old = game(one);
                c.say("/private 2");
                await(() -> game(one) != null && game(one) != old, 10);
                Thread.sleep(300);
            }
            await(() -> Games.current().all().size() <= before + 1, 30);
            check(Games.current().all().size() <= before + 1, "private: six made one after another leave " + (Games.current().all().size() - before));
            LatticeGame g = game(one);
            check(g != null && g.privateCode() != null && g.maxPlayers() == 2 && c.chat.stream().anyMatch(l -> l.contains("joincode")), "private: made, code " + (g == null ? "-" : g.privateCode() + ", for " + g.maxPlayers()));
            if (g == null) return;
            e.say("/play bedwars_eight_one");
            await(() -> game(three) != null, 10);
            check(game(three) != null && game(three) != g, "private: the queue leads elsewhere");
            Thread.sleep(8000);
            check(g.gamePlayerCount() == 1 && g.gameState().equals("WAITING"), "private: nobody else comes in 8 s, " + g.gamePlayerCount() + " there, " + g.gameState());
            d.say("/joincode NOPE1");
            Thread.sleep(400);
            check(game(two) == null, "private: a wrong code: " + d.chat.getLast());
            d.say("/joincode " + g.privateCode().toLowerCase());
            await(() -> game(two) == g, 5);
            check(game(two) == g, "private: in with the code");
            e.say("/joincode " + g.privateCode());
            Thread.sleep(600);
            check(game(three) != g, "private: full for a third: " + e.chat.getLast());
            await(() -> g.gameState().equals("PLAYING"), 40);
            Thread.sleep(1000);
            check(g.gameState().equals("PLAYING") && g.gamePlayerCount() == 2 && c.gameMode == 0 && d.gameMode == 0, "private: the two play, " + g.gameState() + " with " + g.gamePlayerCount());
            for (LegacyTestClient x : new LegacyTestClient[]{c, d, e}) { x.say("/lobby"); Thread.sleep(300); x.say("/lobby"); }
            Thread.sleep(1000);
        }
    }

    /** Water and lava out of a bucket: how far they run, taking them up again, stone where they meet, what lava does. */
    private static void liquids() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            LatticeGame g = join(c, p, "duels_uhc");
            await(() -> g.gameState().equals("COUNTDOWN"), 20);
            Pos start = p.getPosition();
            onTick(() -> { p.getInventory().setItemStack(3, ItemStack.of(Material.LAVA_BUCKET)); return null; });
            c.hold(3);
            Thread.sleep(200);
            int bx = start.blockX() + 1, by = start.blockY() - 1, bz = start.blockZ();
            c.useOn(bx, by, bz, 1);
            c.use();
            c.dig(0, bx, by, bz, 1);
            c.dig(2, bx, by, bz, 1);
            Thread.sleep(400);
            check(!g.gameState().equals("COUNTDOWN") || p.getInventory().getItemStack(3).material() == Material.LAVA_BUCKET && !p.getInstance().getBlock(bx, by, bz).air() && around(p.getInstance(), start, 4, "lava") == 0,
                    "liquids: nothing is poured or broken in the countdown, " + g.gameState());
            await(() -> g.gameState().equals("PLAYING"), 50);
            Thread.sleep(500);
            var world = p.getInstance();
            int x = p.getPosition().blockX(), y = Math.min(200, p.getPosition().blockY() + 60), z = p.getPosition().blockZ();
            var stone = net.minestom.server.instance.block.Block.STONE;
            onTick(() -> {
                for (int dx = -11; dx <= 11; dx++) for (int dz = -11; dz <= 11; dz++) world.setBlock(x + dx, y, z + dz, stone);
                p.getInventory().clear();
                p.getInventory().setItemStack(0, ItemStack.of(Material.WATER_BUCKET, 2));
                p.getInventory().setItemStack(1, ItemStack.of(Material.LAVA_BUCKET, 1));
                p.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.FIRE_RESISTANCE, 1, 1200));
                p.teleport(new Pos(x + 0.5, y + 1, z - 1.5, 0, 45));
                return null;
            });
            Thread.sleep(700);
            c.hold(0);
            c.moveTo(x + 0.5, y + 1, z - 1.5, 0, 45, true);
            Thread.sleep(150);
            c.useOn(x, y, z, 1);
            c.use();
            Thread.sleep(3500);
            Pos middle = new Pos(x, y + 1, z);
            int cells = around(world, middle, 9, "water");
            check(cells == 113 && count(p, "WATER_BUCKET") == 1 && p.getInventory().getItemStacks().length > 0 && empty(p) == 1,
                    "liquids: water runs over " + cells + " blocks of a floor (113), buckets left: " + count(p, "WATER_BUCKET") + " full, " + empty(p) + " empty");
            check(c.block(x + 3, y + 1, z) == (9 << 4 | 3) && c.block(x, y + 1, z) == 9 << 4, "liquids: the client sees level " + (c.block(x + 3, y + 1, z) & 15) + " three blocks away, block " + (c.block(x + 3, y + 1, z) >> 4));
            int slot = 0;
            for (int i = 0; i < 9; i++) if (p.getInventory().getItemStack(i).material() == Material.BUCKET) slot = i;
            c.hold(slot);
            c.moveTo(x + 0.5, y + 1, z - 1.5, 0, 35, true);
            Thread.sleep(150);
            c.useOn(x, y, z + 1, 1);
            c.use();
            Thread.sleep(300);
            check(count(p, "WATER_BUCKET") == 2 && empty(p) == 0, "liquids: the empty bucket takes it up again: " + count(p, "WATER_BUCKET") + " full, " + empty(p) + " empty");
            await(() -> around(world, middle, 9, "water") == 0, 8);
            check(around(world, middle, 9, "water") == 0, "liquids: what is left dries up, " + around(world, middle, 9, "water") + " blocks");
            // towards a hole, and down
            onTick(() -> { world.setBlock(x + 3, y, z, net.minestom.server.instance.block.Block.AIR); return null; });
            c.hold(0);
            c.moveTo(x + 0.5, y + 1, z - 1.5, 0, 45, true);
            Thread.sleep(150);
            c.useOn(x, y, z, 1);
            c.use();
            Thread.sleep(2500);
            check(world.getBlock(x + 3, y - 3, z).compare(net.minestom.server.instance.block.Block.WATER) && around(world, middle, 9, "water") == 7,
                    "liquids: with a hole near it runs there and down, " + around(world, middle, 9, "water") + " blocks (4 on the floor, 3 below)");
            onTick(() -> { world.setBlock(x, y + 1, z, net.minestom.server.instance.block.Block.AIR); return null; });
            Thread.sleep(4000);
            onTick(() -> { world.setBlock(x + 3, y, z, stone); return null; });
            // lava, and what it does to a player
            c.hold(1);
            c.moveTo(x + 0.5, y + 1, z - 1.5, 0, 45, true);
            Thread.sleep(150);
            c.useOn(x, y, z, 1);
            c.use();
            Thread.sleep(7000);
            int hot = around(world, middle, 9, "lava");
            check(hot == 25, "liquids: lava runs over " + hot + " blocks (25)");
            onTick(() -> { p.clearEffects(); p.setHealth(20f); return null; });
            c.moveTo(x + 0.5, y + 1, z - 0.5, 0, 45, true);
            Thread.sleep(1500);
            check(p.getHealth() < 20f && p.getFireTicks() > 0, "liquids: lava burns: health " + p.getHealth() + ", on fire for " + p.getFireTicks());
            onTick(() -> { p.addEffect(new net.minestom.server.potion.Potion(net.minestom.server.potion.PotionEffect.FIRE_RESISTANCE, 1, 1200)); p.setHealth(20f); return null; });
            // a fire goes out
            onTick(() -> { p.getInventory().setItemStack(7, ItemStack.of(Material.FLINT_AND_STEEL)); return null; });
            c.hold(7);
            c.moveTo(x + 0.5, y + 1, z - 6.5, 180, 45, true);
            Thread.sleep(150);
            c.useOn(x, y, z - 9, 1);
            await(() -> !world.getBlock(x, y + 1, z - 9).air(), 2);
            boolean lit = world.getBlock(x, y + 1, z - 9).compare(net.minestom.server.instance.block.Block.FIRE);
            await(() -> world.getBlock(x, y + 1, z - 9).air(), 17);
            check(lit && world.getBlock(x, y + 1, z - 9).air(), "liquids: a fire burns and goes out: " + lit);
            // water over it
            for (int i = 0; i < 9; i++) if (p.getInventory().getItemStack(i).material() == Material.WATER_BUCKET) slot = i;
            c.hold(slot);
            c.moveTo(x + 0.5, y + 1, z - 5.5, 0, 45, true);
            Thread.sleep(150);
            c.useOn(x, y, z - 2, 1);
            c.use();
            Thread.sleep(5000);
            check(around(world, middle, 9, "obsidian") + around(world, middle, 9, "cobble") > 0, "liquids: water makes " + around(world, middle, 9, "obsidian") + " obsidian and " + around(world, middle, 9, "cobble") + " cobblestone of it, " + around(world, middle, 9, "lava") + " lava left");
            c.say("/lobby");
            Thread.sleep(300);
            c.say("/lobby");
            Thread.sleep(600);
        }
    }

    private static int empty(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().getItemStacks()) if (s.material() == Material.BUCKET) n += s.amount();
        return n;
    }

    /** Bottles, the table and what the enchantments do to a hit. */
    private static void enchant() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            LatticeGame g = join(c, p, "solo_insane");
            await(() -> g.gameState().equals("PLAYING"), 50);
            Thread.sleep(6500);
            check(p.getLevel() == 0, "enchant: level " + p.getLevel() + " at the start");
            var world = p.getInstance();
            Pos at = new Pos(p.getPosition().blockX() + 0.5, 150, p.getPosition().blockZ() + 0.5, 0, 0);
            int x = at.blockX(), y = 150, z = at.blockZ();
            onTick(() -> {
                for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) world.setBlock(x + dx, y - 1, z + dz, net.minestom.server.instance.block.Block.STONE);
                world.setBlock(x, y, z + 2, net.minestom.server.instance.block.Block.ENCHANTING_TABLE);
                for (int dx = -2; dx <= 2; dx++) for (int up = 0; up < 2; up++) world.setBlock(x + dx, y + up, z + 4, net.minestom.server.instance.block.Block.BOOKSHELF);
                p.getInventory().clear();
                return null;
            });
            give(p, at, Material.EXPERIENCE_BOTTLE, 5);
            c.hold(1);
            for (int i = 0; i < 5; i++) { c.moveTo(at.x(), at.y(), at.z(), 180, 60, true); c.use(); Thread.sleep(500); }
            await(() -> p.getLevel() > 0, 3);
            Thread.sleep(500);
            check(count(p, "BOTTLE") == 0 && p.getLevel() > 0, "enchant: five bottles: level " + p.getLevel() + " and " + p.getExp() + ", left " + count(p, "BOTTLE"));
            onTick(() -> { Enchanting.give(p, 2000); return null; });
            int level = p.getLevel();
            check(level == 34, "enchant: 2000 points more: level " + level);
            onTick(() -> { p.getInventory().clear(); p.getInventory().setItemStack(0, ItemStack.of(Material.DIAMOND_SWORD)); p.getInventory().setItemStack(3, ItemStack.of(Material.LAPIS_LAZULI, 7)); return null; });
            c.moveTo(at.x(), at.y(), at.z(), 0, 30, true);
            c.hold(5);
            c.properties.clear();
            c.useOn(x, y, z + 2, 2);
            await(() -> c.windowId != 0, 3);
            Thread.sleep(300);
            check(c.windowId != 0 && c.window.getOrDefault(1, -1) == 351, "enchant: the table opens with lapis in it, " + c.windowTitle + " " + c.window.get(1));
            if (c.windowId == 0) return;
            // the client's own slots come after the two of the table: 2..28 the pack, 29..37 the hotbar
            c.click(29, 0, 1);
            Thread.sleep(400);
            check(c.window.getOrDefault(0, -1) == 276 && count(p, "SWORD") == 0, "enchant: a shift click puts the sword in, " + c.window.get(0));
            int[] shown = new int[7];
            for (int i = 0; i < 7; i++) shown[i] = c.properties.getOrDefault(i, -9);
            check(shown[2] >= 16 && shown[2] <= 30 && shown[0] >= 1 && shown[1] > shown[0] && shown[6] > 0 && (shown[6] & 255) >= 16 && (shown[6] & 255) <= 34 && shown[6] >> 8 >= 1,
                    "enchant: offers for levels " + shown[0] + ", " + shown[1] + ", " + shown[2] + ", the last shows number " + (shown[6] & 255) + " at " + (shown[6] >> 8));
            c.click(1, 0, 0);
            c.click(32, 0, 1);
            Thread.sleep(300);
            check(count(p, "LAPIS") == 7, "enchant: the table's lapis stays there: " + count(p, "LAPIS"));
            c.closeWindow();
            Thread.sleep(400);
            check(count(p, "SWORD") == 1, "enchant: closing gives the sword back");
            int[] again = new int[7];
            c.properties.clear();
            c.useOn(x, y, z + 2, 2);
            await(() -> c.windowId != 0, 3);
            Thread.sleep(300);
            int from = p.getInventory().getItemStack(0).material() == Material.DIAMOND_SWORD ? 29 : -1;
            c.click(from, 0, 1);
            Thread.sleep(400);
            for (int i = 0; i < 7; i++) again[i] = c.properties.getOrDefault(i, -9);
            check(java.util.Arrays.equals(shown, again), "enchant: the offers are the same as before");
            c.button(2);
            Thread.sleep(400);
            c.closeWindow();
            Thread.sleep(400);
            ItemStack done = p.getInventory().getItemStack(0);
            var list = done.get(net.minestom.server.component.DataComponents.ENCHANTMENTS);
            StringBuilder got = new StringBuilder();
            if (list != null) list.enchantments().forEach((k, v) -> got.append(k.key().value()).append(' ').append(v).append("  "));
            check(p.getLevel() == level - 3 && !got.isEmpty(), "enchant: the third offer took " + (level - p.getLevel()) + " levels and gave " + got);
            // what enchantments change
            Player victim = null;
            for (Player o : world.getPlayers()) if (o != p && !g.isGhost(o)) victim = o;
            if (victim != null) {
                Player v = victim;
                float[] hp = new float[4];
                for (int i = 0; i < 4; i++) {
                    int n = i;
                    onTick(() -> {
                        v.getInventory().clear();
                        ItemStack sword = ItemStack.of(Material.IRON_SWORD), chest = ItemStack.of(Material.DIAMOND_CHESTPLATE);
                        if (n % 2 == 1) sword = sword.with(net.minestom.server.component.DataComponents.ENCHANTMENTS, net.minestom.server.item.component.EnchantmentList.EMPTY.with(net.minestom.server.item.enchant.Enchantment.SHARPNESS, 5));
                        if (n >= 2) chest = chest.with(net.minestom.server.component.DataComponents.ENCHANTMENTS, net.minestom.server.item.component.EnchantmentList.EMPTY.with(net.minestom.server.item.enchant.Enchantment.PROTECTION, 4));
                        p.getInventory().setItemStack(1, sword);
                        v.setEquipment(net.minestom.server.entity.EquipmentSlot.CHESTPLATE, chest);
                        v.setHealth(20f);
                        v.teleport(at.add(0, 0, 1.2));
                        return null;
                    });
                    c.hold(1);
                    c.moveTo(at.x(), at.y(), at.z(), 0, 10, true);
                    Thread.sleep(100);
                    c.entity(v.getEntityId(), 1);
                    await(() -> v.getHealth() < 20f, 1);
                    hp[i] = 20f - v.getHealth();
                    Thread.sleep(700);
                }
                check(hp[1] > hp[0] + 2 && hp[2] < hp[0] && hp[3] < hp[1], "enchant: an iron sword on a diamond chestplate takes " + hp[0] + ", with sharpness V " + hp[1] + ", against protection IV " + hp[2] + " and " + hp[3]);
            }
        }
    }

    /** A block put beside the start of maps whose files have limits that do not fit their world. */
    private static void build() throws Exception {
        try (LegacyTestClient c = new LegacyTestClient("PlayOne")) {
            Player p = player("PlayOne");
            for (String map : System.getProperty("lattice.play.maps", "skywars/Honeycomb,skywars/Frost,skywars/Aqueduct,bedwars/Stonekeep,bedwars/Boletum,bedwars/Dreamgrove V2").split(",")) {
                LatticeGame old = game(p);
                if (map.startsWith("skywars")) { // a game takes two, so its rule is asked without a client
                    MapInfo info = catalog.resolve(map);
                    String no = onTick(() -> {
                        var world = MinecraftServer.getInstanceManager().createInstanceContainer();
                        SkywarsGame g = new SkywarsGame(new Arena(info, world, Games.current().slimeRoot()), false);
                        g.start();
                        g.join(p.getUuid());
                        g.join(java.util.UUID.randomUUID());
                        g.forceStart();
                        double[] cage = info.pointsOf("island.0.cage").getFirst();
                        String denial = g.placeDenial(p, new net.minestom.server.coordinate.BlockVec((int) cage[0], (int) cage[1] + 3, (int) cage[2]), net.minestom.server.instance.block.Block.WHITE_WOOL);
                        g.shutdown();
                        return denial;
                    });
                    check(no == null, "build: " + map + ": over the start of an island, " + (no == null ? "allowed" : no));
                    Thread.sleep(500);
                    continue;
                }
                onTick(() -> { p.sendMessage(net.kyori.adventure.text.Component.text(GameStart.byMap(Games.current(), p, catalog.resolve(map)))); return null; });
                await(() -> game(p) != null && game(p) != old, 10);
                LatticeGame g = game(p);
                Thread.sleep(800);
                onTick(() -> { g.forceStart(); return null; });
                await(() -> g.gameState().equals("PLAYING"), 25);
                Thread.sleep(2500);
                var world = p.getInstance();
                Pos here = p.getPosition();
                int[] at = null;
                for (int r = 1; r < 9 && at == null; r++) for (int dx = -r; dx <= r && at == null; dx++) for (int dz = -r; dz <= r && at == null; dz++)
                    for (int y = here.blockY() + 2; y > here.blockY() - 20 && at == null; y--) {
                        int x = here.blockX() + dx, z = here.blockZ() + dz;
                        var free = new net.minestom.server.coordinate.BlockVec(x, y, z);
                        if (world.getBlock(free).air() && world.getBlock(x, y - 1, z).solid() && (dx != 0 || dz != 0)
                                && g.placeDenial(p, free, net.minestom.server.instance.block.Block.WHITE_WOOL) == null) at = new int[]{x, y, z};
                    }
                if (at == null) {
                    check(false, "build: " + map + ": nowhere, " + g.gameState() + ", " + g.placeDenial(p, new net.minestom.server.coordinate.BlockVec(here.blockX() + 3, here.blockY(), here.blockZ()), net.minestom.server.instance.block.Block.WHITE_WOOL));
                    continue;
                }
                int[] b = at;
                give(p, new Pos(b[0] + 0.5, b[1] + 1.2, b[2] + 2.5), Material.WHITE_WOOL, 5);
                c.hold(1);
                Thread.sleep(200);
                c.useOn(b[0], b[1] - 1, b[2], 1);
                await(() -> !world.getBlock(b[0], b[1], b[2]).air(), 2);
                check(world.getBlock(b[0], b[1], b[2]).name().endsWith("wool"), "build: " + map + ": a block at " + b[0] + " " + b[1] + " " + b[2]);
            }
            c.say("/lobby");
            Thread.sleep(400);
        }
    }

    /** Who is an operator: players from this machine, but not everybody whose client comes in through the 1.8 layer. */
    private static void rights() throws Exception {
        LegacyTestClient c = new LegacyTestClient("PlayOne");
        Player p = player("PlayOne");
        Thread.sleep(800);
        java.net.InetSocketAddress seen = (java.net.InetSocketAddress) p.getPlayerConnection().getRemoteAddress();
        check(!Origins.of(seen).equals(seen), "rights: the address behind the 1.8 layer is known, " + Origins.of(seen) + " behind " + seen);
        check(ManagementCommands.isOperator(p), "rights: from this machine, an operator");

        ManagementState.deop(p.getUuid(), p.getUsername());
        p.setPermissionLevel(0);
        Origins.put(seen.getPort(), new java.net.InetSocketAddress("203.0.113.7", 50000));
        ManagementCommands.onSpawn(p);
        check(!ManagementCommands.isLocalAddress(p) && !ManagementCommands.isOperator(p), "rights: from elsewhere, not an operator");

        int bots = BotRegistry.all().size();
        for (String line : new String[]{"/bot spawn", "/lattice bot spawn", "/lattice bot remove all", "/lattice shop", "/lattice upgrades",
                "/lattice traps", "/lattice train start", "/lattice replay verify x", "/lattice replay start x 1 PlayOne", "/lattice reload", "/h2020 help",
                "/lattice rank PlayOne ADMIN", "/gamemode creative", "/op PlayOne"}) {
            int before = c.chat.size();
            c.say(line);
            await(() -> c.chat.size() > before, 3);
            Thread.sleep(100);
            String answer = c.chat.size() > before ? String.join(" ", c.chat.subList(before, c.chat.size())) : "-";
            check(answer.toLowerCase().contains("permission"), "rights: " + line + " is refused: " + answer.substring(0, Math.min(90, answer.length())));
        }
        check(BotRegistry.all().size() == bots && !ManagementCommands.isOperator(p), "rights: nothing happened");
        int before = c.chat.size();
        c.say("/lattice modes");
        c.say("/lattice replay list");
        await(() -> p.getOpenInventory() != null, 4);
        check(p.getOpenInventory() != null && c.chat.size() > before
                && c.chat.subList(before, c.chat.size()).stream().noneMatch(l -> l.contains("permission")), "rights: modes and the replay browser stay open to all");
        c.close();
        Thread.sleep(500);
        check(Origins.of(seen).equals(seen), "rights: the address is forgotten when the client leaves");
    }

    /** One player asks another for a duel: nobody is moved before the answer, not even out of a running game. */
    private static void challenge() throws Exception {
        LegacyTestClient a = new LegacyTestClient("PlayOne"), b = new LegacyTestClient("PlayTwo");
        Player one = player("PlayOne"), two = player("PlayTwo");
        Thread.sleep(800);
        LatticeGame busy = join(b, two, "bedwars_eight_one");
        a.say("/duel PlayTwo sumo");
        await(() -> b.chat.stream().anyMatch(l -> l.contains("challenged you")), 5);
        Thread.sleep(500);
        String asked = b.chat.stream().filter(l -> l.contains("challenged you")).findFirst().orElse("-");
        check(asked.contains("PlayOne") && asked.contains("/duel accept PlayOne") && asked.contains("/duel deny PlayOne"), "challenge: the other one is asked: " + asked);
        check(game(two) == busy && game(one) == null, "challenge: both stay where they are");
        a.say("/duel PlayTwo sumo");
        await(() -> a.chat.stream().anyMatch(l -> l.contains("already challenged")), 5);
        check(a.chat.stream().anyMatch(l -> l.contains("already challenged")), "challenge: asking twice changes nothing");
        b.say("/duel deny PlayOne");
        await(() -> a.chat.stream().anyMatch(l -> l.contains("turned down")), 5);
        check(a.chat.stream().anyMatch(l -> l.contains("turned down")) && game(two) == busy, "challenge: denied, nobody moved");
        b.say("/duel accept PlayOne");
        await(() -> b.chat.stream().anyMatch(l -> l.contains("no open challenge")), 5);
        check(b.chat.stream().anyMatch(l -> l.contains("no open challenge")) && game(one) == null, "challenge: a denied one cannot be accepted");
        a.say("/duel PlayTwo sumo");
        Thread.sleep(600);
        b.say("/duel accept PlayOne");
        await(() -> game(one) instanceof DuelsGame && game(two) == game(one), 8);
        check(game(one) instanceof DuelsGame d && game(two) == d && d.mode().sumo(), "challenge: accepted, both in one Sumo duel");
        await(() -> game(one) instanceof DuelsGame d && d.state() == DuelsGame.State.PLAYING, 12);
        check(game(one) instanceof DuelsGame d && d.state() == DuelsGame.State.PLAYING, "challenge: the duel starts");
        a.say("/lobby");
        b.say("/lobby");
        Thread.sleep(800);
        a.close();
        b.close();
        Thread.sleep(500);
    }

    static LatticeGame join(LegacyTestClient c, Player p, String mode) throws Exception {
        LatticeGame old = game(p);
        c.say("/play " + mode);
        LatticeGame[] g = new LatticeGame[1];
        await(() -> (g[0] = game(p)) != null && g[0] != old, 12);
        Thread.sleep(300);
        if (g[0] == null) throw new IllegalStateException(mode + ": no game, last line " + (c.chat.isEmpty() ? "-" : c.chat.getLast()));
        Thread.sleep(500);
        return g[0];
    }

    private static LatticeGame game(Player p) { return p.getInstance() == null ? null : (LatticeGame) Games.current().gameAt(p.getInstance()); }

    private static boolean near(LegacyTestClient c, Pos at, double within) { return at != null && at.distance(c.x, c.y, c.z) <= within; }

    private static int count(Player p, String part) {
        int n = 0;
        for (ItemStack s : p.getInventory().getItemStacks()) if (s.material().name().toUpperCase().contains(part)) n += s.amount();
        return n;
    }

    /** What must be true of everybody who stands in a lobby. */
    private static void inLobby(LegacyTestClient c, Player p, String when) {
        await(() -> Lobby.isInLobby(p) && c.gameMode == 2, 5);
        check(Lobby.isInLobby(p) && c.gameMode == 2, "lobby " + when + ": mode " + c.gameMode);
        check(c.effects.isEmpty(), "lobby " + when + ": the client shows no effects " + c.effects);
        check(c.health == 20f && c.food == 20, "lobby " + when + ": the client shows health " + c.health + ", food " + c.food);
        clean(p, when, true);
    }

    private static void clean(Player p, String when, boolean lobby) {
        StringBuilder bad = new StringBuilder();
        if (p.getHealth() < 20) bad.append(" health ").append(p.getHealth());
        if (p.getFireTicks() > 0) bad.append(" burning");
        if (!p.getActiveEffects().isEmpty()) bad.append(" effects ").append(p.getActiveEffects().size());
        if (p.isInvisible()) bad.append(" invisible");
        if (p.isInvulnerable() && !lobby) bad.append(" invulnerable");
        if (p.isFlying()) bad.append(" flying");
        if (p.isAutoViewable() == false) bad.append(" not viewable");
        if (Math.abs(p.getFieldViewModifier() - 0.1f) > 1e-4) bad.append(" fov ").append(p.getFieldViewModifier());
        for (net.minestom.server.entity.EquipmentSlot s : net.minestom.server.entity.EquipmentSlot.armors())
            if (!p.getEquipment(s).isAir()) bad.append(" wears ").append(p.getEquipment(s).material().name());
        if (!p.getInventory().getCursorItem().isAir()) bad.append(" cursor item");
        if (p.getOpenInventory() != null) bad.append(" open window");
        if (p.getAdditionalHearts() > 0) bad.append(" gold hearts");
        check(bad.isEmpty(), when + ": nothing left over" + bad);
    }

    static Player player(String name) {
        await(() -> online(name) != null, 10);
        Player p = online(name);
        await(() -> p.getInstance() != null, 5);
        sleep(700);
        return p;
    }

    private static Player online(String name) { return MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name); }

    static <T> T onTick(Supplier<T> body) {
        CompletableFuture<T> out = new CompletableFuture<>();
        MinecraftServer.getSchedulerManager().scheduleNextTick(() -> {
            try { out.complete(body.get()); } catch (Throwable t) { out.completeExceptionally(t); }
        });
        return out.join();
    }

    static void await(BooleanSupplier done, int seconds) {
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (!done.getAsBoolean() && System.currentTimeMillis() < until) sleep(50);
    }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    static void check(boolean ok, String what) {
        if (!ok) failures++;
        System.out.println("[play] " + (ok ? "ok      " : "NOT OK  ") + what);
    }
}
