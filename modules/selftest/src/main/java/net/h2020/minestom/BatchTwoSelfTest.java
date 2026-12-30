package net.h2020.minestom;

import net.h2020.api.core.LastGame;
import net.h2020.api.core.PlayAgainFlow;
import net.h2020.api.game.events.GameEvents;
import net.h2020.api.game.events.GameKillEvent;
import net.h2020.api.game.events.GameStateChangeEvent;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.item.ItemStack;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Self-tests for batch 2: SkyWars, Duels, Practice and Bed Wars gameplay parity. */
final class BatchTwoSelfTest {

    private BatchTwoSelfTest() { }

    static void run(MapCatalog catalog) {
        skywars(catalog);
        duels(catalog);
        practice();
        bedwars(catalog);
    }

    private static Arena arena(MapInfo map) {
        return new Arena(map, MinecraftServer.getInstanceManager().createInstanceContainer(),
                Path.of(System.getProperty("lattice.slime", "slime_worlds")));
    }

    private static Bot bot(String name, InstanceContainer instance, Pos at) {
        Bot b = new Bot(name);
        b.spawn(instance, at);
        return b;
    }

    // ---------------------------------------------------------------- SkyWars

    private static void skywars(MapCatalog catalog) {
        AtomicInteger kills = new AtomicInteger(), states = new AtomicInteger();
        GameEvents.register(GameKillEvent.class, e -> kills.incrementAndGet());
        GameEvents.register(GameStateChangeEvent.class, e -> states.incrementAndGet());
        try {
            MapInfo sw = catalog.resolve("skywars/Mountain Top");
            if (sw == null) sw = catalog.arenas("SKYWARS").get(0);
            Arena a = arena(sw);
            SkywarsGame teams = new SkywarsGame(a, false, "teams_normal");
            UUID p1 = UUID.randomUUID(), p2 = UUID.randomUUID(), p3 = UUID.randomUUID(), p4 = UUID.randomUUID();
            teams.join(p1); teams.join(p2); teams.join(p3); teams.join(p4);
            boolean paired = teams.teamIndex(p1) == teams.teamIndex(p2) && teams.teamIndex(p3) == teams.teamIndex(p4)
                    && teams.teamIndex(p1) != teams.teamIndex(p3);
            int expectMax = Math.min(teams.spawnCount() * 2, 16);
            System.out.println("[selftest] skywars teams: size=" + teams.teamSize() + " paired=" + paired
                    + " maxPlayers=" + teams.maxPlayers() + " (expect 2, true, " + expectMax + ")"
                    + " cages=" + teams.cageCount());
            teams.forceStart();
            boolean teamFall = teams.fallProtected(p1) && teams.alive().size() == 4;
            System.out.println("[selftest] skywars team start: cagesOpen=" + teams.cagesOpen()
                    + " fallProtect=" + teamFall + " cages=" + teams.cageCount()
                    + " (expect true, true, 0)");

            // solo cage UX, title, kill flow, summary and events
            Arena a2 = arena(sw);
            SkywarsGame solo = new SkywarsGame(a2, false, "solo_normal");
            Bot killer = bot("SwK2", a2.instance(), a2.defaultSpawn());
            Bot victim = bot("SwV2", a2.instance(), a2.defaultSpawn());
            kills.set(0); states.set(0);
            solo.join(killer.uuid());
            boolean cageBow = killer.entity().getInventory().getItemStack(0).material()
                    == net.minestom.server.item.Material.BOW;
            boolean cageBed = killer.entity().getInventory().getItemStack(8).material()
                    == net.minestom.server.item.Material.RED_BED;
            solo.join(victim.uuid());
            solo.forceStart();
            String cageTitle = Titles.last(killer.uuid()) == null ? "" : Titles.last(killer.uuid())[0];
            boolean openedTitle = cageTitle.contains("Cages opened");
            boolean soloFall = solo.fallProtected(killer.uuid()) && solo.fallProtected(victim.uuid());
            solo.recordDamage(victim.uuid(), killer.uuid(), false);
            boolean ended = solo.handleDeath(victim.entity());
            String summary = String.join("|", solo.summaryLines());
            boolean summaryOk = summary.contains("Winner") && summary.contains("1st Killer");
            boolean swEvents = kills.get() >= 1 && states.get() >= 2;
            boolean killCredit = solo.kills(killer.uuid()) == 1;
            boolean playAgainRecorded = LastGame.of(killer.entity()) != null;
            System.out.println("[selftest] skywars cage/end: cageItems=" + (cageBow && cageBed)
                    + " openedTitle=" + openedTitle + " fallProtect=" + soloFall + " ended=" + ended
                    + " kill=" + killCredit + " summary=" + summaryOk + " events=" + swEvents
                    + " playAgain=" + playAgainRecorded + " state=" + solo.state()
                    + " (expect all true, ENDING)");
            killer.remove(); victim.remove();

            // teams friendly-fire rule
            Bot ta = bot("SwTA", a.instance(), teams.spawnFor(p1) == null ? a.defaultSpawn() : teams.spawnFor(p1));
            Bot tb = bot("SwTB", a.instance(), a.defaultSpawn());
            SkywarsGame tf = new SkywarsGame(a, false, "teams_normal");
            tf.join(ta.uuid()); tf.join(tb.uuid());
            System.out.println("[selftest] skywars friendly fire: sameTeam=" + tf.sameTeam(ta.entity(), tb.entity())
                    + " teamIndex=" + tf.teamIndex(ta.uuid()) + "," + tf.teamIndex(tb.uuid())
                    + " (expect true, equal indices)");
            ta.remove(); tb.remove();
        } catch (Throwable t) {
            System.out.println("[selftest] skywars batch2 FAILED: " + t);
            t.printStackTrace();
        }
    }

