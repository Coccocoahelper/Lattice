package net.h2020.minestom;

import net.h2020.minestom.ai.api.H2020;
import net.h2020.minestom.ai.api.bot.AimIntent;
import net.h2020.minestom.ai.api.bot.BotProfile;
import net.h2020.minestom.ai.api.bot.BotSkill;
import net.h2020.minestom.ai.api.game.Game;
import net.h2020.minestom.ai.api.game.GameManager;
import net.h2020.minestom.ai.compat.Location;
import net.h2020.minestom.ai.compat.World;
import net.h2020.minestom.ai.compat.entity.Player;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.event.inventory.InventoryClickEvent;
import net.minestom.server.inventory.Inventory;
import net.minestom.server.timer.TaskSchedule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Bots: installs the ported AI stack, its settings screen and the /lattice bot commands. */
public final class BotsModule implements LatticeModule {

    private static final String P = "\u00a76[Bots] \u00a7r";
    private static BotSettings SETTINGS;
    private static BotSettingsMenu MENU;
    private static MapCatalog CATALOG;
    private static final java.util.WeakHashMap<Bot, Boolean> JUMP = new java.util.WeakHashMap<Bot, Boolean>();

    public static BotSettings settings() { return SETTINGS; }
    public static BotSettingsMenu menu() { return MENU; }

    /** Mouse frames per tick ( /bot fps ): 6 = 120 fps like the Bukkit HumanMouse. */
    public static volatile int mouseFramesPerTick = 6;

