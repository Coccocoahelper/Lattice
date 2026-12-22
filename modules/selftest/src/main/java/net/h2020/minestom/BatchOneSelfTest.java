package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandManager;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.ConsoleSender;
import net.minestom.server.command.builder.CommandResult;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.ItemEntity;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.SystemChatPacket;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Self-tests for batch 1: command surface, lobby/chat/profile parity and config wiring. */
final class BatchOneSelfTest {

    private BatchOneSelfTest() { }

    static void run(MapCatalog catalog, CommandManager cm, ConsoleSender console) {
        commands(catalog, cm, console);
        lobby(cm);
        bots(cm, console);
        config(cm);
    }

    // ---------------------------------------------------------------- fake game

    private static final class TestGame implements LatticeGame {
        final InstanceContainer instance;
        final String id, family;
        String state = "PLAYING";
        boolean left;
        Pos spectator;
        TestGame(String id, String family, InstanceContainer instance, Pos spectator) {
            this.id = id; this.family = family; this.instance = instance; this.spectator = spectator;
        }
        @Override public String report() { return "TestGame " + id; }
        @Override public String family() { return family; }
        @Override public String gameId() { return id; }
        @Override public String gameMap() { return "ParityMap"; }
        @Override public String gameState() { return state; }
        @Override public int gamePlayerCount() { return 1; }
        @Override public int maxPlayers() { return 8; }
        @Override public Instance instance() { return instance; }
        @Override public Pos spectatorSpawn() { return spectator; }
        @Override public void leave(UUID player) { left = true; }
        @Override public void shutdown() { }
    }

    private static final class CapConn extends PlayerConnection {
        final List<SendablePacket> packets = new java.util.concurrent.CopyOnWriteArrayList<SendablePacket>();
        @Override public void sendPacket(SendablePacket packet) { packets.add(packet); }
        @Override public SocketAddress getRemoteAddress() { return new InetSocketAddress("127.0.0.1", 0); }
    }

    private static Player player(String name, CapConn cap, Instance inst, Pos at, boolean track) {
        Player p = new Player(cap, new GameProfile(UUID.randomUUID(), name));
        p.setInstance(inst, at).join();
        // first spawn runs the real server's PlayerSpawnEvent listener, which routes real connections to the lobby
        if (p.getInstance() != inst) p.setInstance(inst, at).join();
        if (track) MinecraftServerPlayers.trackBot(p);
        return p;
    }

    private static void dropPlayer(Player p, boolean tracked) {
        if (p == null) return;
        try { Profiles.get(p).real = false; } catch (Throwable ignored) { }
        if (tracked) MinecraftServerPlayers.untrackBot(p);
        try { LobbyNametag.clear(p); } catch (Throwable ignored) { }
        p.remove();
    }

    private static boolean chatContains(CapConn cap, String part) {
        return chatText(cap).contains(part);
    }

    private static String chatText(CapConn cap) {
        StringBuilder sb = new StringBuilder();
        for (SendablePacket pkt : cap.packets) {
            if (pkt instanceof SystemChatPacket sc)
                sb.append(LegacyComponentSerializer.legacySection().serialize(sc.message())).append('\n');
        }
        return sb.toString();
    }

    private static boolean componentHasClick(Component c, String cmd) {
        if (c == null) return false;
        ClickEvent<?> ce = c.clickEvent();
        if (ce != null && ce.toString().contains(cmd)) return true;
        for (Component child : c.children()) if (componentHasClick(child, cmd)) return true;
        return false;
    }

    private static boolean chatHasClick(CapConn cap, String cmd) {
        for (SendablePacket pkt : cap.packets) {
            if (pkt instanceof SystemChatPacket sc && componentHasClick(sc.message(), cmd)) return true;
        }
        return false;
    }