    // ---------------------------------------------------------------- Duels

    private static void duels(MapCatalog catalog) {
        AtomicInteger kills = new AtomicInteger(), states = new AtomicInteger();
        GameEvents.register(GameKillEvent.class, e -> kills.incrementAndGet());
        GameEvents.register(GameStateChangeEvent.class, e -> states.incrementAndGet());
        try {
            MapInfo dl = catalog.resolve("duels/Abstract");
            if (dl == null) dl = catalog.arenas("DUELS").get(0);
            Arena a = arena(dl);
            DuelsGame classic = new DuelsGame(a, DuelsModes.CLASSIC);
            UUID d1 = UUID.randomUUID(), d2 = UUID.randomUUID();
            kills.set(0); states.set(0);
            classic.join(d1); classic.join(d2);
            boolean countdown = classic.state() == DuelsGame.State.COUNTDOWN && classic.countdown() > 0;
            for (int i = 0; i < DuelsGame.COUNTDOWN_TICKS + 2; i++) classic.tick();
            boolean playing = classic.state() == DuelsGame.State.PLAYING;
            boolean ended = classic.playerDied(d1);
            String summary = String.join("|", classic.summaryLines());
            boolean duelsEvents = kills.get() >= 1 && states.get() >= 2;
            System.out.println("[selftest] duels flow: countdown=" + countdown + " playing=" + playing
                    + " ended=" + ended + " state=" + classic.state() + " winner=" + d2.equals(classic.winner())
                    + " summary=" + (summary.contains("Duels") && summary.contains("Winner"))
                    + " events=" + duelsEvents + " (expect all true, ENDING)");

            // boxing hits action bar path + mercy ending
            DuelsGame boxing = new DuelsGame(a, DuelsModes.BOXING);
            UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
            boxing.join(b1); boxing.join(b2); boxing.forceStart();
            boolean hit1 = boxing.onHit(b1, b2);
            int h1 = boxing.hits(b1);
            boolean mercyEnded = false;
            for (int i = 0; i < 60; i++) if (boxing.onHit(b1, b2)) { mercyEnded = true; break; }
            System.out.println("[selftest] duels boxing: firstHitEnded=" + hit1 + " hitsAfter1=" + h1
                    + " mercyEnded=" + mercyEnded + " winnerFirst=" + b1.equals(boxing.winner())
                    + " (expect false, 1, true, true)");

            // NoDebuff border warning + shrinking + explicit damage/knockback path
            DuelsGame border = new DuelsGame(a, DuelsModes.NODEBUFF);
            UUID n1 = UUID.randomUUID(), n2 = UUID.randomUUID();
            border.join(n1); border.join(n2); border.forceStart();
            for (int i = 0; i < 120 * 20; i++) border.tick();
            boolean warned = border.borderWarned();
            for (int i = 0; i < 390 * 20; i++) border.tick();
            double half = Math.round(border.borderRadius() * 100) / 100.0;
            System.out.println("[selftest] duels nodebuff border: warned=" + warned + " radiusHalf=" + half
                    + " (expect true, half way to 7)");

            // shared waiting matchmaking: second queuer joins the existing waiting duel
            InstanceContainer duelInst = MinecraftServer.getInstanceManager().createInstanceContainer();
            Arena a3 = new Arena(dl, duelInst, Path.of(System.getProperty("lattice.slime", "slime_worlds")));
            DuelsGame waiting = new DuelsGame(a3, DuelsModes.CLASSIC);
            UUID first = UUID.randomUUID();
            waiting.join(first);
            Games.current().add(duelInst, waiting);
            Bot queuer = bot("DuelQ", duelInst, new Pos(0, 64, 0));
            String joined = DuelsModule.joinWaitingGame(Games.current(), queuer.entity(),
                    GameModes.byId("duels_classic"));
            boolean shared = joined != null && waiting.slotOf(queuer.uuid()) == 1;
            System.out.println("[selftest] duels matchmaking: joinedWaiting=" + shared
                    + " players=" + waiting.gamePlayerCount() + " (expect true, 2)");
            queuer.remove();
            Games.current().remove(waiting);
        } catch (Throwable t) {
            System.out.println("[selftest] duels batch2 FAILED: " + t);
            t.printStackTrace();
        }
    }