    @Override
    public void install(LatticeContext ctx) {
        CATALOG = ctx.catalog();
        BotRegistry.installService();
        ApiBotService.install();
        BotSkins.start();
        net.h2020.minestom.ai.BotAI.install(new net.h2020.minestom.ai.compat.plugin.java.JavaPlugin());
        net.h2020.minestom.ai.BotEvents.install(ctx.events());
        // Polyp thinks the bots are real players: its KnockbackSystem fires the normal applied event for them,
        // so the bot AI's "took knockback" stays driven by Polyp instead of a hand-rolled velocity heuristic.
        ctx.events().addListener(io.github.term4.polyp.api.event.knockback.KnockbackAppliedEvent.class, event -> {
            if (event.target() instanceof net.minestom.server.entity.Player p) {
                Player cp = Player.of(p);
                if (cp != null && cp.bot() instanceof Bot b) b.controller().flagKnockback();
            }
        });
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
            BotRegistry.tickAll();
        }).repeat(TaskSchedule.tick(1)).schedule();
        AiGames.install(ctx.games());
        ctx.games().onClosed((world, game) -> {
            AiGames.forget(game);
            net.h2020.minestom.ai.compat.World w = net.h2020.minestom.ai.compat.World.of(world);
            net.h2020.minestom.ai.api.game.PlacedRegistry.unregister(w);
            net.h2020.minestom.ai.api.game.GeneratorRegistry.clear(w);
        });
        LobbyBots.install();
        BotQueueFiller.install(ctx.games(), ctx.catalog());
        net.h2020.api.game.events.GameEvents.register(net.h2020.api.game.events.GameStateChangeEvent.class, event -> {
            if (event.to() != net.h2020.api.game.GameState.ENDING || event.game() == null) return;
            net.h2020.api.game.Game g = event.game();
            net.h2020.api.game.GameMode gt = g.type();
            if (gt == null || "PRACTICE".equalsIgnoreCase(String.valueOf(gt.family()))) {
                for (net.minestom.server.entity.Player raw : new ArrayList<>(g.players())) {
                    for (Bot b : BotRegistry.all()) if (b.entity() == raw) { BotRegistry.remove(b); break; }
                }
                return;
            }
            final GameModes.Mode mode = GameModes.byId(gt.id());
            for (net.minestom.server.entity.Player raw : new ArrayList<>(g.players())) {
                if (!Lobby.isBot(raw)) continue;
                final Bot bot = findBot(raw);
                if (bot == null) continue;
                double roll = java.util.concurrent.ThreadLocalRandom.current().nextDouble();
                if (leaves(roll, mode)) {
                    int delay = 60 + java.util.concurrent.ThreadLocalRandom.current().nextInt(200);
                    net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
                        if (bot.isRemoved()) return;
                        if (Games.current() != null && Games.current().gameAt(raw.getInstance()) != null) return;
                        if (mode == null || roll >= BotQueueFiller.requeueChance()
                                || !BotQueueFiller.requeue(bot, mode.id())) BotRegistry.remove(bot);
                    }).delay(net.minestom.server.timer.TaskSchedule.tick(delay)).schedule();
                } else if (roll < BotQueueFiller.requeueChance() && mode != null) {
                    int delay = 40 + java.util.concurrent.ThreadLocalRandom.current().nextInt(200);
                    net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
                        if (bot.isRemoved() || raw.isRemoved() || raw.getInstance() == null) return;
                        if (Games.current() != null && Games.current().gameAt(raw.getInstance()) != null) return;
                        GameStart.byMode(ctx.games(), ctx.catalog(), raw, mode);
                    }).delay(net.minestom.server.timer.TaskSchedule.tick(delay)).schedule();
                } else if (roll < BotQueueFiller.requeueChance() + BotQueueFiller.lobbyChance()) {
                    // stays in the family lobby the game sends it to
                } else if (java.util.concurrent.ThreadLocalRandom.current().nextDouble()
                        <= BotQueueFiller.leaveAfterElimination()) {
                    int delay = 60 + java.util.concurrent.ThreadLocalRandom.current().nextInt(200);
                    net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
                        if (!bot.isRemoved()) BotRegistry.remove(bot);
                    }).delay(net.minestom.server.timer.TaskSchedule.tick(delay)).schedule();
                }
            }
        });
        // eliminated bots leave early like real players do (main GameManagerImpl.onKill): only when
        // leave-after-elimination allows it, then requeue / lobby / disconnect by the churn chances
        net.h2020.api.game.events.GameEvents.register(
                net.h2020.api.game.events.GameKillEvent.class, event -> {
            if (!event.finalKill()) return;
            net.minestom.server.entity.Player victim = event.victim();
            if (victim == null || !Lobby.isBot(victim)) return;
            Bot bot = findBot(victim);
            if (bot == null || bot.isRemoved()) return;
            GameModes.Mode mode = event.game() == null || event.game().type() == null
                    ? null : GameModes.byId(event.game().type().id());
            double leaveGate = java.util.concurrent.ThreadLocalRandom.current().nextDouble();
            if (leaveGate >= BotQueueFiller.leaveAfterElimination()) return;
            double roll = java.util.concurrent.ThreadLocalRandom.current().nextDouble();
            int delay = 60 + java.util.concurrent.ThreadLocalRandom.current().nextInt(300);
            net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
                if (bot.isRemoved() || victim.isRemoved()) return;
                Object running = Games.current() == null ? null : Games.current().gameAt(victim.getInstance());
                if (running != null && event.game() != null && running != event.game()
                        && event.game().state() == net.h2020.api.game.GameState.ENDING) return;
                if (leaves(roll, mode)) {
                    if (mode == null || roll >= BotQueueFiller.requeueChance()
                            || !BotQueueFiller.requeue(bot, mode.id())) BotRegistry.remove(bot);
                    return;
                }
                churnExecute(bot, mode, roll, 0.0);
            }).delay(net.minestom.server.timer.TaskSchedule.tick(delay)).schedule();
        });

        SETTINGS = new BotSettings();
        BotRegistry.setAverageSkill(SETTINGS.averageSkill);
        SETTINGS.apply();
        LatticeConfig.onReload(() -> {
            if (SETTINGS != null) {
                SETTINGS.setFile(LatticeConfig.configFile());
                BotRegistry.setAverageSkill(SETTINGS.averageSkill);
                SETTINGS.apply();
            }
            LobbyBots.reloadTarget();
            BotQueueFiller.reloadConfig();
            net.h2020.minestom.ai.BotAI.reloadConfig();
            BotSkins.reloadConfig();
        });
        MENU = new BotSettingsMenu(SETTINGS);
        LobbyMenus.setBotSettingsOpener(p -> MENU.open(p));
        ctx.events().addListener(InventoryClickEvent.class, event -> {
            if (!(event.getInventory() instanceof Inventory inv)) return;
            if (MENU != null && MENU.isMenu(inv))
                BotSettingsMenu.handleClick(event.getPlayer(), inv, event.getSlot(), event.getClickType());
        });

        // /lattice bot spawn [count|name|random] [cheat] - spawn bot(s) where you stand
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            net.minestom.server.entity.Player player = requirePlayer(sender);
            Bot b = BotRegistry.spawn(player.getInstance(), player.getPosition());
            sender.sendMessage("Spawned bot " + b.name() + " (" + BotRegistry.count() + " on the roster)");
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            net.minestom.server.entity.Player player = requirePlayer(sender);
            int n = Math.max(1, Math.min(20, context.get("count")));
            for (int i = 0; i < n; i++) BotRegistry.spawn(player.getInstance(), player.getPosition());
            sender.sendMessage("Spawned " + n + " bot(s) (" + BotRegistry.count() + " on the roster)");
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"), ArgumentType.Integer("count"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            net.minestom.server.entity.Player player = requirePlayer(sender);
            String arg = context.get("arg");
            String input = context.getInput() == null ? "" : context.getInput();
            List<String> tokens = new ArrayList<String>(Arrays.asList(input.trim().split("\\s+")));
            String cheat = tokens.size() >= 5 ? tokens.get(tokens.size() - 1) : "NONE";
            if (!isCheat(cheat)) cheat = "NONE";
            int count = -1;
            if (arg.startsWith("#")) {
                try { count = Math.max(1, Math.min(200, Integer.parseInt(arg.substring(1)))); }
                catch (NumberFormatException e) { throw new IllegalArgumentException("Bad count " + arg); }
            }
            if (count > 0) {
                for (int i = 0; i < count; i++) {
                    Bot b = BotRegistry.spawn(player.getInstance(), player.getPosition());
                    if (!cheat.equals("NONE")) b.setCheat(cheat);
                }
                sender.sendMessage("Spawned " + count + " bot(s) (" + BotRegistry.count() + " on the roster)");
                return;
            }
            String name = arg.equalsIgnoreCase("random") || arg.equals("-") ? null : arg;
            Bot b = name == null ? BotRegistry.spawn(player.getInstance(), player.getPosition())
                    : BotRegistry.spawnNamed(player.getInstance(), player.getPosition(), name, cheat);
            if (b == null) throw new IllegalArgumentException("Invalid or already-online username " + arg);
            BotProfile pr = b.profile();
            sender.sendMessage(String.format(Locale.ROOT,
                    "Spawned %s skill=%.2f aim=%.2f cps=%.1f ping=%d cheat=%s",
                    pr.name, pr.skill.overall, pr.skill.aim, pr.skill.cps, pr.pingMs, b.cheat()));
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"), ArgumentType.Word("arg"));

        // /lattice bot join <name|all> <mode> - queue/place bot(s) into a game mode
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            GameModes.Mode mode = GameModes.byId(context.get("mode"));
            if (mode == null) throw new IllegalArgumentException("Unknown mode '" + context.get("mode")
                    + "' (e.g. bedwars_eight_one, bedwars_eight_two, solo_normal, duels_classic)");
            for (Bot b : targets(context.get("name"))) {
                String msg = joinMode(ctx, b, mode);
                sender.sendMessage(P + b.name() + " -> " + msg);
            }
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("join"), ArgumentType.Word("name"),
                ArgumentType.Word("mode"));

        // /lattice bot remove <name|all>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            String name = context.get("name");
            List<Bot> list = targets(name);
            for (Bot b : list) BotRegistry.remove(b);
            sender.sendMessage(P + "Removed " + list.size() + " bot(s)");
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("remove"), ArgumentType.Word("name"));

        // /lattice bot clear
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            int n = BotRegistry.count();
            BotRegistry.clear();
            sender.sendMessage("Cleared " + n + " bot(s)");
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("clear"));

        // /lattice bot list
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            if (BotRegistry.count() == 0) { sender.sendMessage("No bots on the roster."); return; }
            StringBuilder sb = new StringBuilder("Bots (" + BotRegistry.count() + "):");
            for (Bot b : BotRegistry.all()) {
                sb.append(' ').append(b.name());
                if (!b.cheat().equals("NONE")) sb.append("[\u00a7c").append(b.cheat()).append("\u00a77]");
                sb.append('/').append(b.brain() == null ? "idle" : b.brain().getClass().getSimpleName());
            }
            sender.sendMessage(sb.toString());
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("list"));

        // /lattice bot settings - the in-game settings screen
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            net.minestom.server.entity.Player p = requirePlayer(sender);
            MENU.open(p);
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("settings"));

        // /lattice bot skill <0-1|default>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            String raw = context.get("value");
            double v;
            if (raw.equalsIgnoreCase("default") || raw.equalsIgnoreCase("mix")) v = BotSettings.DEFAULT_SKILL;
            else {
                try { v = Double.parseDouble(raw); }
                catch (NumberFormatException e) { throw new IllegalArgumentException("A number between 0 and 1, or \"default\""); }
                if (v < 0 || v > 1) throw new IllegalArgumentException("Skill must be between 0 and 1");
            }
            SETTINGS.averageSkill = v;
            BotRegistry.setAverageSkill(v);
            SETTINGS.save();
            sender.sendMessage(String.format(Locale.ROOT, "%saverage skill: %.2f (%s)",
                    P, v, SETTINGS.skillLabel()));
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("skill"), ArgumentType.Word("value"));

        // /lattice bot look|preview <name> - profile and live-state preview
        ctx.command().addSyntax((sender, context) -> run(sender, () -> look(sender, context.get("name"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("look"), ArgumentType.Word("name"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> look(sender, context.get("name"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("preview"), ArgumentType.Word("name"));

        // /lattice bot self
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            net.minestom.server.entity.Player hp = requirePlayer(sender);
            Player w = Player.of(hp);
            net.minestom.server.inventory.AbstractInventory open = hp.getOpenInventory();
            String holder = open == null ? "none" : open.getClass().getSimpleName();
            GameManager gm = H2020.find(GameManager.class);
            Game g = gm == null ? null : gm.gameOf(w);
            sender.sendMessage("\u00a76[you] \u00a7f" + hp.getUsername()
                    + " \u00a77isBot=" + net.h2020.minestom.ai.BotAI.isBotPlayer(w)
                    + " game=" + (g == null ? "-" : g.id())
                    + " topHolder=" + holder
                    + " hits=" + net.h2020.minestom.ai.perception.PlayerStats.recentHits(w)
                    + " placed=" + net.h2020.minestom.ai.perception.PlayerStats.recentPlacements(w));
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("self"));

        // /lattice bot why [name]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> why(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("why"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> why(sender, context.get("name"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("why"), ArgumentType.Word("name"));

        // /lattice bot counters [reset]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> counters(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("counters"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> counters(sender, context.get("arg"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("counters"), ArgumentType.Word("arg"));

        // /lattice bot ml [reset|bots on/off|classical on/off]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> ml(sender, null, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("ml"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> ml(sender, context.get("arg"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("ml"), ArgumentType.Word("arg"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> ml(sender, context.get("arg"), context.get("state"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("ml"), ArgumentType.Word("arg"), ArgumentType.Word("state"));

        // /lattice bot diag [on|off]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> diag(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("diag"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> diag(sender, context.get("state"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("diag"), ArgumentType.Word("state"));

        // /lattice bot resist [on|off] [amp]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> resist(sender, null, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("resist"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> resist(sender, context.get("state"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("resist"), ArgumentType.Word("state"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> resist(sender, context.get("state"), context.get("amp"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("resist"), ArgumentType.Word("state"),
                ArgumentType.Integer("amp"));

        // /lattice bot defspeed [on|off]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> defspeed(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("defspeed"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> defspeed(sender, context.get("state"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("defspeed"), ArgumentType.Word("state"));

        // /lattice bot cheat <name|all> <profile>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            String cheat = context.get("profile");
            if (!isCheat(cheat)) throw new IllegalArgumentException("Unknown cheat profile '" + cheat + "'");
            List<Bot> list = targets(context.get("name"));
            for (Bot b : list) b.setCheat(cheat);
            sender.sendMessage(P + "Cheat profile set to " + cheat.toUpperCase(Locale.ROOT) + " on " + list.size() + " bot(s)");
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("cheat"), ArgumentType.Word("name"),
                ArgumentType.Word("profile"));

        // /lattice bot tp <name|all> [player]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> teleportBots(sender, context.get("name"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("tp"), ArgumentType.Word("name"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> teleportBots(sender, context.get("name"), context.get("player"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("tp"), ArgumentType.Word("name"), ArgumentType.Word("player"));

        // /lattice bot goto <name>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            net.minestom.server.entity.Player me = requirePlayer(sender);
            Bot b = need(context.get("name"));
            me.teleport(b.entity().getPosition());
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("goto"), ArgumentType.Word("name"));

        // /lattice bot say <name|all> <message...>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            String name = context.get("name");
            String[] parts = context.get("msg");
            String msg = String.join(" ", parts);
            for (Bot b : targets(name)) {
                if (msg.startsWith("/")) b.controller().command(msg);
                else b.controller().chat(msg);
            }
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("say"), ArgumentType.Word("name"),
                ArgumentType.StringArray("msg"));

        // /lattice bot walk <name> <forward> <strafe> [sprint]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            walk(targets(context.get("name")), context.get("forward"), context.get("strafe"), false);
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("walk"), ArgumentType.Word("name"),
                ArgumentType.Float("forward"), ArgumentType.Float("strafe"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            walk(targets(context.get("name")), context.get("forward"), context.get("strafe"),
                    Boolean.parseBoolean(context.get("sprint")));
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("walk"), ArgumentType.Word("name"),
                ArgumentType.Float("forward"), ArgumentType.Float("strafe"), ArgumentType.Boolean("sprint"));

        // /lattice bot stop <name|all>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            for (Bot b : targets(context.get("name"))) {
                b.setBrain(null);
                b.controller().setMovement(0, 0);
                b.controller().setJumping(false);
                b.controller().setSneaking(false);
                b.controller().setSprinting(false);
                b.controller().setLeftHeld(false, 0);
                b.controller().setRightHeld(false);
                b.controller().clearAim();
                JUMP.put(b, false);
            }
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("stop"), ArgumentType.Word("name"));

        // /lattice bot jump <name> and /lattice bot sneak <name>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            Bot b = need(context.get("name"));
            boolean on = !Boolean.TRUE.equals(JUMP.get(b));
            b.controller().setJumping(on);
            JUMP.put(b, on);
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("jump"), ArgumentType.Word("name"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            Bot b = need(context.get("name"));
            b.controller().setSneaking(!b.entity().isSneaking());
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("sneak"), ArgumentType.Word("name"));

        // /lattice bot aim|attack <name> <player>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> aim(context.get("name"), context.get("player"), false)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("aim"), ArgumentType.Word("name"), ArgumentType.Word("player"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> aim(context.get("name"), context.get("player"), true)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("attack"), ArgumentType.Word("name"), ArgumentType.Word("player"));

        // /lattice bot aimpos <name> <x> <y> <z>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            Bot b = need(context.get("name"));
            double x = context.get("x"), y = context.get("y"), z = context.get("z");
            b.setBrain(null);
            b.controller().aimAt(new Location(World.of(b.entity().getInstance()), x, y, z), AimIntent.PRECISE);
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("aimpos"), ArgumentType.Word("name"),
                ArgumentType.Double("x"), ArgumentType.Double("y"), ArgumentType.Double("z"));

        // /lattice bot left|right <name> [mode]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> left(context.get("name"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("left"), ArgumentType.Word("name"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> left(context.get("name"), context.get("mode"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("left"), ArgumentType.Word("name"), ArgumentType.Word("mode"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> right(context.get("name"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("right"), ArgumentType.Word("name"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> right(context.get("name"), context.get("mode"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("right"), ArgumentType.Word("name"), ArgumentType.Word("mode"));

        // /lattice bot slot <name> <0-8>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            Bot b = need(context.get("name"));
            int slot = context.get("slot");
            if (slot < 0 || slot > 8) throw new IllegalArgumentException("Slot 0-8");
            b.controller().selectHotbar(slot);
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("slot"), ArgumentType.Word("name"),
                ArgumentType.Integer("slot"));

        // /lattice bot close|open|click
        ctx.command().addSyntax((sender, context) -> run(sender, () -> need(context.get("name")).controller().closeWindow()),
                ArgumentType.Literal("bot"), ArgumentType.Literal("close"), ArgumentType.Word("name"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            Bot b = need(context.get("name"));
            int x = context.get("x"), y = context.get("y"), z = context.get("z");
            b.controller().openContainer(new net.h2020.minestom.ai.compat.block.Block(
                    World.of(b.entity().getInstance()), x, y, z));
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("open"), ArgumentType.Word("name"),
                ArgumentType.Integer("x"), ArgumentType.Integer("y"), ArgumentType.Integer("z"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> {
            Bot b = need(context.get("name"));
            b.controller().clickWindow(context.get("slot"), context.get("button"), context.get("mode"));
        }), ArgumentType.Literal("bot"), ArgumentType.Literal("click"), ArgumentType.Word("name"),
                ArgumentType.Integer("slot"), ArgumentType.Integer("button"), ArgumentType.Integer("mode"));

        // stats: navstats / swstats / deaths
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "navstats", null, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navstats"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "navstats", context.get("arg"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navstats"), ArgumentType.Word("arg"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "swstats", null, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("swstats"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "swstats", context.get("arg"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("swstats"), ArgumentType.Word("arg"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "swstats", context.get("arg"), context.get("state"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("swstats"), ArgumentType.Word("arg"), ArgumentType.Word("state"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "deaths", null, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("deaths"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> stats(sender, "deaths", context.get("arg"), null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("deaths"), ArgumentType.Word("arg"));

        // one bridging technique for every bot, to look at it on its own
        ctx.command().addSyntax((sender, context) -> run(sender, () -> bridgetech(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("bridgetech"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> bridgetech(sender, context.get("tech"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("bridgetech"), ArgumentType.Word("tech"));

        // /lattice bot pvp [stats|v1|v2|ab|reset|debug]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> pvp(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("pvp"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> pvp(sender, context.get("arg"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("pvp"), ArgumentType.Word("arg"));

        // /lattice bot zest [on|off|burstbefore|... <n>]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> zest(sender, new String[0])),
                ArgumentType.Literal("bot"), ArgumentType.Literal("zest"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> zest(sender, context.get("args"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("zest"), ArgumentType.StringArray("args"));

        // /lattice bot neo
        ctx.command().addSyntax((sender, context) -> run(sender, () -> neo(sender)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("neo"));

        // /lattice bot navtrace|navfix|navdebug
        ctx.command().addSyntax((sender, context) -> run(sender, () -> navtrace(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navtrace"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> navtrace(sender, context.get("arg"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navtrace"), ArgumentType.Word("arg"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> navfix(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navfix"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> navfix(sender, context.get("arg"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navfix"), ArgumentType.Word("arg"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> navdebug(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navdebug"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> navdebug(sender, context.get("state"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("navdebug"), ArgumentType.Word("state"));

        // /lattice bot fps [1-20]
        ctx.command().addSyntax((sender, context) -> run(sender, () -> fps(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("fps"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> fps(sender, context.get("arg"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("fps"), ArgumentType.Word("arg"));

        // /lattice bot menutest|pltest|shoptest
        ctx.command().addSyntax((sender, context) -> run(sender, () -> menuTest(sender)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("menutest"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> plTest(sender)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("pltest"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> shopTest(sender, null)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("shoptest"));
        ctx.command().addSyntax((sender, context) -> run(sender, () -> shopTest(sender, context.get("arg"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("shoptest"), ArgumentType.Word("arg"));

        // /lattice bot ml checkpoint <save|load|delete> <name>
        ctx.command().addSyntax((sender, context) -> run(sender, () -> mlCheckpoint(sender,
                        context.get("action"), context.get("name"))),
                ArgumentType.Literal("bot"), ArgumentType.Literal("ml"), ArgumentType.Literal("checkpoint"),
                ArgumentType.Word("action"), ArgumentType.Word("name"));

        // /lattice bot help
        ctx.command().addSyntax((sender, context) -> run(sender, () -> help(sender)),
                ArgumentType.Literal("bot"), ArgumentType.Literal("help"));

        // /bot - top-level alias for /lattice bot (main's BotCommand)
        Command botRoot = new Command("bot");
        botRoot.setDefaultExecutor((sender, context) -> {
            String[] args = rawArgs(context.getInput(), "bot");
            StringBuilder line = new StringBuilder("lattice bot");
            for (String a : args) line.append(' ').append(a);
            try { MinecraftServer.getCommandManager().execute(sender, line.toString()); }
            catch (Throwable t) { sender.sendMessage(P + "\u00a7c" + t.getMessage()); }
        });
        MinecraftServer.getCommandManager().register(botRoot);

        // /qanswer <id> <option> - clickable ServerQuestions answer command
        Command qanswer = new Command("qanswer");
        qanswer.setDefaultExecutor((sender, context) -> {
            if (!(sender instanceof net.minestom.server.entity.Player p)) return;
            String[] args = rawArgs(context.getInput(), "qanswer");
            if (args.length < 2) {
                p.sendMessage(net.kyori.adventure.text.Component.text(
                        "\u00a77Answer with the number, e.g. /qanswer <id> 2"));
                return;
            }
            try {
                long id = Long.parseLong(args[0]);
                int option = Integer.parseInt(args[1]);
                net.h2020.minestom.ai.ml.ServerQuestions.answer(Player.of(p), id, option);
            } catch (NumberFormatException e) {
                p.sendMessage(net.kyori.adventure.text.Component.text(
                        "\u00a77That is not an answer for the current question."));
            }
        });
        MinecraftServer.getCommandManager().register(qanswer);

        // /h2020 bots and /h2020 fill hooks (admin command lives in the api module)
        net.h2020.api.core.AdminHooks.register("h2020.bots", (sender, args) -> {
            adminBots(sender, args);
            return true;
        });
        net.h2020.api.core.AdminHooks.register("h2020.fill", (sender, args) -> {
            adminFill(ctx, sender, args);
            return true;
        });
        // /lattice spar and /h2020 spar toggle the bots' demo flags (the admin command lives in the api module)
        net.h2020.api.core.AdminHooks.register("spar", (sender, args) -> {
            boolean on = args.length < 2 || !args[1].equalsIgnoreCase("off");
            net.h2020.minestom.ai.api.core.DemoFlags.sparMode = on;
            net.h2020.minestom.ai.api.core.DemoFlags.resistanceOn = on;
            if (on) net.h2020.minestom.ai.api.core.DemoFlags.resistanceAmp =
                    Math.max(2, net.h2020.minestom.ai.api.core.DemoFlags.resistanceAmp);
            sender.sendMessage("\u00a7aspar " + (on
                    ? "on (no retreats, resistance " + net.h2020.minestom.ai.api.core.DemoFlags.resistanceAmp + ")"
                    : "off"));
            return true;
        });
    }

    private static String joinMode(LatticeContext ctx, Bot bot, GameModes.Mode mode) {
        if (mode.family().equalsIgnoreCase("SKYWARS")) {
            // SkyWars's normal launcher force-starts a solo game at once; queue into a fresh waiting game instead.
            MapInfo pick = null;
            for (MapInfo m : ctx.catalog().arenas("SKYWARS")) {
                if (m.isLobby()) continue;
                if (m.teams().isEmpty() || m.teams().contains(mode.teams())) { pick = m; break; }
            }
            if (pick == null) return "No SkyWars map fits " + mode.id();
            Object created = GameStart.create(ctx.games(), pick, mode);
            if (!(created instanceof LatticeGame lg)) return "Could not create " + mode.id();
            if (!lg.addPlayer(bot.entity())) return "Could not join " + mode.id();
            return "Queued " + pick.name() + " (" + lg.gamePlayerCount() + "/" + lg.maxPlayers() + ")";
        }
        if (mode.family().equalsIgnoreCase("BEDWARS") || mode.family().equalsIgnoreCase("DUELS")
                || mode.family().equalsIgnoreCase("PRACTICE"))
            return GameStart.byMode(ctx.games(), ctx.catalog(), bot.entity(), mode);
        return "Unsupported mode family " + mode.family();
    }

    private static final List<Bot> ADMIN_LOBBY_BOTS = new ArrayList<Bot>();

    private static void adminBots(CommandSender sender, String[] args) {
        if (args.length < 2) { sender.sendMessage("\u00a7c/h2020 bots <n> [main|bedwars|skywars]"); return; }
        int n;
        try { n = Math.max(0, Integer.parseInt(args[1])); }
        catch (NumberFormatException e) { sender.sendMessage("\u00a7cBots must be a number."); return; }
        ADMIN_LOBBY_BOTS.removeIf(Bot::removed);
        while (ADMIN_LOBBY_BOTS.size() < n && Lobby.instance() != null && Lobby.spawn() != null) {
            Bot b = BotRegistry.spawn(Lobby.instance(), Lobby.spawn());
            ADMIN_LOBBY_BOTS.add(b);
        }
        while (ADMIN_LOBBY_BOTS.size() > n) {
            Bot b = ADMIN_LOBBY_BOTS.remove(ADMIN_LOBBY_BOTS.size() - 1);
            BotRegistry.remove(b);
        }
        sender.sendMessage("\u00a7aLobby main: " + ADMIN_LOBBY_BOTS.size() + " bots (target " + n + ").");
    }

    private static void adminFill(LatticeContext ctx, CommandSender sender, String[] args) {
        if (args.length < 2) { sender.sendMessage("\u00a7c/h2020 fill <type> [count]"); return; }
        GameModes.Mode mode = GameModes.byId(args[1]);
        if (mode == null) { sender.sendMessage("\u00a7cUnknown type " + args[1] + "."); return; }
        MapInfo map = null;
        if (!mode.family().equalsIgnoreCase("PRACTICE")) {
            List<MapInfo> fitting = new ArrayList<MapInfo>();
            for (MapInfo m : ctx.catalog().arenas(mode.family())) {
                if (m.isLobby()) continue;
                if (m.teams().isEmpty() || m.teams().contains(mode.teams())) fitting.add(m);
            }
            if (fitting.isEmpty())
                for (MapInfo m : ctx.catalog().arenas(mode.family())) if (!m.isLobby()) fitting.add(m);
            if (fitting.isEmpty()) { sender.sendMessage("\u00a7cCould not create a " + mode.id() + " game."); return; }
            map = fitting.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(fitting.size()));
        }
        Object created = GameStart.create(ctx.games(), map, mode);
        if (!(created instanceof LatticeGame lg)) {
            sender.sendMessage("\u00a7cCould not create a " + mode.id() + " game."); return;
        }
        int cap = Math.max(1, mode.maxPlayers());
        int want;
        try { want = args.length >= 3 ? Math.max(1, Integer.parseInt(args[2])) : cap; }
        catch (NumberFormatException e) { want = cap; }
        int added = 0;
        while (added < want && lg.gamePlayerCount() < cap && lg.instance() != null) {
            Bot b = BotRegistry.spawn(lg.instance(), new net.minestom.server.coordinate.Pos(0, 64, 0));
            if (!lg.addPlayer(b.entity())) {
                BotRegistry.remove(b);
                break;
            }
            added++;
        }
        sender.sendMessage("\u00a7aAdded " + added + " bots to " + lg.gameId() + " (" + lg.gameMap() + ", "
                + lg.gamePlayerCount() + "/" + cap + ").");
    }

    private static void run(CommandSender sender, Runnable body) {
        try { body.run(); }
        catch (IllegalArgumentException e) { sender.sendMessage(P + "\u00a7c" + e.getMessage()); }
    }

    private static net.minestom.server.entity.Player requirePlayer(CommandSender sender) {
        if (!(sender instanceof net.minestom.server.entity.Player p)) throw new IllegalArgumentException("Run this in game.");
        return p;
    }

    private static Bot need(String name) {
        Bot b = BotRegistry.byName(name);
        if (b == null) throw new IllegalArgumentException("No bot named " + name);
        return b;
    }

    private static List<Bot> targets(String name) {
        if (name != null && name.equalsIgnoreCase("all")) return BotRegistry.all();
        return Collections.singletonList(need(name));
    }

    private static boolean isCheat(String s) {
        if (s == null) return false;
        switch (s.toUpperCase(Locale.ROOT)) {
            case "NONE": case "REACH": case "KILLAURA": case "AUTOCLICKER": case "FLY": case "SPEED":
            case "NOFALL": case "SCAFFOLD": case "FASTPLACE": case "VELOCITY": return true;
            default: return false;
        }
    }

    private static void look(CommandSender sender, String name) {
        Bot b = need(name);
        BotProfile pro = b.profile();
        BotSkill s = pro.skill;
        sender.sendMessage(String.format(Locale.ROOT,
                "%s\u00a7f%s \u00a77ping=%dms skill=%.2f aim=%.2f react=%dms cps=%.1f sens=%.2f bridge=%s cheat=%s",
                P, pro.name, pro.pingMs, s.overall, s.aim, s.reactionMs, s.cps, s.sensitivity,
                s.bridgeStyle, b.cheat()));
        Location at = b.controller().position();
        net.minestom.server.item.ItemStack held = b.entity().getInventory().getItemStack(b.entity().getHeldSlot());
        sender.sendMessage(String.format(Locale.ROOT,
                "\u00a77  pos=%.1f,%.1f,%.1f hp=%.1f held=%s brain=%s container=%s targetE=%s targetB=%s",
                at.getX(), at.getY(), at.getZ(), b.entity().getHealth(),
                held == null || held.isAir() ? "-" : held.material().name(),
                b.brain() == null ? "idle" : b.brain().getClass().getSimpleName(),
                b.controller().containerOpen(),
                b.controller().targetedEntity() == null ? "-" : String.valueOf(b.controller().targetedEntity().getUniqueId()),
                b.controller().targetedBlock() == null ? "-" : b.controller().targetedBlock().getX() + ","
                        + b.controller().targetedBlock().getY() + "," + b.controller().targetedBlock().getZ()));
    }

    private static void why(CommandSender sender, String name) {
        int shown = 0;
        for (net.h2020.minestom.ai.brain.BaseBrain b : net.h2020.minestom.ai.BotAI.brains()) {
            if (!(b instanceof net.h2020.minestom.ai.brain.BedwarsBrain bw)) continue;
            if (bw.context() == null || bw.context().player == null) continue;
            if (name != null && !bw.context().player.getName().equalsIgnoreCase(name)) continue;
            for (String t : net.h2020.minestom.ai.ml.Attribution.trail(bw.context().player, 6))
                sender.sendMessage(P + t);
            sender.sendMessage("\u00a76[why] \u00a7f" + bw.context().player.getName() + " \u00a77" + bw.whyString());
            shown++;
        }
        if (shown == 0) sender.sendMessage(P + "No Bed Wars brain matched" + (name == null ? "." : " " + name + "."));
    }

    private static void counters(CommandSender sender, String arg) {
        if (arg != null && arg.equalsIgnoreCase("reset")) {
            net.h2020.minestom.ai.api.stats.CombatStats.reset();
            sender.sendMessage("counters reset");
            return;
        }
        for (String l : net.h2020.minestom.ai.api.stats.CombatStats.dump()) sender.sendMessage(l);
    }

    private static void ml(CommandSender sender, String arg, String state) {
        if (arg == null) {
            safe(sender, net.h2020.minestom.ai.ml.Attribution.report());
            safe(sender, net.h2020.minestom.ai.ml.MlSettings.report());
            safe(sender, net.h2020.minestom.ai.ml.FightModel.report());
            safe(sender, net.h2020.minestom.ai.ml.PlacementPolicy.report());
            safe(sender, net.h2020.minestom.ai.ml.AimPolicy.report());
            safe(sender, net.h2020.minestom.ai.ml.BehaviourModel.report());
            safe(sender, net.h2020.minestom.ai.ml.ShopModel.report());
            safe(sender, net.h2020.minestom.ai.ml.BotLabeler.report());
            safe(sender, net.h2020.minestom.ai.ml.HumanPlacements.report());
            safe(sender, net.h2020.minestom.ai.brain.SwStats.report());
            return;
        }
        if (arg.equalsIgnoreCase("placeoutcome")) {
            sender.sendMessage(net.h2020.minestom.ai.ml.PlacementPolicy.selftest());
            return;
        }
        if (arg.equalsIgnoreCase("probe")) {
            if (state == null) { sender.sendMessage("\u00a7cusage: /bot ml probe <player>"); return; }
            net.minestom.server.entity.Player t = findPlayer(state);
            if (t == null) { sender.sendMessage("\u00a7cno player named \u00a7f" + state); return; }
            safe(sender, net.h2020.minestom.ai.ml.ClassicalChecks.selftest(Player.of(t)));
            return;
        }
        if (arg.equalsIgnoreCase("checkpoint") || arg.equalsIgnoreCase("checkpoints")) {
            mlCheckpoint(sender, state == null ? "list" : state, null);
            return;
        }
        if (arg.equalsIgnoreCase("reset")) {
            net.h2020.minestom.ai.ml.Attribution.reset();
            net.h2020.minestom.ai.ml.PlacementPolicy.reset();
            net.h2020.minestom.ai.ml.AimPolicy.reset();
            net.h2020.minestom.ai.ml.FightFlow.reset();
            net.h2020.minestom.ai.ml.DuelPolicy.reset();
            net.h2020.minestom.ai.ml.NextOpponent.reset();
            net.h2020.minestom.ai.ml.MacroPolicy.reset();
            net.h2020.minestom.ai.ml.BehaviourModel.reset();
            net.h2020.minestom.ai.ml.QuestionBook.reset();
            net.h2020.minestom.ai.ml.ServerQuestions.clear();
            net.h2020.minestom.ai.ml.IntentModel.reset();
            net.h2020.minestom.ai.ml.ClassicalChecks.reset();
            net.h2020.minestom.ai.ml.ShopWatch.reset();
            net.h2020.minestom.ai.ml.BotLabeler.reset();
            net.h2020.minestom.ai.ml.CombatArbiter.reset();
            net.h2020.minestom.ai.ml.HumanPlacements.reset();
            net.h2020.minestom.ai.ml.ShopModel.reset();
            net.h2020.minestom.ai.ml.RoleModel.reset();
            sender.sendMessage(P + "Fight models reset (all).");
            return;
        }
        boolean on = state == null || state.equalsIgnoreCase("on") || state.equalsIgnoreCase("true");
        if (arg.equalsIgnoreCase("bots")) {
            net.h2020.minestom.ai.ml.MlSettings.setTrainFromBots(on);
            sender.sendMessage(P + "training from bots: " + (net.h2020.minestom.ai.ml.MlSettings.trainFromBots() ? "on" : "off"));
        } else if (arg.equalsIgnoreCase("classical")) {
            net.h2020.minestom.ai.ml.MlSettings.setClassicalOnly(on);
            sender.sendMessage(P + "classical checks only: " + (net.h2020.minestom.ai.ml.MlSettings.classicalOnly() ? "on" : "off"));
        } else {
            safe(sender, net.h2020.minestom.ai.ml.MlSettings.report());
        }
    }

    private static void safe(CommandSender sender, List<String> lines) {
        try { for (String l : lines) sender.sendMessage(l); }
        catch (Throwable t) { sender.sendMessage(P + "report failed: " + t); }
    }

    private static void diag(CommandSender sender, String state) {
        if (state != null) {
            SETTINGS.diagonalStance = state.equalsIgnoreCase("on") || state.equalsIgnoreCase("true");
            SETTINGS.save();
            SETTINGS.apply();
        }
        sender.sendMessage(P + "diagonal stance: " + (net.h2020.minestom.ai.motor.BridgeTuning.diagonalStance ? "on" : "off"));
    }

    private static void resist(CommandSender sender, String state, Integer amp) {
        boolean on = state == null ? !net.h2020.minestom.ai.api.core.DemoFlags.resistanceOn
                : (state.equalsIgnoreCase("on") || state.equalsIgnoreCase("true"));
        net.h2020.minestom.ai.api.core.DemoFlags.resistanceOn = on;
        if (amp != null) net.h2020.minestom.ai.api.core.DemoFlags.resistanceAmp = Math.max(0, Math.min(4, amp));
        sender.sendMessage(P + "resistance: " + (on ? "on (" + net.h2020.minestom.ai.api.core.DemoFlags.resistanceAmp + ")" : "off"));
    }

    private static void defspeed(CommandSender sender, String state) {
        if (state != null)
            net.h2020.minestom.ai.combat.CombatTuning.fastDefence =
                    state.equalsIgnoreCase("on") || state.equalsIgnoreCase("true");
        sender.sendMessage(P + "fast defence: " + (net.h2020.minestom.ai.combat.CombatTuning.fastDefence ? "ON" : "OFF"));
    }

    private static void teleportBots(CommandSender sender, String name, String playerName) {
        Location to;
        if (playerName != null) {
            net.minestom.server.entity.Player t = findPlayer(playerName);
            if (t == null) throw new IllegalArgumentException("Player " + playerName + " not online");
            to = Player.of(t).getLocation();
        } else {
            net.minestom.server.entity.Player me = requirePlayer(sender);
            to = Player.of(me).getLocation();
        }
        List<Bot> list = targets(name);
        for (Bot b : list) b.player().teleport(to);
        sender.sendMessage(P + "Teleported " + list.size() + " bot(s)");
    }

    private static void walk(List<Bot> list, float forward, float strafe, boolean sprint) {
        for (Bot b : list) {
            b.setBrain(null);
            b.controller().setMovement(forward, strafe);
            b.controller().setSprinting(sprint);
        }
    }

    private static void aim(String botName, String playerName, boolean attack) {
        Bot b = need(botName);
        net.minestom.server.entity.Player t = findPlayer(playerName);
        if (t == null) throw new IllegalArgumentException("Player " + playerName + " not online");
        b.setBrain(null);
        b.controller().aimAt(Player.of(t), attack ? AimIntent.COMBAT : AimIntent.PRECISE);
        if (attack) b.controller().setLeftHeld(true, b.profile().skill.cps);
    }

    private static void left(String name, String mode) {
        Bot b = need(name);
        String m = mode == null ? "hold" : mode;
        if (m.equalsIgnoreCase("off")) b.controller().setLeftHeld(false, 0);
        else if (m.equalsIgnoreCase("click")) b.controller().leftClick();
        else if (m.equalsIgnoreCase("hold")) b.controller().setLeftHeld(true, 0);
        else {
            try { b.controller().setLeftHeld(true, Double.parseDouble(m)); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("cps number, off, click or hold"); }
        }
    }

    private static void right(String name, String mode) {
        Bot b = need(name);
        String m = mode == null ? "click" : mode;
        if (m.equalsIgnoreCase("hold")) b.controller().setRightHeld(true);
        else if (m.equalsIgnoreCase("off")) b.controller().setRightHeld(false);
        else b.controller().rightClick();
    }

    private static void stats(CommandSender sender, String kind, String arg, String state) {
        if (kind.equals("navstats")) {
            if (arg != null && arg.equalsIgnoreCase("reset")) {
                net.h2020.minestom.ai.nav.NavStats.reset();
                sender.sendMessage(P + "navstats reset");
            }
            safe(sender, net.h2020.minestom.ai.nav.NavStats.report());
        } else if (kind.equals("swstats")) {
            if (arg != null && arg.equalsIgnoreCase("reset")) {
                net.h2020.minestom.ai.brain.SwStats.reset();
                sender.sendMessage(P + "swstats reset");
            }
            if (arg != null && arg.equalsIgnoreCase("debug")) {
                net.h2020.minestom.ai.brain.SwStats.debug = state == null
                        ? !net.h2020.minestom.ai.brain.SwStats.debug
                        : state.equalsIgnoreCase("on");
                sender.sendMessage(P + "swstats debug: " + (net.h2020.minestom.ai.brain.SwStats.debug ? "enabled" : "disabled"));
            }
            safe(sender, net.h2020.minestom.ai.brain.SwStats.report());
        } else if (kind.equals("deaths")) {
            safe(sender, net.h2020.minestom.ai.stats.DeathStats.report());
            if (arg != null && arg.equalsIgnoreCase("reset")) net.h2020.minestom.ai.stats.DeathStats.reset();
        }
    }

    private static void bridgetech(CommandSender sender, String tech) {
        if (tech != null) {
            net.h2020.minestom.ai.motor.Bridger.Tech t = net.h2020.minestom.ai.motor.Bridger.Tech.of(tech);
            if (t == null && !tech.equalsIgnoreCase("auto"))
                throw new IllegalArgumentException("Unknown bridging technique " + tech);
            net.h2020.minestom.ai.motor.BridgeTuning.forceTech = t;
        }
        sender.sendMessage(P + "bridging technique: " + (net.h2020.minestom.ai.motor.BridgeTuning.forceTech == null
                ? "auto" : net.h2020.minestom.ai.motor.BridgeTuning.forceTech.name()));
    }

    private static net.minestom.server.entity.Player findPlayer(String name) {
        if (name == null) return null;
        for (net.minestom.server.entity.Player p : MinecraftServer.getConnectionManager().getOnlinePlayers())
            if (p.getUsername().equalsIgnoreCase(name)) return p;
        return null;
    }

    private static Bot findBot(net.minestom.server.entity.Player raw) {
        for (Bot b : BotRegistry.all()) if (b.entity() == raw) return b;
        return null;
    }

    private static String[] rawArgs(String input, String root) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length > 0 && all[0].equalsIgnoreCase(root)) return Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    /**
     * True when a bot whose game is over goes away unless another game needs it: requeueing with
     * {@code bot-fill.amount: minimum}, or staying in a lobby with {@code lobby-bots: 0}.
     */
    private static boolean leaves(double roll, GameModes.Mode mode) {
        if (roll < BotQueueFiller.requeueChance() && mode != null) return !BotQueueFiller.full();
        return LobbyBots.target() <= 0;
    }

    /** The configured churn action for a roll: requeue / lobby / leave / stay (leave gated by leaveRoll). */
    public static String churnAction(double roll, double leaveRoll) {
        double rq = BotQueueFiller.requeueChance(), lb = BotQueueFiller.lobbyChance();
        if (roll < rq) return "requeue";
        if (roll < rq + lb) return "lobby";
        return leaveRoll <= BotQueueFiller.leaveAfterElimination() ? "leave" : "stay";
    }

    /**
     * Run one churn outcome for a bot (used by the end/elimination listeners and the selftest):
     * requeue sends it to the family lobby and queues it again next tick, lobby sends it to the family lobby,
     * leave removes it from the roster.
     */
    public static String churnExecute(Bot bot, GameModes.Mode mode, double roll, double leaveRoll) {
        if (bot == null || bot.isRemoved()) return "gone";
        String action = churnAction(roll, leaveRoll);
        net.minestom.server.entity.Player raw = bot.entity();
        if (action.equals("requeue")) {
            if (mode != null) Lobby.send(raw, mode.family());
            if (mode != null) {
                net.minestom.server.MinecraftServer.getSchedulerManager().buildTask(() -> {
                    if (bot.isRemoved() || raw.isRemoved() || raw.getInstance() == null) return;
                    if (Games.current() != null && Games.current().gameAt(raw.getInstance()) != null) return;
                    if (raw.getInstance() != null)
                        GameStart.byMode(Games.current(), CATALOG, raw, mode);
                }).delay(net.minestom.server.timer.TaskSchedule.tick(2)).schedule();
            }
            return action;
        }
        if (action.equals("lobby")) {
            if (mode != null) Lobby.send(raw, mode.family());
            return action;
        }
        if (action.equals("leave")) {
            BotRegistry.remove(bot);
            return action;
        }
        return action;
    }

    private static void pvp(CommandSender sender, String arg) {
        String a = arg == null ? "stats" : arg.toLowerCase(Locale.ROOT);
        if (a.equals("v1") || a.equals("v2") || a.equals("ab")) {
            net.h2020.minestom.ai.api.stats.CombatStats.setMode(a);
            net.h2020.minestom.ai.api.stats.CombatStats.save();
        } else if (a.equals("reset")) net.h2020.minestom.ai.api.stats.CombatStats.reset();
        else if (a.equals("debug")) net.h2020.minestom.ai.api.stats.CombatStats.debug =
                !net.h2020.minestom.ai.api.stats.CombatStats.debug;
        safe(sender, net.h2020.minestom.ai.api.stats.CombatStats.report());
    }

    private static void zest(CommandSender sender, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (sub.equals("on") || sub.equals("off")) {
            net.h2020.minestom.ai.combat.ZestTap.setEnabled(sub.equals("on"));
        } else if (args.length > 1) {
            int v;
            try { v = Math.max(0, Integer.parseInt(args[1])); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("zest value must be a number"); }
            switch (sub) {
                case "burstbefore" -> net.h2020.minestom.ai.combat.ZestTap.burstBefore = v;
                case "burstafter" -> net.h2020.minestom.ai.combat.ZestTap.burstAfter = v;
                case "wtap" -> net.h2020.minestom.ai.combat.ZestTap.wtapTicks = v;
                case "wtaplead" -> net.h2020.minestom.ai.combat.ZestTap.wtapLead = v;
                case "strafe" -> net.h2020.minestom.ai.combat.ZestTap.strafeTicks = v;
                case "every" -> net.h2020.minestom.ai.combat.ZestTap.every = v;
                case "immunity" -> net.h2020.minestom.ai.combat.ZestTap.immunityTicks = v;
                default -> { sender.sendMessage("\u00a7cunknown zest key " + sub); return; }
            }
        }
        sender.sendMessage("\u00a77" + net.h2020.minestom.ai.combat.ZestTap.describe());
    }

    private static void neo(CommandSender sender) {
        int found = 0, kit = 0, bots = 0;
        for (Bot b : BotRegistry.all()) {
            if (!(b.brain() instanceof net.h2020.minestom.ai.brain.BaseBrain bb)) continue;
            net.h2020.minestom.ai.BotContext bc = bb.context();
            if (bc == null || bc.player == null) continue;
            bots++;
            if (net.h2020.minestom.ai.inv.Inv.has(bc.player,
                    net.h2020.minestom.ai.inv.Inv.type(net.h2020.minestom.ai.compat.Material.LADDER))) kit++;
            if (net.h2020.minestom.ai.inv.Inv.has(bc.player,
                    net.h2020.minestom.ai.inv.Inv.type(net.h2020.minestom.ai.compat.Material.FIREBALL))) kit++;
            net.h2020.minestom.ai.compat.Location at = bc.pos();
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                net.h2020.minestom.ai.compat.Location to = new net.h2020.minestom.ai.compat.Location(
                        at.getWorld(), at.getX() + Math.cos(a) * 4, at.getY(), at.getZ() + Math.sin(a) * 4);
                try {
                    if (net.h2020.minestom.ai.nav.NeoPlanner.candidate(bc, at, to)) { found++; break; }
                } catch (Throwable ignored) { }
            }
        }
        sender.sendMessage(P + "neo probe: " + found + "/" + bots + " bots have a neo on some heading; "
                + kit + " item-kit hits");
    }

    private static void navtrace(CommandSender sender, String arg) {
        net.h2020.minestom.ai.nav.NavStats.trace = arg != null && !arg.equalsIgnoreCase("off") ? arg : null;
        sender.sendMessage(P + "navtrace: " + net.h2020.minestom.ai.nav.NavStats.trace);
    }

    private static void navfix(CommandSender sender, String arg) {
        if (arg != null) {
            try {
                net.h2020.minestom.ai.nav.NavStats.fix = Integer.decode(arg);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("navfix <mask>: 1 start, 2 headroom, 4 boxes, 8 stairs, 16 gui, 32 lookahead, 64 water");
            }
        }
        sender.sendMessage(P + "navfix mask: " + net.h2020.minestom.ai.nav.NavStats.fix);
    }

    private static void navdebug(CommandSender sender, String state) {
        net.h2020.minestom.ai.nav.NavStats.debug = state != null
                ? (state.equalsIgnoreCase("on") || state.equalsIgnoreCase("true"))
                : !net.h2020.minestom.ai.nav.NavStats.debug;
        sender.sendMessage(P + "navdebug: " + (net.h2020.minestom.ai.nav.NavStats.debug ? "on" : "off"));
    }

    private static void fps(CommandSender sender, String arg) {
        if (arg != null) {
            int n;
            try { n = Integer.parseInt(arg); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("/bot fps [1-20]"); }
            if (n < 1 || n > 20) throw new IllegalArgumentException("fps is frames per tick, between 1 and 20");
            mouseFramesPerTick = n;
        }
        sender.sendMessage(P + "mouse frames/tick: " + mouseFramesPerTick + " (" + (mouseFramesPerTick * 20) + " fps)");
    }

    private static void menuTest(CommandSender sender) {
        for (net.h2020.minestom.ai.brain.BaseBrain b : net.h2020.minestom.ai.BotAI.brains()) {
            if (b.context() == null || b.context().player == null) continue;
            net.h2020.minestom.ai.compat.entity.Player cp = b.context().player;
            try {
                MENU.open(cp.raw());
                sender.sendMessage("\u00a76[menu] \u00a7frendered for " + cp.getName());
            } catch (Throwable t) {
                sender.sendMessage("\u00a7c[menu] failed: " + t);
            }
            break;
        }
    }

    private static void plTest(CommandSender sender) {
        int n = 0;
        for (net.h2020.minestom.ai.brain.BaseBrain b : net.h2020.minestom.ai.BotAI.brains()) {
            if (b.context() == null || b.context().player == null) continue;
            net.h2020.minestom.ai.compat.entity.Player me = b.context().player;
            net.h2020.minestom.ai.compat.Location at = net.h2020.minestom.ai.perception.PlayerStats.lastPlace(me);
            if (at == null) continue;
            net.minestom.server.entity.Player raw = me.raw();
            if (raw.getInstance() == null) continue;
            net.h2020.minestom.ai.compat.entity.Player foe = null;
            double bd = 10;
            for (net.minestom.server.entity.Player o : raw.getInstance().getPlayers()) {
                if (o == raw || o.isDead()) continue;
                double d = o.getPosition().distance(raw.getPosition());
                if (d < bd) { bd = d; foe = Player.of(o); }
            }
            if (foe == null) continue;
            net.h2020.minestom.ai.ml.HumanPlacements.observe(me, foe, at);
            n++;
        }
        sender.sendMessage("\u00a76[pl] \u00a7fwatched " + n + " placements");
    }

    private static void shopTest(CommandSender sender, String name) {
        for (net.h2020.minestom.ai.brain.BaseBrain b : net.h2020.minestom.ai.BotAI.brains()) {
            if (b.context() == null || b.context().player == null) continue;
            net.h2020.minestom.ai.compat.entity.Player cp = b.context().player;
            if (name != null && !cp.getName().equalsIgnoreCase(name)) continue;
            if (cp.getWorld() == null) continue;      // not in a world yet, or gone from it already
            try {
                net.h2020.minestom.ai.ml.ShopWatch.observed(cp);
                sender.sendMessage("\u00a76[shop] \u00a7fwatched " + cp.getName());
            } catch (Throwable t) {
                sender.sendMessage("\u00a7c[shop] failed: " + cp.getName() + ": " + t);
            }
        }
    }

    private static void mlCheckpoint(CommandSender sender, String action, String name) {
        String a = action == null ? "list" : action.toLowerCase(Locale.ROOT);
        if (a.equals("save") || a.equals("capture")) {
            if (name == null) { sender.sendMessage("\u00a7cusage: /bot ml checkpoint save <name>"); return; }
            sender.sendMessage(net.h2020.minestom.ai.ml.Checkpoints.capture(name));
            return;
        }
        if (a.equals("load") || a.equals("restore")) {
            if (name == null) { sender.sendMessage("\u00a7cusage: /bot ml checkpoint load <name>"); return; }
            sender.sendMessage(net.h2020.minestom.ai.ml.Checkpoints.restore(name));
            return;
        }
        if (a.equals("delete") || a.equals("rm")) {
            if (name == null) { sender.sendMessage("\u00a7cusage: /bot ml checkpoint delete <name>"); return; }
            sender.sendMessage(net.h2020.minestom.ai.ml.Checkpoints.delete(name));
            return;
        }
        safe(sender, net.h2020.minestom.ai.ml.Checkpoints.list());
    }

    private static void help(CommandSender s) {
        s.sendMessage(P + "/lattice bot spawn [name|#count|random] [cheat] - spawn bot(s)");
        s.sendMessage(P + "/lattice bot join <name|all> <mode> - queue bot(s) into a game mode");
        s.sendMessage(P + "/lattice bot remove <name|all> - remove bots");
        s.sendMessage(P + "/lattice bot list - online bots and their brain");
        s.sendMessage(P + "/lattice bot settings - the Bot settings GUI");
        s.sendMessage(P + "/lattice bot skill <0-1|default> - average skill of new bots");
        s.sendMessage(P + "/lattice bot look|preview <name> - profile and live state preview");
        s.sendMessage(P + "/lattice bot self - your own game/inventory preview");
        s.sendMessage(P + "/lattice bot why [name] - Bed Wars decision trail");
        s.sendMessage(P + "/lattice bot counters [reset] - combat counter dump");
        s.sendMessage(P + "/lattice bot ml [reset|bots on|off|classical on|off] - model reports");
        s.sendMessage(P + "/lattice bot diag [on|off] - diagonal stance");
        s.sendMessage(P + "/lattice bot resist [on|off] [amp] - demo resistance");
        s.sendMessage(P + "/lattice bot cheat <name|all> <profile> - set cheat profile");
        s.sendMessage(P + "/lattice bot tp <name|all> [player] | goto <name> | say <name> <msg>");
        s.sendMessage(P + "/lattice bot walk <name> <forward> <strafe> [sprint] | stop | jump | sneak");
        s.sendMessage(P + "/lattice bot aim|attack <name> <player> | aimpos <name> <x> <y> <z>");
        s.sendMessage(P + "/lattice bot left|right <name> [mode] | slot <name> <0-8> | click | open | close");
        s.sendMessage(P + "/lattice bot navstats | swstats | deaths | bridgetech <technique|auto>");
        s.sendMessage(P + "/lattice bot pvp | zest | neo | navtrace | navfix | navdebug | fps | menutest | pltest | shoptest");
        s.sendMessage(P + "/lattice bot ml checkpoint save|load|delete <name> | ml probe <player> | ml placeoutcome");
    }
}
