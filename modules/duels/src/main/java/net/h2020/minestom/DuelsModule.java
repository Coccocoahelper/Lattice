package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.ArgumentWord;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.entity.Player;
import net.minestom.server.event.entity.EntityAttackEvent;
import net.minestom.server.event.entity.EntityDamageEvent;
import net.minestom.server.event.player.PlayerDeathEvent;
import net.minestom.server.event.player.PlayerRespawnEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Duels: launcher, /duel command, damage rules, kits/effects and Boxing hit counting. */
public final class DuelsModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();

        GameStart.register("DUELS", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                return startDuel(g, map, player, null, DuelsModes.CLASSIC);
            }
            @Override public String startWithMode(Games g, Player player, MapInfo map, boolean insane,
                                                  GameModes.Mode mode) {
                DuelsModes.Mode dm = DuelsModes.byId(mode.id());
                return startDuel(g, map, player, null, dm == null ? DuelsModes.CLASSIC : dm);
            }
            @Override public Object createGame(Games g, MapInfo map, GameModes.Mode mode) {
                InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
                DuelsModes.Mode dm = DuelsModes.byId(mode.id());
                DuelsGame game = new DuelsGame(new Arena(map, instance, g.slimeRoot()),
                        dm == null ? DuelsModes.CLASSIC : dm);
                g.add(instance, game);
                game.start();
                return game;
            }
            @Override public String startMode(Games g, Player player, GameModes.Mode mode) {
                DuelsModes.Mode dm = DuelsModes.byId(mode.id());
                String joined = joinWaiting(g, player, mode);
                if (joined != null) return joined;
                List<MapInfo> maps = ctx.catalog().arenas(mode);
                if (maps.isEmpty()) maps = ctx.catalog().arenas("DUELS");
                if (maps.isEmpty()) return "No Duels maps available.";
                MapInfo map = maps.get(ThreadLocalRandom.current().nextInt(maps.size()));
                return startDuel(g, map, player, null, dm == null ? DuelsModes.CLASSIC : dm);
            }
            @Override public String joinWaiting(Games g, Player player, GameModes.Mode mode) {
                DuelsModes.Mode dm = mode == null ? null : DuelsModes.byId(mode.id());
                if (dm == null) return null;
                DuelsGame best = null;
                int bestCount = -1;
                for (Object o : g.all()) {
                    if (!(o instanceof DuelsGame dg)) continue;
                    if (dg.state() != DuelsGame.State.WAITING && dg.state() != DuelsGame.State.COUNTDOWN)
                        continue;
                    if (!dg.mode().id().equalsIgnoreCase(dm.id())) continue;
                    if (dg.gamePlayerCount() >= dg.maxPlayers()) continue;
                    if (dg.slotOf(player.getUuid()) >= 0) return "You are already in that duel.";
                    if (dg.gamePlayerCount() > bestCount) { best = dg; bestCount = dg.gamePlayerCount(); }
                }
                if (best == null) return null;
                Lobby.enterGame(player);
                int slot = best.join(player.getUuid());
                if (slot < 0) return null;
                if (player.getInstance() == best.arena().instance()) player.teleport(best.spawnFor(player.getUuid()));
                else player.setInstance(best.arena().instance(), best.spawnFor(player.getUuid()));
                DuelsScoreboard board = new DuelsScoreboard(best);
                board.show(player);
                best.onSecond(board::update);
                return "Joined " + best.arena().map().name() + " (" + dm.display() + ") in slot " + slot
                        + " (" + best.gamePlayerCount() + "/2).";
            }
        });

        ctx.events().addListener(PlayerDeathEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof DuelsGame dg) {
                event.setChatMessage(Component.empty());
                Player dead = event.getPlayer();
                dg.playerDied(dead.getUuid());
                // a client asks for its own respawn; a bot has none and would take a dead body into its next duel
                MinecraftServer.getSchedulerManager().buildTask(() -> {
                    if (dead.isOnline()) dead.respawn();
                }).delay(net.minestom.server.timer.TaskSchedule.tick(1)).schedule();
            }
        });
        ctx.events().addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, event -> {
            Object game = games.gameAt(event.getPlayer().getInstance());
            if (game instanceof DuelsGame dg) dg.leave(event.getPlayer().getUuid());
        });
        ctx.events().addListener(PlayerRespawnEvent.class, event -> {
            Object any = games.gameAt(event.getPlayer().getInstance());
            Player p = event.getPlayer();
            if (any instanceof DuelsGame dg) {
                if (dg.state() != DuelsGame.State.ENDING && dg.spawnFor(p.getUuid()) != null)
                    event.setRespawnPosition(dg.spawnFor(p.getUuid()));
                else p.setGameMode(net.minestom.server.entity.GameMode.SPECTATOR);
            }
        });

        ctx.events().addListener(net.minestom.server.event.player.PlayerBlockBreakEvent.class, event -> {
            if (games.gameAt(event.getInstance()) instanceof DuelsGame dg && !dg.canBreak(event.getPlayer(), event.getBlockPosition(), event.getBlock()))
                BlockResync.deny(event);
        });

        // damage rules: no damage outside a live round, no melee in Bow, no fall damage in Sumo, and Boxing/Sumo
        // hits keep their knockback/hurt flash but restore health next tick (the Bukkit DuelsListener rules)
        final Map<UUID, Float> healthBefore = new ConcurrentHashMap<UUID, Float>();
        ctx.events().addListener(EntityDamageEvent.class, event -> {
            if (!(event.getEntity() instanceof Player victim)) return;
            Object game = games.gameAt(victim.getInstance());
            if (!(game instanceof DuelsGame dg)) return;
            if (dg.state() != DuelsGame.State.PLAYING) { event.setCancelled(true); return; }
            var dmg = event.getDamage();
            if (dg.mode().rangedOnly() && dmg.getType().name().contains("player_attack")) {
                event.setCancelled(true);
                return;
            }
            if (dg.mode().sumo() && dmg.getType().name().contains("fall")) {
                event.setCancelled(true);
                return;
            }
            if (dmg.getType().key().equals(ArrowDamage.KEY) && dmg.getAttacker() instanceof Player shooter && shooter != victim)
                ArrowDamage.tell(shooter, victim, "\u00a7f" + victim.getUsername());
            if (dg.noHealthLoss() && dmg.getAttacker() instanceof Player) {
                float hp = victim.getHealth();
                if (dmg.getAmount() >= hp) dmg.setAmount(Math.max(0.5f, hp - 1f));
                healthBefore.put(victim.getUuid(), hp);
                MinecraftServer.getSchedulerManager().buildTask(() -> {
                    Float before = healthBefore.remove(victim.getUuid());
                    if (before == null || victim.isRemoved() || victim.getHealth() <= 0) return;
                    Object gg = games.gameAt(victim.getInstance());
                    if (gg instanceof DuelsGame d2 && d2.state() != DuelsGame.State.ENDING)
                        victim.setHealth(Math.min(before, 20f));
                }).delay(TaskSchedule.tick(1)).schedule();
            }
        });

        // melee hit: Boxing counts hits, and the hit that reaches the target or the mercy lead ends the duel
        ctx.events().addListener(EntityAttackEvent.class, event -> {
            if (!(event.getEntity() instanceof Player attacker)) return;
            if (!(event.getTarget() instanceof Player victim)) return;
            Object game = games.gameAt(attacker.getInstance());
            if (!(game instanceof DuelsGame dg)) return;
            if (dg.onHit(attacker.getUuid(), victim.getUuid()))
                attacker.sendMessage(Component.text("You won the duel on hits."));
        });

        // /duel <player> [mode]  |  /duel accept|deny <player>  |  /duel <mode>  |  /duel (mode menu)
        Command duel = new Command("duel", "duels");
        ArgumentWord a1 = (ArgumentWord) ArgumentType.Word("a");
        a1.setSuggestionCallback((sender, context, suggestion) -> {
            String pre = suggestion.getInput() == null ? "" : suggestion.getInput().toLowerCase(java.util.Locale.ROOT);
            for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
                if (o.getUsername().toLowerCase(java.util.Locale.ROOT).startsWith(pre))
                    suggestion.addEntry(new SuggestionEntry(o.getUsername()));
            for (DuelsModes.Mode m : DuelsModes.ALL)
                if (m.id().toLowerCase(java.util.Locale.ROOT).startsWith(pre))
                    suggestion.addEntry(new SuggestionEntry(m.id()));
        });
        ArgumentWord b2 = (ArgumentWord) ArgumentType.Word("b");
        b2.setSuggestionCallback((sender, context, suggestion) -> {
            String pre = suggestion.getInput() == null ? "" : suggestion.getInput().toLowerCase(java.util.Locale.ROOT);
            for (DuelsModes.Mode m : DuelsModes.ALL)
                if (m.id().toLowerCase(java.util.Locale.ROOT).startsWith(pre))
                    suggestion.addEntry(new SuggestionEntry(m.id()));
            for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
                if (o.getUsername().toLowerCase(java.util.Locale.ROOT).startsWith(pre))
                    suggestion.addEntry(new SuggestionEntry(o.getUsername()));
        });
        duel.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Duels are played by players."); return; }
            ModeMenu.open(p, "DUELS");
        });
        duel.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Duels are played by players."); return; }
            String first = context.get("a");
            DuelsModes.Mode mode = DuelsModes.byId(first);
            Player target = findPlayer(first);
            if (mode != null) { duelMode(ctx, games, p, null, mode); return; }
            if (target == null) {
                p.sendMessage(Component.text("\u00a7cNo player called " + first + ", and no mode by that name."));
                p.sendMessage(Component.text("\u00a77Modes: " + modeList()));
                return;
            }
            duelMode(ctx, games, p, target, DuelsModes.CLASSIC);
        }, a1);
        duel.addSyntax((sender, context) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Duels are played by players."); return; }
            String first = context.get("a"), second = context.get("b");
            if (first.equalsIgnoreCase("accept") || first.equalsIgnoreCase("deny")) {
                answer(ctx, games, p, second, first.equalsIgnoreCase("accept"));
                return;
            }
            DuelsModes.Mode mode = DuelsModes.byId(first);
            Player target = findPlayer(first);
            if (mode != null) {
                Player other = findPlayer(second);
                duelMode(ctx, games, p, other, mode);
                return;
            }
            if (target == null) {
                p.sendMessage(Component.text("\u00a7cNo player called " + first + "."));
                return;
            }
            DuelsModes.Mode m2 = DuelsModes.byId(second);
            if (m2 == null) {
                p.sendMessage(Component.text("\u00a7cUnknown mode: " + second + ". Modes: " + modeList()));
                return;
            }
            duelMode(ctx, games, p, target, m2);
        }, a1, b2);
        MinecraftServer.getCommandManager().register(duel);

        // end-screen Play Again paper in a duel
        ctx.events().addListener(net.minestom.server.event.player.PlayerUseItemEvent.class, event -> {
            Player p = event.getPlayer();
            if (event.getItemStack().material() != net.minestom.server.item.Material.PAPER) return;
            Object g = games.gameAt(p.getInstance());
            if (!(g instanceof DuelsGame dg)) return;
            if (dg.state() != DuelsGame.State.ENDING) return;
            event.setCancelled(true);
            String reply = net.h2020.api.core.PlayAgainFlow.requeue(p, ctx.catalog(), games);
            if (reply != null && !reply.isEmpty()) p.sendMessage(Component.text(reply));
        });
    }

    private static Player findPlayer(String name) {
        for (Player o : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (o.getUsername().equalsIgnoreCase(name)) return o;
        return null;
    }

    private static String modeList() {
        StringBuilder b = new StringBuilder();
        for (DuelsModes.Mode m : DuelsModes.ALL) {
            if (b.length() > 0) b.append(", ");
            b.append(m.display());
        }
        return b.toString();
    }

    private static void duelMode(LatticeContext ctx, Games games, Player p, Player target, DuelsModes.Mode mode) {
        if (target != null && target != p) {
            if (games.gameAt(target.getInstance()) instanceof DuelsGame) {
                p.sendMessage(Component.text("\u00a7c" + target.getUsername() + " is already in a duel."));
                return;
            }
            if (!Lobby.isBot(target)) {
                if (DuelRequests.open(target.getUuid(), p.getUuid()) == mode) answer(ctx, games, p, target.getUsername(), true);
                else DuelRequests.ask(p, target, mode);
                return;
            }
            if (Lobby.gameOf(target) != null) {
                p.sendMessage(Component.text("\u00a7c" + target.getUsername() + " is in a game."));
                return;
            }
        }
        if (target == null) {
            GameModes.Mode modeSpec = GameModes.byId(mode.id());
            if (modeSpec != null) {
                String joined = joinWaitingGame(games, p, modeSpec);
                if (joined != null) { p.sendMessage(Component.text(joined)); return; }
            }
        }
        begin(ctx, games, p, target, mode);
    }

    /** The answer to a challenge: {@code /duel accept <player>} or {@code /duel deny <player>}. */
    private static void answer(LatticeContext ctx, Games games, Player p, String name, boolean yes) {
        Player from = findPlayer(name);
        DuelsModes.Mode mode = from == null ? null : DuelRequests.open(from.getUuid(), p.getUuid());
        if (mode == null) {
            p.sendMessage(Component.text("\u00a7cThere is no open challenge from " + name + "."));
            return;
        }
        LatticeGame now = Lobby.gameOf(from);
        if (yes && now != null && now.gameState().equals("PLAYING")) {
            p.sendMessage(Component.text("\u00a7c" + from.getUsername() + " is in a game right now."));
            return;
        }
        DuelRequests.close(from.getUuid(), p.getUuid());
        if (yes) {
            begin(ctx, games, from, p, mode);
            return;
        }
        p.sendMessage(Component.text("\u00a7eYou turned down the duel with \u00a7f" + from.getUsername() + "\u00a7e."));
        from.sendMessage(Component.text("\u00a7f" + p.getUsername() + "\u00a7c turned down your duel."));
    }

    private static void begin(LatticeContext ctx, Games games, Player p, Player target, DuelsModes.Mode mode) {
        GameModes.Mode of = GameModes.byId(mode.id());
        List<MapInfo> maps = of == null ? List.of() : ctx.catalog().arenas(of);
        if (maps.isEmpty()) maps = ctx.catalog().arenas("DUELS");
        if (maps.isEmpty()) { p.sendMessage(Component.text("\u00a7cNo Duels maps available.")); return; }
        MapInfo map = maps.get(ThreadLocalRandom.current().nextInt(maps.size()));
        Lobby.enterGame(p);
        if (target != null && target != p) Lobby.enterGame(target);
        p.sendMessage(Component.text(startDuel(games, map, p, target == p ? null : target, mode)));
    }

    static String joinWaitingGame(Games g, Player p, GameModes.Mode mode) {
        DuelsModes.Mode dm = DuelsModes.byId(mode.id());
        if (dm == null) return null;
        DuelsGame best = null;
        int bestCount = -1;
        for (Object o : g.all()) {
            if (!(o instanceof DuelsGame dg)) continue;
            if (dg.state() != DuelsGame.State.WAITING && dg.state() != DuelsGame.State.COUNTDOWN) continue;
            if (!dg.mode().id().equalsIgnoreCase(dm.id())) continue;
            if (dg.gamePlayerCount() >= dg.maxPlayers()) continue;
            if (dg.slotOf(p.getUuid()) >= 0) return "You are already in that duel.";
            if (dg.gamePlayerCount() > bestCount) { best = dg; bestCount = dg.gamePlayerCount(); }
        }
        if (best == null) return null;
        Lobby.enterGame(p);
        int slot = best.join(p.getUuid());
        if (slot < 0) return null;
        if (p.getInstance() == best.arena().instance()) p.teleport(best.spawnFor(p.getUuid()));
        else p.setInstance(best.arena().instance(), best.spawnFor(p.getUuid()));
        DuelsScoreboard board = new DuelsScoreboard(best);
        board.show(p);
        best.onSecond(board::update);
        return "Joined " + best.arena().map().name() + " (" + dm.display() + ") in slot " + slot
                + " (" + best.gamePlayerCount() + "/2).";
    }

    private static String startDuel(Games g, MapInfo map, Player first, Player second, DuelsModes.Mode mode) {
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        DuelsGame game = new DuelsGame(new Arena(map, instance, g.slimeRoot()), mode);
        g.add(instance, game);
        game.start();
        int slot = game.join(first.getUuid());
        if (slot < 0) return map.name() + " is full.";
        if (first.getInstance() == game.arena().instance()) first.teleport(game.spawnFor(first.getUuid()));
        else first.setInstance(game.arena().instance(), game.spawnFor(first.getUuid()));
        DuelsScoreboard board = new DuelsScoreboard(game);
        board.show(first);
        game.onSecond(board::update);
        if (second != null && second != first) {
            int s2 = game.join(second.getUuid());
            if (s2 >= 0) {
                if (second.getInstance() == game.arena().instance()) second.teleport(game.spawnFor(second.getUuid()));
                else second.setInstance(game.arena().instance(), game.spawnFor(second.getUuid()));
                board.show(second);
            }
        }
        return "Playing " + map.family() + "/" + map.name() + " (" + mode.display() + ") in slot " + slot + ".";
    }
}