    // ---------------------------------------------------------------- Practice

    private static void practice() {
        try {
            // practice menu subtitles + descriptions
            boolean subtitles = GameModes.defaultSubtitle(GameModes.byId("practice_bridge")) != null
                    && GameModes.defaultDescription(GameModes.byId("practice_beddefence")) != null
                    && GameModes.defaultSubtitle(GameModes.byId("practice_blockclutch")).equals("Survival");
            System.out.println("[selftest] practice menu meta: subtitles=" + subtitles + " (expect true)");

            // per-drill bot brains; bridge limited to 1
            PracticeGame bridge = new PracticeGame(GameModes.byId("practice_bridge"));
            List<Player> bs = PracticeModule.spawnBots(bridge, 3, "shift");
            String bridgeBrain = bs.isEmpty() ? "none" : brainName(bs.get(0));
            boolean bridgeOk = bs.size() == 1 && "BridgeBrain".equals(bridgeBrain);
            cleanupBots(bridge.instance());

            PracticeGame def = new PracticeGame(GameModes.byId("practice_beddefence"));
            List<Player> ds = PracticeModule.spawnBots(def, 1, "auto");
            boolean defOk = ds.size() == 1 && "DefenceBrain".equals(brainName(ds.get(0)));
            cleanupBots(def.instance());

            PracticeGame bi = new PracticeGame(GameModes.byId("practice_blockin"));
            List<Player> bis = PracticeModule.spawnBots(bi, 1, "auto");
            boolean biOk = bis.size() == 1 && "BlockInBrain".equals(brainName(bis.get(0)));
            cleanupBots(bi.instance());

            PracticeGame bc = new PracticeGame(GameModes.byId("practice_blockclutch"));
            List<Player> bcs = PracticeModule.spawnBots(bc, 1, "auto");
            boolean bcOk = bcs.size() == 1 && "ClutchBrain".equals(brainName(bcs.get(0)));
            cleanupBots(bc.instance());

            PracticeGame bow = new PracticeGame(GameModes.byId("practice_bow"));
            List<Player> bws = PracticeModule.spawnBots(bow, 1, "auto");
            boolean bowOk = bws.size() == 1 && "ArenaBrain".equals(brainName(bws.get(0)));
            cleanupBots(bow.instance());
            System.out.println("[selftest] practice bots: bridge=" + bridgeOk + " beddefence=" + defOk
                    + " blockin=" + biOk + " clutch=" + bcOk + " bow=" + bowOk
                    + " (expect all true)");

            // spectator follow-bot mode
            PracticeGame fg = new PracticeGame(GameModes.byId("practice_bridge"));
            Bot watcher = bot("PracWatch", fg.instance(), fg.spawn());
            Bot target = bot("PracTarget", fg.instance(), fg.spawn());
            fg.follow(watcher.entity(), target.entity());
            boolean follow = fg.isFollowing(watcher.entity())
                    && watcher.entity().getGameMode() == GameMode.SPECTATOR;
            System.out.println("[selftest] practice follow: following=" + follow + " (expect true)");
            watcher.remove(); target.remove();

            // damage/death reset path resets health and kit
            PracticeGame rg = new PracticeGame(GameModes.byId("practice_bridge"));
            Bot body = bot("PracBody", rg.instance(), rg.spawn());
            rg.join(body.entity());
            body.entity().setHealth(2f);
            rg.handleDeath(body.entity());
            rg.resetPlayer(body.entity());
            boolean reset = body.entity().getHealth() == 20f
                    && body.entity().getInventory().getItemStack(0).material()
                    == net.minestom.server.item.Material.SANDSTONE;
            System.out.println("[selftest] practice damage reset: health=" + body.entity().getHealth()
                    + " kit0=" + body.entity().getInventory().getItemStack(0).material().name()
                    + " ok=" + reset + " (expect true)");
            body.remove();

            // RunLog records beddefence and blockin runs
            Path tmp = Files.createTempFile("lattice-runlog-", ".jsonl");
            Files.deleteIfExists(tmp);
            Path old = RunLog.path();
            RunLog.setPathForTest(tmp);
            Bot rl = bot("RunLogBot", Lobby.instance(), Lobby.spawn());
            RunLog.record(rl.entity(), "beddefence", 2, 4200, 12, 0, 12);
            RunLog.record(rl.entity(), "blockin", 1, 1500, 4, 1, 4);
            String log = Files.isRegularFile(tmp) ? Files.readString(tmp, StandardCharsets.UTF_8) : "";
            boolean runLogOk = log.contains("\"drill\":\"beddefence\"") && log.contains("\"drill\":\"blockin\"")
                    && log.contains("\"kind\":\"bot\"");
            RunLog.setPathForTest(old);
            try { Files.deleteIfExists(tmp); } catch (Throwable ignored) { }
            rl.remove();
            System.out.println("[selftest] practice runlog: lines=" + log.lines().count() + " ok=" + runLogOk
                    + " (expect true)");
        } catch (Throwable t) {
            System.out.println("[selftest] practice batch2 FAILED: " + t);
            t.printStackTrace();
        }
    }