    private static boolean waitInstance(Player p, Instance target, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (p.getInstance() == target) return true;
            try { Thread.sleep(10); } catch (InterruptedException ignored) { return p.getInstance() == target; }
        }
        return p.getInstance() == target;
    }

    private static boolean ok(CommandResult.Type t) { return t == CommandResult.Type.SUCCESS; }

    // ---------------------------------------------------------------- commands

    private static void commands(MapCatalog catalog, CommandManager cm, ConsoleSender console) {
        try {
            boolean mapsCmd = cm.commandExists("maps")
                    && ok(cm.execute(console, "maps describe bedwars_eight_one").getType());
            Bot mapsBot = new Bot("MapsCap");
            mapsBot.spawn(Lobby.instance(), Lobby.spawn());
            boolean mapsOpen = ok(cm.execute(mapsBot.entity(), "maps").getType())
                    && mapsBot.entity().getOpenInventory() instanceof Inventory mi && MapSelectorMenu.isMenu(mi);
            if (mapsBot.entity().getOpenInventory() != null) mapsBot.entity().closeInventory();
            mapsBot.remove();

            CapConn helpCap = new CapConn();
            Player helpP = player("HelpCap", helpCap, Lobby.instance(), Lobby.spawn(), false);
            helpP.setPermissionLevel(2);
            helpCap.packets.clear();
            boolean helpCmd = ok(cm.execute(helpP, "help").getType())
                    && chatHasClick(helpCap, "/play bedwars_eight_one");
            dropPlayer(helpP, false);

            boolean lobbyConfirm = false, lobbyTarget = false;
            {
                CapConn lcap = new CapConn();
                InstanceContainer gi = MinecraftServer.getInstanceManager().createInstanceContainer();
                TestGame pg = new TestGame("parity_lobby", "BEDWARS", gi, new Pos(0, 64, 0));
                Games.current().add(gi, pg);
                Player lp = player("LobbyCap", lcap, gi, new Pos(0, 64, 0), false);
                pg.left = false;
                lp.setGameMode(GameMode.SURVIVAL);
                boolean c1 = ok(cm.execute(lp, "lobby bedwars").getType());
                boolean c2 = chatContains(lcap, "Are you sure?");
                boolean c3 = lp.getInstance() == gi;
                boolean c4 = !pg.left;
                boolean first = c1 && c2 && c3 && c4;
                boolean second = ok(cm.execute(lp, "lobby bedwars").getType())
                        && pg.left && waitInstance(lp, Lobby.instanceFor(Lobby.BEDWARS), 500);
                // fix family constant typo handled below
                lobbyConfirm = first;
                lobbyTarget = second;
                Games.current().remove(pg);
                dropPlayer(lp, false);
            }

            boolean spectateGame = false, spectateStop = false;
            {
                CapConn scap = new CapConn();
                InstanceContainer gi = MinecraftServer.getInstanceManager().createInstanceContainer();
                TestGame pg = new TestGame("parity_spec", "BEDWARS", gi, new Pos(0, 65, 0));
                Games.current().add(gi, pg);
                Player sp = player("SpecCap", scap, Lobby.instance(), Lobby.spawn(), false);
                boolean specExec = ok(cm.execute(sp, "spectate parity_spec").getType());
                spectateGame = specExec && waitInstance(sp, gi, 500)
                        && sp.getGameMode() == GameMode.SPECTATOR;
                boolean stopExec = ok(cm.execute(sp, "spectate").getType());
                spectateStop = stopExec && waitInstance(sp, Lobby.instance(), 500)
                        && sp.getGameMode() != GameMode.SPECTATOR;
                Games.current().remove(pg);
                dropPlayer(sp, false);
            }

            boolean duelAlias = cm.commandExists("duels") && cm.commandExists("duel")
                    && cm.getCommand("duels") == cm.getCommand("duel");
            String[] rootNames = {"games", "replay", "train", "bots", "watch", "lreload", "date", "messages",
                    "sidebar", "modes", "ping", "maptags", "maptag", "edit", "gens", "setpoi", "setspawn",
                    "npc", "arena", "lbuild", "join", "start", "end", "fill", "rank", "level", "cheaters",
                    "fillspeed", "background", "teamchest", "private", "joincode", "lat"};
            int rootsBound = 0;
            for (String r : rootNames) if (cm.commandExists(r)) rootsBound++;
            boolean rootsCmd = rootsBound == rootNames.length
                    && ok(cm.execute(console, "lat modes").getType())
                    && ok(cm.execute(console, "lattice messages").getType())
                    && ok(cm.execute(console, "games").getType());
            boolean lobbyPick = ok(cm.execute(console, "h2020 lobbypick").getType());

            boolean sidebarPreview = false;
            {
                CapConn pcap = new CapConn();
                Player pp = player("PrevCap", pcap, Lobby.instance(), Lobby.spawn(), false);
                pp.setPermissionLevel(2);
                pcap.packets.clear();
                cm.execute(pp, "h2020 sidebar preview main");
                String mainPrev = chatText(pcap);
                pcap.packets.clear();
                cm.execute(pp, "h2020 sidebar preview bedwars-lobby");
                String bwPrev = chatText(pcap);
                sidebarPreview = mainPrev.contains("Rank: ") && !mainPrev.contains("%rank%")
                        && mainPrev.contains("Players: ") && !mainPrev.contains("%players%")
                        && bwPrev.contains("Total Wins: ") && !bwPrev.contains("%bw_wins%");
                dropPlayer(pp, false);
            }

            boolean setspawnWorld = false;
            {
                String oldProp = System.getProperty("lattice.config");
                Pos oldBw = Lobby.spawnFor(Lobby.BEDWARS);
                Path tmp = Path.of("run", "selftest-setspawn-world.yml");
                try {
                    Files.writeString(tmp,
                            "maps:\n  bedwars-lobby-world: swofty_lobby_bedwars\ncore:\n  date: 07/14/20\n");
                    System.setProperty("lattice.config", tmp.toString());
                    cm.execute(console, "h2020 setspawn 1.5 70 2.5 90 swofty_lobby_bedwars");
                    Pos got = Lobby.savedSpawn(Lobby.BEDWARS);
                    setspawnWorld = got != null && Math.abs(got.x() - 1.5) < 1e-6
                            && Math.abs(got.y() - 70) < 1e-6 && Math.abs(got.z() - 2.5) < 1e-6;
                } finally {
                    if (oldProp == null) System.clearProperty("lattice.config");
                    else System.setProperty("lattice.config", oldProp);
                    LatticeConfig.reload();
                    Lobby.setSpawn(Lobby.BEDWARS, oldBw);
                    try { Files.deleteIfExists(tmp); } catch (Throwable ignored) { }
                }
            }
            System.out.println("[selftest] batch1 commands: maps=" + mapsCmd + " mapsOpen=" + mapsOpen
                    + " help=" + helpCmd + " lobbyConfirm=" + lobbyConfirm + " lobbyTarget=" + lobbyTarget
                    + " spectate=" + spectateGame + " spectateStop=" + spectateStop
                    + " duelAlias=" + duelAlias + " roots=" + rootsBound + "/" + rootNames.length
                    + " rootsCmd=" + rootsCmd + " lobbypick=" + lobbyPick
                    + " sidebarPreview=" + sidebarPreview + " setspawnWorld=" + setspawnWorld
                    + " (expect all true)");
        } catch (Throwable t) {
            System.out.println("[selftest] batch1 commands FAILED: " + t);
            t.printStackTrace();
        }
    }

    // ---------------------------------------------------------------- lobby / chat / profile

    private static void lobby(CommandManager cm) {
        try {
            // chat formatting
            Bot chatBot = new Bot("ChatCap");
            chatBot.spawn(Lobby.instanceFor(Lobby.BEDWARS), Lobby.spawnFor(Lobby.BEDWARS));
            Bot chatOther = new Bot("ChatOther");
            chatOther.spawn(Lobby.instance(), Lobby.spawn());
            Profiles.Profile cprof = Profiles.get(chatBot.entity());
            cprof.rank = Rank.MVP_PLUS;
            cprof.plusColor = "RED";
            cprof.bwStar = 5;
            Profiles.Profile oprof = Profiles.get(chatOther.entity());
            List<Player> recips = new ArrayList<Player>(Arrays.asList(chatBot.entity(), chatOther.entity()));
            net.minestom.server.event.player.PlayerChatEvent ev =
                    new net.minestom.server.event.player.PlayerChatEvent(chatBot.entity(), recips, "\u00a7ctest");
            net.minestom.server.event.EventDispatcher.callCancellable(ev, () -> { });
            String fmt = LegacyComponentSerializer.legacySection().serialize(ev.getFormattedMessage());
            boolean chatBedwars = fmt.contains("\u00a77[5\u2735] ") && fmt.contains("\u00a7b[MVP\u00a7c+\u00a7b] ChatCap\u00a7f: ")
                    && fmt.contains("test") && !fmt.contains("\u00a7ctest")
                    && ev.getRecipients().size() == 1 && ev.getRecipients().contains(chatBot.entity());
            chatBot.entity().setInstance(Lobby.instanceFor(Lobby.SKYWARS), Lobby.spawnFor(Lobby.SKYWARS)).join();
            cprof.swLevel = 12;
            List<Player> recips2 = new ArrayList<Player>(Arrays.asList(chatBot.entity(), chatOther.entity()));
            net.minestom.server.event.player.PlayerChatEvent ev2 =
                    new net.minestom.server.event.player.PlayerChatEvent(chatBot.entity(), recips2, "hi");
            net.minestom.server.event.EventDispatcher.callCancellable(ev2, () -> { });
            String fmt2 = LegacyComponentSerializer.legacySection().serialize(ev2.getFormattedMessage());
            boolean chatSkywars = fmt2.contains("\u00a76[12\u22c6] ");
            chatBot.remove();
            chatOther.remove();

            // family sidebars
            Profiles.Profile sp = new Profiles.Profile(new UUID(1, 2), "SideProfile");
            sp.lobbyNumber = 3;
            sp.bwStar = 12; sp.bwExp = 300; sp.bwCoins = 1500; sp.bwWins = 4; sp.bwKills = 9;
            sp.swLevel = 12; sp.swExpProgressPct = 40; sp.swCoins = 500; sp.swSouls = 3; sp.swTokens = 9;
            List<String> bwLines = LobbySidebar.lines(sp, Lobby.BEDWARS, 1);
            List<String> swLines = LobbySidebar.lines(sp, Lobby.SKYWARS, 1);
            List<String> duelsLines = LobbySidebar.lines(sp, Lobby.DUELS, 1);
            boolean familyBoards = bwLines.size() >= 10 && bwLines.get(0).contains("bedwarslobby3")
                    && bwLines.stream().anyMatch(l -> l.contains("12\u2735"))
                    && bwLines.stream().anyMatch(l -> l.contains("Total Wins: "))
                    && swLines.stream().anyMatch(l -> l.contains("Your Level: "))
                    && duelsLines.stream().anyMatch(l -> l.contains("Duels:"));

            // lobby pick routing by mostRecentLobbyFamily + stored choice
            CapConn pickCap = new CapConn();
            Player pickP = player("PickCap", pickCap, Lobby.instance(), Lobby.spawn(), false);
            Profiles.Profile pprof = Profiles.get(pickP);
            pprof.setLobbyFor("BEDWARS", Lobby.spawnKey(Lobby.BEDWARS));
            pprof.lobbyPickedAt.put("bedwars", System.currentTimeMillis());
            Lobby.send(pickP);
            boolean pickRouted = waitInstance(pickP, Lobby.instanceFor(Lobby.BEDWARS), 500)
                    && "bedwars".equals(pprof.mostRecentLobbyFamily())
                    && LobbySidebar.boardOf(pickP.getUuid()).equals(Lobby.BEDWARS);
            pprof.setLobbyFor("BEDWARS", null);
            Lobby.send(pickP, Lobby.MAIN);
            dropPlayer(pickP, false);
            LobbySidebar.hide(pickP);

            // NPC holograms, counts, per-viewer 56 block range, click cooldown
            LobbyNpcs mainNpcs = Lobby.npcsFor(Lobby.MAIN);
            net.minestom.server.entity.Entity npc = mainNpcs == null || mainNpcs.all().isEmpty() ? null
                    : mainNpcs.all().get(0);
            NpcHologram holo = npc == null ? null : mainNpcs.hologramOf(npc);
            boolean npcHolo = holo != null && holo.lines().size() == 3
                    && holo.lines().get(1).contains("CLICK TO PLAY")
                    && holo.lines().get(2).contains("Players");
            if (mainNpcs != null) mainNpcs.refreshCounts();
            boolean npcRange = false, npcCooldown = false;
            if (npc != null && mainNpcs != null) {
                CapConn ncap = new CapConn();
                Pos near = npc.getPosition().add(2, 0, 0);
                Player np = player("NpcView", ncap, npc.getInstance(), near, false);
                mainNpcs.tick();
                boolean shownNear = mainNpcs.isTracking(npc, np);
                np.teleport(npc.getPosition().add(80, 0, 0)).join();
                mainNpcs.tick();
                boolean hiddenFar = !mainNpcs.isTracking(npc, np);
                npcRange = shownNear && hiddenFar;
                npcCooldown = LobbyNpcs.clickAllowed(np) && !LobbyNpcs.clickAllowed(np);
                dropPlayer(np, false);
                LobbyNpcs.clickAllowed(new Player(new CapConn(), new GameProfile(UUID.randomUUID(), "ClickReset")));
            }

            // visibility persists on the profile
            CapConn vcap = new CapConn();
            Player vp = player("VisCap", vcap, Lobby.instance(), Lobby.spawn(), false);
            Profiles.Profile vprof = Profiles.get(vp);
            vprof.playersHidden = false;
            LobbyVisibility.sync(vp);
            boolean visStart = !LobbyVisibility.isHidden(vp.getUuid());
            vprof.playersHidden = true;
            LobbyVisibility.sync(vp);
            boolean visSync = LobbyVisibility.isHidden(vp.getUuid());
            vprof.playersHidden = false;
            LobbyVisibility.sync(vp);
            boolean visClear = !LobbyVisibility.isHidden(vp.getUuid());
            dropPlayer(vp, false);
            Bot visBot = new Bot("VisBot");
            visBot.spawn(Lobby.instance(), Lobby.spawn());
            Profiles.Profile vbProf = Profiles.get(visBot.entity());
            vbProf.playersHidden = false;
            boolean vb = LobbyVisibility.toggle(visBot.entity());
            boolean visToggle = vb && vbProf.playersHidden;
            visBot.remove();

            // lobby XP bar + rank nametag prefix
            CapConn xcap = new CapConn();
            Player xp = player("XpCap", xcap, Lobby.instance(), Lobby.spawn(), false);
            Profiles.Profile xprof = Profiles.get(xp);
            xprof.rank = Rank.MVP_PLUS;
            xprof.networkLevel = 42;
            xprof.levelProgress = 0.5;
            Lobby.enter(xp, Lobby.MAIN);
            boolean xpBar = xp.getLevel() == 42 && Math.abs(xp.getExp() - 0.5f) < 0.01f;
            boolean nametag = MinecraftServer.getTeamManager().getTeam("lb_" + xp.getUuid().toString().substring(0, 8)) != null;
            LobbyNametag.clear(xp);
            LobbySidebar.hide(xp);
            dropPlayer(xp, false);

            // MVP+ / MVP++ join broadcasts
            CapConn bcap = new CapConn(), b2cap = new CapConn();
            Player bsender = player("BroadSender", bcap, Lobby.instance(), Lobby.spawn(), true);
            Player bobs = player("BroadObs", b2cap, Lobby.instance(), Lobby.spawn(), true);
            Profiles.Profile sprof = Profiles.get(bsender);
            sprof.rank = Rank.MVP_PLUS;
            sprof.plusColor = "RED";
            b2cap.packets.clear();
            Lobby.broadcastJoin(bsender);
            boolean joinMvp = chatContains(b2cap, "joined the lobby!") && chatContains(b2cap, "[MVP\u00a7c+\u00a7b]");
            sprof.rank = Rank.MVP_PLUS_PLUS;
            b2cap.packets.clear();
            Lobby.broadcastJoin(bsender);
            boolean joinMvpPlusPlus = chatContains(b2cap, "\u00a7b>\u00a7c>\u00a7a>\u00a7r ")
                    && chatContains(b2cap, "joined the lobby!");
            dropPlayer(bsender, true);
            dropPlayer(bobs, true);

            // lobby protection: drop/pickup/container/flight + world settings
            CapConn protCap = new CapConn();
            Player prot = player("ProtCap", protCap, Lobby.instance(), Lobby.spawn(), false);
            net.minestom.server.event.item.ItemDropEvent dropEv =
                    new net.minestom.server.event.item.ItemDropEvent(prot, ItemStack.of(Material.DIAMOND, 1));
            net.minestom.server.event.EventDispatcher.callCancellable(dropEv, () -> { });
            ItemEntity ie = new ItemEntity(ItemStack.of(Material.DIAMOND, 1));
            ie.setPickupDelay(java.time.Duration.ZERO);
            ie.setInstance(Lobby.instance(), prot.getPosition().add(0, 1, 0)).join();
            net.minestom.server.event.item.PickupItemEvent pickEv =
                    new net.minestom.server.event.item.PickupItemEvent(prot, ie);
            net.minestom.server.event.EventDispatcher.callCancellable(pickEv, ie::remove);
            ie.remove();
            Pos chPos = prot.getPosition();
            net.minestom.server.event.player.PlayerBlockInteractEvent chestEv =
                    new net.minestom.server.event.player.PlayerBlockInteractEvent(prot,
                            net.minestom.server.entity.PlayerHand.MAIN, Lobby.instance(), Block.CHEST,
                            new net.minestom.server.coordinate.BlockVec(chPos.blockX(), chPos.blockY(), chPos.blockZ()),
                            new net.minestom.server.coordinate.Vec(chPos.x(), chPos.y() + 0.5, chPos.z()),
                            net.minestom.server.instance.block.BlockFace.NORTH);
            MinecraftServer.getGlobalEventHandler().call(chestEv);
            prot.setAllowFlying(true);
            prot.setFlying(true);
            MinecraftServer.getGlobalEventHandler().call(
                    new net.minestom.server.event.player.PlayerStartFlyingEvent(prot));
            boolean flightBlocked = !prot.isFlying() && !prot.isAllowFlying();
            boolean protection = dropEv.isCancelled() && pickEv.isCancelled() && chestEv.isCancelled() && flightBlocked;
            boolean worldSettings = "false".equals(LobbyWorldSettings.rules().get(
                    net.minestom.server.instance.gamerule.GameRuleKeys.PVP))
                    && "false".equals(LobbyWorldSettings.rules().get(
                            net.minestom.server.instance.gamerule.GameRuleKeys.ADVANCE_TIME));
            LobbyWorldSettings.applyAll();
            dropPlayer(prot, false);

            // tab filter per world
            CapConn tcap1 = new CapConn(), tcap2 = new CapConn(), tcap3 = new CapConn();
            Player tv1 = player("TabView", tcap1, Lobby.instance(), Lobby.spawn(), true);
            Player tv2 = player("TabSame", tcap2, Lobby.instance(), Lobby.spawn(), true);
            Player tv3 = player("TabOther", tcap3, Lobby.instanceFor(Lobby.BEDWARS), Lobby.spawnFor(Lobby.BEDWARS), true);
            TabFilter.resetForTest();
            TabFilter.refresh(tv1);
            java.util.Set<UUID> shown = TabFilter.shownFor(tv1.getUuid());
            boolean tabFilter = shown.contains(tv1.getUuid()) && shown.contains(tv2.getUuid())
                    && !shown.contains(tv3.getUuid());
            int tabShown = shown.size();
            StringBuilder tabDbg = new StringBuilder();
            for (String n : new String[]{"TabView", "TabSame", "TabOther"})
                for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
                    if (o.getUsername().equals(n)) tabDbg.append(n).append("=")
                            .append(o.getInstance() == Lobby.instance() ? "main"
                                    : o.getInstance() == Lobby.instanceFor(Lobby.BEDWARS) ? "bw" : "other").append(" ");
            int onlineNow = MinecraftServer.getConnectionManager().getOnlinePlayerCount();
            dropPlayer(tv1, true);
            dropPlayer(tv2, true);
            dropPlayer(tv3, true);

            // playtime awarder
            InstanceContainer pgInst = MinecraftServer.getInstanceManager().createInstanceContainer();
            TestGame pgame = new TestGame("playtime_test", "BEDWARS", pgInst, new Pos(0, 64, 0));
            Games.current().add(pgInst, pgame);
            CapConn ptCap = new CapConn();
            Player pt = player("PlayCap", ptCap, pgInst, new Pos(0, 64, 0), true);
            Profiles.Profile ptProf = Profiles.get(pt);
            ptProf.bwStar = 0;
            ptProf.bwExp = 0;
            int paid = PlaytimeAwarder.award(Games.current());
            boolean playtime = paid >= 1 && ptProf.bwExp == 15;
            int ptOnline = MinecraftServer.getConnectionManager().getOnlinePlayerCount();
            Games.current().remove(pgame);
            dropPlayer(pt, true);

            // profile menu extra fields/buttons and game menu decoration
            Bot uiBot = new Bot("UiCap");
            uiBot.spawn(Lobby.instance(), Lobby.spawn());
            LobbyMenus.openProfile(uiBot.entity());
            Inventory profInv = uiBot.entity().getOpenInventory() instanceof Inventory pi ? pi : null;
            boolean profileMenu = false;
            if (profInv != null) {
                String info = profInv.getItemStack(13).get(net.minestom.server.component.DataComponents.LORE) == null
                        ? "" : profInv.getItemStack(13).get(net.minestom.server.component.DataComponents.LORE)
                        .stream().map(Component::toString).reduce("", (a, b) -> a + b);
                String infoLegacy = LegacyComponentSerializer.legacySection().serialize(
                        profInv.getItemStack(13).get(net.minestom.server.component.DataComponents.CUSTOM_NAME));
                List<Component> infoLore = profInv.getItemStack(13).get(net.minestom.server.component.DataComponents.LORE);
                StringBuilder loreAll = new StringBuilder();
                if (infoLore != null) for (Component c : infoLore)
                    loreAll.append(LegacyComponentSerializer.legacySection().serialize(c));
                profileMenu = loreAll.toString().contains("Experience until next Level")
                        && loreAll.toString().contains("Quests Completed")
                        && loreAll.toString().contains("Karma")
                        && !profInv.getItemStack(30).isAir() && !profInv.getItemStack(31).isAir()
                        && !profInv.getItemStack(32).isAir() && !profInv.getItemStack(33).isAir();
                uiBot.entity().closeInventory();
            }
            LobbyMenus.openGameMenu(uiBot.entity());
            Inventory gameInv = uiBot.entity().getOpenInventory() instanceof Inventory gi2 ? gi2 : null;
            boolean gameMenu = false;
            if (gameInv != null) {
                String replayName = LegacyComponentSerializer.legacySection().serialize(
                        gameInv.getItemStack(16).get(net.minestom.server.component.DataComponents.CUSTOM_NAME));
                gameMenu = !gameInv.getItemStack(15).isAir() && !gameInv.getItemStack(34).isAir()
                        && !gameInv.getItemStack(22).isAir() && replayName.contains("Replays");
                uiBot.entity().closeInventory();
            }
            uiBot.remove();

            // practice sidebar + command surface + editor
            CapConn prCap = new CapConn();
            Player prP = player("PracCap", prCap, Lobby.instance(), Lobby.spawn(), true);
            prCap.packets.clear();
            boolean pracCmdRes = ok(cm.execute(prP, "practice bow bots 2").getType());
            boolean pracMsg = chatContains(prCap, "batch-2");
            boolean pracGame = Games.current().gameAt(prP.getInstance()) instanceof PracticeGame;
            String pracBoard = LobbySidebar.boardOf(prP.getUuid());
            boolean practiceStart = pracCmdRes && pracMsg && pracGame && "practice".equals(pracBoard);
            boolean practiceStats = ok(cm.execute(prP, "practice stats").getType());
            boolean pracLeaveRes = ok(cm.execute(prP, "practice leave").getType());
            boolean practiceLeave = pracLeaveRes && waitInstance(prP, Lobby.instance(), 500);
            cm.execute(cm.getConsoleSender(), "practice stop");
            dropPlayer(prP, true);

            Path tplFile = BedDefenceTemplates.path();
            byte[] tplBefore = Files.isRegularFile(tplFile) ? Files.readAllBytes(tplFile) : null;
            boolean editor = false;
            try {
                Bot edBot = new Bot("DefEdit");
                edBot.spawn(Lobby.instance(), Lobby.spawn());
                boolean editCmd = ok(cm.execute(edBot.entity(), "practice beddefence edit selfdef").getType());
                long edWait = System.currentTimeMillis() + 500;
                while (edBot.entity().getInstance() == Lobby.instance() && System.currentTimeMillis() < edWait) {
                    try { Thread.sleep(10); } catch (InterruptedException ignored) { break; }
                }
                boolean inEditor = edBot.entity().getGameMode() == GameMode.CREATIVE
                        && edBot.entity().getInstance() != Lobby.instance();
                if (inEditor) edBot.entity().getInstance().setBlock(0, 66, 0, Block.fromKey("minecraft:red_wool"));
                boolean saveCmd = ok(cm.execute(edBot.entity(), "practice beddefence save").getType());
                boolean saved = BedDefenceTemplates.has("selfdef");
                boolean listCmd = ok(cm.execute(edBot.entity(), "practice beddefence list").getType());
                boolean useCmd = ok(cm.execute(edBot.entity(), "practice beddefence use selfdef").getType())
                        && "selfdef".equalsIgnoreCase(BedDefenceTemplates.activeId());
                boolean delCmd = ok(cm.execute(edBot.entity(), "practice beddefence delete selfdef").getType())
                        && !BedDefenceTemplates.has("selfdef");
                editor = editCmd && inEditor && saveCmd && saved && listCmd && useCmd && delCmd;
                edBot.remove();
            } finally {
                if (tplBefore == null) { try { Files.deleteIfExists(tplFile); } catch (Throwable ignored) { } }
                else { try { Files.write(tplFile, tplBefore); } catch (Throwable ignored) { } }
                BedDefenceTemplates.clearForTest();
                BedDefenceTemplates.load();
            }

            System.out.println("[selftest] batch1 lobby/chat/profile: chatBw=" + chatBedwars
                    + " chatSw=" + chatSkywars + " familyBoards=" + familyBoards
                    + " pickRoute=" + pickRouted + " npcHolo=" + npcHolo + " npcRange=" + npcRange
                    + " npcCooldown=" + npcCooldown + " vis=" + (visStart && visSync && visClear && visToggle)
                    + " xpBar=" + xpBar + " nametag=" + nametag
                    + " joinMvp=" + joinMvp + " joinMvpPlusPlus=" + joinMvpPlusPlus
                    + " protection=" + protection + " worldSettings=" + worldSettings
                    + " tabFilter=" + tabFilter + "(shown=" + tabShown + ",online=" + onlineNow + ","
                    + tabDbg + ") playtime=" + playtime
                    + "(paid=" + paid + ",exp=" + ptProf.bwExp + ",online=" + ptOnline + ")"
                    + " profileMenu=" + profileMenu + " gameMenu=" + gameMenu
                    + " practice=" + (practiceStart && practiceStats && practiceLeave)
                    + "(cmd=" + pracCmdRes + ",msg=" + pracMsg + ",game=" + pracGame
                    + ",board=" + pracBoard + ",stats=" + practiceStats + ",leave=" + practiceLeave + ")"
                    + " practiceEditor=" + editor + " (expect all true)");
        } catch (Throwable t) {
            System.out.println("[selftest] batch1 lobby/chat/profile FAILED: " + t);
            t.printStackTrace();
        }
    }

    // ---------------------------------------------------------------- bots / qanswer / practice command

    private static void bots(CommandManager cm, ConsoleSender console) {
        try {
            CapConn cap = new CapConn();
            Player probe = player("ProbeCap", cap, Lobby.instance(), Lobby.spawn(), true);
            String[] cmds = {"bot pvp", "bot zest", "bot neo", "bot navtrace off", "bot navfix 255",
                    "bot navdebug off", "bot fps 5", "bot menutest", "bot pltest", "bot shoptest",
                    "bot ml placeoutcome", "bot ml probe ProbeCap", "bot ml checkpoint list",
                    "bot ml checkpoint save selfck", "bot ml checkpoint load selfck",
                    "bot ml checkpoint delete selfck", "bot list", "bot help"};
            int okCount = 0;
            for (String c : cmds) if (ok(cm.execute(console, c).getType())) okCount++;
            boolean botSubs = okCount == cmds.length && BotsModule.mouseFramesPerTick == 5;
            cm.execute(console, "bot fps 6");

            long id = net.h2020.minestom.ai.ml.ServerQuestions.askPublic(
                    net.h2020.minestom.ai.compat.entity.Player.of(probe), 0);
            boolean clickable = id > 0 && chatHasClick(cap, "/qanswer ");
            cap.packets.clear();
            boolean qans = ok(cm.execute(probe, "qanswer " + id + " 1").getType())
                    && net.h2020.minestom.ai.ml.ServerQuestions.pendingId(
                            net.h2020.minestom.ai.compat.entity.Player.of(probe)) == 0L;
            long id2 = net.h2020.minestom.ai.ml.ServerQuestions.askPublic(
                    net.h2020.minestom.ai.compat.entity.Player.of(probe), 0);
            cm.execute(console, "bot ml reset");
            boolean resetClears = net.h2020.minestom.ai.ml.ServerQuestions.pendingId(
                    net.h2020.minestom.ai.compat.entity.Player.of(probe)) == 0L;
            dropPlayer(probe, true);
            System.out.println("[selftest] batch1 bots/qanswer: botSubs=" + botSubs + " (" + okCount + "/"
                    + cmds.length + ") clickable=" + clickable + " qanswer=" + qans
                    + " resetClears=" + resetClears + " (expect all true)");
        } catch (Throwable t) {
            System.out.println("[selftest] batch1 bots/qanswer FAILED: " + t);
            t.printStackTrace();
        }
    }

    // ---------------------------------------------------------------- config

    private static void config(CommandManager cm) {
        String oldProp = System.getProperty("lattice.config");
        try {
            Path dir = Files.createTempDirectory("lattice-batch1-cfg-");
            Path cfg = dir.resolve("config.yml");
            Files.writeString(cfg, "maps:\n  main-lobby-world: swofty_lobby_main\n"
                    + "core:\n  date: 07/14/20\n"
                    + "  fake-player-counts: false\n"
                    + "  bot-churn:\n    requeue-chance: 0.11\n    lobby-chance: 0.22\n"
                    + "    leave-after-elimination: 0.33\n"
                    + "bots:\n  fetchSkins: false\n  skinSources: [Alpha, Beta]\n"
                    + "bots-ai:\n  path-budget-micros: 1234\n  raycasts-per-tick: 111\n"
                    + "quick-buy:\n  cache-api: \"https://example.invalid/api\"\n"
                    + "bedwars:\n  fake-player-counts: true\n"
                    + "skywars:\n  fake-player-counts: true\n");
            System.setProperty("lattice.config", cfg.toString());
            LatticeConfig.reload();
            LatticeConfig.Config c = LatticeConfig.get();
            net.h2020.minestom.ai.compat.plugin.java.JavaPlugin jp =
                    new net.h2020.minestom.ai.compat.plugin.java.JavaPlugin();
            net.h2020.minestom.ai.compat.configuration.ConfigurationSection ai = jp.getConfig() == null
                    ? null : jp.getConfig().getConfigurationSection("bots-ai");
            boolean cfgOk = !c.fetchSkins && c.skinSources.equals(List.of("Alpha", "Beta"))
                    && c.botsAiPathBudgetMicros == 1234 && c.botsAiRaycastsPerTick == 111
                    && "https://example.invalid/api".equals(c.quickBuyCacheApi)
                    && c.bedwarsFakePlayerCounts && c.skywarsFakePlayerCounts
                    && c.requeueChance == 0.11 && c.lobbyChance == 0.22 && c.leaveAfterElimination == 0.33
                    && ai != null && ai.getLong("path-budget-micros", 0) == 1234
                    && ai.getInt("raycasts-per-tick", 0) == 111;
            boolean applied = BotQueueFiller.requeueChance() == 0.11
                    && BotQueueFiller.lobbyChance() == 0.22
                    && BotQueueFiller.leaveAfterElimination() == 0.33;
            boolean fakeCounts = PlayerCounts.count(GameModes.byId("bedwars_eight_one")) > 8000
                    && PlayerCounts.count(GameModes.byId("solo_normal")) > 3000
                    && PlayerCounts.decorative(1000, 1) == 0;
            try (java.util.stream.Stream<Path> w = Files.walk(dir)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Throwable ignored) { }
                });
            }
            System.out.println("[selftest] batch1 config: keys=" + cfgOk + " churnApplied=" + applied
                    + " fakeCounts=" + fakeCounts + " (expect all true)");
        } catch (Throwable t) {
            System.out.println("[selftest] batch1 config FAILED: " + t);
            t.printStackTrace();
        } finally {
            if (oldProp == null) System.clearProperty("lattice.config");
            else System.setProperty("lattice.config", oldProp);
            LatticeConfig.reload();
            LobbySidebar.applyConfig();
            BedwarsSettings.reload();
        }
    }
}