    private static String brainName(Player p) {
        for (Bot b : BotRegistry.all())
            if (b.entity() == p) return b.brain() == null ? "null" : b.brain().getClass().getSimpleName();
        return "missing-bot";
    }

    private static void cleanupBots(InstanceContainer instance) {
        for (Bot b : new ArrayList<Bot>(BotRegistry.all()))
            if (b.entity().getInstance() == instance) BotRegistry.remove(b);
    }

    // ---------------------------------------------------------------- Bed Wars

    private static void bedwars(MapCatalog catalog) {
        try {
            // editable shops/bedwars.yml + presets
            Path tmpDir = Files.createTempDirectory("lattice-shop-");
            ShopConfig.setDirForTest(tmpDir);
            boolean exported = ShopConfig.export() && Files.isRegularFile(ShopConfig.catalogPath());
            Files.writeString(ShopConfig.catalogPath(),
                    "wool:\n  currency: GOLD\n  price: 77\n  enabled: true\n"
                            + "stone_sword:\n  enabled: false\n", StandardCharsets.UTF_8);
            ShopConfig.load();
            boolean override = ShopItem.WOOL.price(false) == 77
                    && ShopItem.WOOL.effectiveCurrency() == ShopItem.Currency.GOLD
                    && !ShopItem.STONE_SWORD.isEnabled()
                    && !ShopMenu.itemsOf(ShopCategory.MELEE).contains(ShopItem.STONE_SWORD);
            ShopConfig.ensurePresets();
            List<String> rusher = new BedwarsToolsImpl().namedQuickBuyLayout("rusher");
            boolean presets = Files.isRegularFile(ShopConfig.presetsPath())
                    && rusher != null && !rusher.isEmpty() && "wool".equalsIgnoreCase(rusher.get(0));
            ShopConfig.setDirForTest(null);
            ShopItem.resetOverrides();
            try (java.util.stream.Stream<Path> w = Files.walk(tmpDir)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (Throwable ignored) { } });
            }
            System.out.println("[selftest] bedwars shop config: exported=" + exported + " override=" + override
                    + " presets=" + presets + " (expect all true)");

            // private game code + cap
            MapInfo bwMap = catalog.resolve("bedwars/Lighthouse");
            if (bwMap == null) bwMap = catalog.arenas("BEDWARS").get(0);
            Arena ba = arena(bwMap);
            BedwarsGame bg = new BedwarsGame(ba);
            bg.makePrivate("Lattice99", 2);
            boolean privateOk = "LATTICE99".equals(bg.privateCode()) && bg.maxPlayers() <= 2;
            Bot pb = bot("BwPriv", ba.instance(), ba.defaultSpawn());
            boolean wrongCode = bg.joinWithCode(pb.entity(), "NOPE") == null;
            boolean rightCode = bg.joinWithCode(pb.entity(), "lattice99") != null;
            pg: {
                System.out.println("[selftest] bedwars private/cap: code=" + bg.privateCode()
                        + " cap=" + bg.maxPlayers() + " wrongRefused=" + wrongCode + " codeJoined=" + rightCode
                        + " ok=" + (privateOk && wrongCode && rightCode) + " (expect true)");
            }
            pb.remove();
            bg.shutdown();

            // shared LastGame / PlayAgain record + cooldown
            Bot pa = bot("BwPlayAgain", Lobby.instance(), Lobby.spawn());
            PlayAgainFlow.record(pa.entity(), GameModes.byId("bedwars_eight_one"), "Lighthouse");
            boolean recorded = LastGame.of(pa.entity()) != null;
            LastGame.stamp(pa.entity());
            boolean cooldown = LastGame.cooldown(pa.entity()) > 0;
            pa.remove();
            System.out.println("[selftest] bedwars playagain flow: recorded=" + recorded + " cooldown=" + cooldown
                    + " (expect true)");
        } catch (Throwable t) {
            System.out.println("[selftest] bedwars batch2 FAILED: " + t);
            t.printStackTrace();
        }
    }
}
