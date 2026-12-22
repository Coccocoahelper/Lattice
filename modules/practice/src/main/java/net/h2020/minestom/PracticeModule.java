package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.event.entity.EntityAttackEvent;
import net.minestom.server.event.player.PlayerBlockBreakEvent;
import net.minestom.server.event.player.PlayerBlockPlaceEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/** Practice: launcher, drill event hooks and the game-sense answer command. */
public final class PracticeModule implements LatticeModule {

    private static final java.util.Map<java.util.UUID, EditSession> EDITS =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, EditSession>();

    private static final class EditSession {
        final String id;
        final InstanceContainer instance;
        final EditorGame game;
        EditSession(String id, InstanceContainer instance, EditorGame game) {
            this.id = id; this.instance = instance; this.game = game;
        }
    }

    private static final class EditorGame implements LatticeGame {
        private final String id;
        private final InstanceContainer instance;
        EditorGame(String id, InstanceContainer instance) { this.id = id; this.instance = instance; }
        @Override public String report() { return "PracticeEditor " + id + " players=" + instance.getPlayers().size(); }
        @Override public String family() { return "PRACTICE"; }
        @Override public String gameId() { return "editor_" + id; }
        @Override public String gameMap() { return "Bed Defence Editor"; }
        @Override public String gameState() { return "PLAYING"; }
        @Override public int gamePlayerCount() { return instance.getPlayers().size(); }
        @Override public InstanceContainer instance() { return instance; }
        @Override public void leave(java.util.UUID player) {
            Player p = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(player);
            if (p != null) Lobby.send(p);
        }
        @Override public void shutdown() {
            for (Player p : new java.util.ArrayList<Player>(instance.getPlayers())) Lobby.send(p);
        }
    }

    @Override
    public void install(LatticeContext ctx) {
        final Games games = ctx.games();

        GameStart.register("PRACTICE", new GameStart.Launcher() {
            @Override public String start(Games g, Player player, MapInfo map, boolean insane) {
                return "No practice map.";
            }

            @Override public String startMode(Games g, Player player, GameModes.Mode mode) {
                PracticeGame game = new PracticeGame(mode);
                g.add(game.instance(), game);
                game.start();
                game.join(player);
                return "Practice: " + mode.displayName()
                        + " - started. Use /lobby to leave.";
            }
            @Override public Object createGame(Games g, MapInfo map, GameModes.Mode mode) {
                PracticeGame game = new PracticeGame(mode);
                g.add(game.instance(), game);
                game.start();
                return game;
            }
        });

        // a disconnecting player leaves their practice session
        ctx.events().addListener(net.minestom.server.event.player.PlayerDisconnectEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (g instanceof PracticeGame pg) pg.leave(event.getPlayer().getUuid());
        });

        // fireball-deflect drill: hitting one of the lane's fireballs sends it back and scores the deflect
        ctx.events().addListener(EntityAttackEvent.class, event -> {
            if (!(event.getEntity() instanceof Player attacker)) return;
            if (games.gameAt(attacker.getInstance()) instanceof PracticeGame pg && pg.fireballDrill() != null
                    && pg.fireballDrill().deflect(attacker, event.getTarget())) {
                attacker.sendMessage(Component.text("Deflected! " + pg.fireballDrill().hud(attacker.getUuid())));
            }
        });

        ctx.events().addListener(PlayerUseItemEvent.class, event -> {
            if (event.getItemStack().material() != Material.FIRE_CHARGE) return;
            Player p = event.getPlayer();
            Object g = games.gameAt(p.getInstance());
            if (!(g instanceof PracticeGame pg)) return;
            FireballGadget.launch(p);
            if (pg.fireballJump() != null)
                pg.fireballJump().onThrow(p.getUuid(), pg.ticks());
            int slot = p.getHeldSlot();
            ItemStack st = p.getInventory().getItemStack(slot);
            p.getInventory().setItemStack(slot, st.amount() > 1
                    ? st.withAmount(st.amount() - 1) : ItemStack.AIR);
        });

        // block placing in a drill: bridging, block clutch, bed defence and block in each score their own
        ctx.events().addListener(PlayerBlockPlaceEvent.class, event -> {
            Object g = games.gameAt(event.getInstance());
            if (!(g instanceof PracticeGame prg)) return;
            // a block placed in a bridging drill counts toward that player's crossing
            if (prg.bridging() != null)
                prg.bridging().blocksPlaced(event.getPlayer().getUuid());
            // a block placed after a block-clutch knock is what turns the fall into a save
            if (prg.blockClutch() != null)
                prg.blockClutch().placed(event.getPlayer().getUuid());
            // bed defence: placing the last correct block finishes the level and moves the model on
            if (prg.bedDefence() != null) {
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
            if (prg.blockIn() != null) {
                net.minestom.server.coordinate.BlockVec pv = event.getBlockPosition();
                long ms = prg.blockIn().onPlace(event.getPlayer().getUuid(), pv.blockX(), pv.blockY(), pv.blockZ(),
                        prg.ticks());
                if (ms >= 0) event.getPlayer().sendMessage(Component.text(
                        "Sealed in " + ms + " ms! " + prg.blockIn().hud(event.getPlayer().getUuid())));
            }
        });

        // a block broken out of the block-in drill's defence opens the hole and starts the clock
        ctx.events().addListener(PlayerBlockBreakEvent.class, event -> {
            Object g = games.gameAt(event.getPlayer().getInstance());
            if (g instanceof PracticeGame prg && prg.blockIn() != null) {
                net.minestom.server.coordinate.BlockVec pv = event.getBlockPosition();
                prg.blockIn().onBreak(event.getPlayer().getUuid(), pv.blockX(), pv.blockY(), pv.blockZ(),
                        prg.ticks());
            }
        });

        // /lattice answer <1-3> - answer the game-sense question you were served
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            int n = context.get("n");
            Object g = games.gameAt(player.getInstance());
            if (g instanceof PracticeGame pg && pg.gameSense() != null) {
                if (!pg.gameSense().answer(player, n, pg.ticks())) sender.sendMessage("No question pending.");
            } else {
                sender.sendMessage("Game sense is not running here.");
            }
        }, ArgumentType.Literal("answer"), ArgumentType.Integer("n"));

        // /practice (/prac, /drill) - main's PracticeModule command surface
        MinecraftServer.getCommandManager().register(practiceCommand(ctx));
    }

    private static Command practiceCommand(final LatticeContext ctx) {
        Command cmd = new Command("practice", "prac", "drill");
        cmd.setDefaultExecutor((sender, context) -> practice(ctx, sender, rawArgs(context.getInput())));
        return cmd;
    }

    private static String[] rawArgs(String input) {
        String raw = input == null ? "" : input.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        if (raw.isEmpty()) return new String[0];
        String[] all = raw.split("\\s+");
        if (all.length > 0 && (all[0].equalsIgnoreCase("practice") || all[0].equalsIgnoreCase("prac")
                || all[0].equalsIgnoreCase("drill")))
            return java.util.Arrays.copyOfRange(all, 1, all.length);
        return all;
    }

    private static void practice(LatticeContext ctx, CommandSender sender, String[] args) {
        Player p = sender instanceof Player pl ? pl : null;
        if (p == null) {
            String verb = args.length > 0 ? args[0].toLowerCase(java.util.Locale.ROOT) : "";
            if (verb.equals("stop") || verb.equals("end")) { stopAll(ctx, sender); return; }
            if (verb.equals("debug") || verb.equals("stats")) { debug(ctx, sender); return; }
            if (args.length < 1) {
                sender.sendMessage("\u00a7cUsage: /practice <drill> [bots <n>] [technique] | stop | debug | stats");
                return;
            }
            GameModes.Mode m = modeFor(args[0]);
            if (m == null) { sender.sendMessage("\u00a7cUnknown drill " + args[0]); return; }
            PracticeGame g = start(ctx, m, null);
            if (g == null) { sender.sendMessage("\u00a7cCould not start drill."); return; }
            int bots = botsArg(args);
            if (bots > 0) sender.sendMessage("\u00a7ePractice bots are batch-2 scope on Minestom (started without bots).");
            sender.sendMessage("\u00a7aStarted " + m.displayName() + " (" + g.gameId() + ")");
            return;
        }
        if (args.length == 0) { p.openInventory(ModeMenu.build("PRACTICE")); return; }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        if (sub.equals("leave") || sub.equals("quit") || sub.equals("lobby")) {
            PracticeGame g = active(ctx, p);
            if (g == null) { p.sendMessage(Component.text("\u00a7cYou are not in a practice session.")); return; }
            g.leave(p.getUuid());
            Lobby.send(p);
            return;
        }
        if ((sub.equals("beddefence") || sub.equals("defence") || sub.equals("defense"))
                && args.length > 1 && isEditorVerb(args[1])) {
            bedDefenceCommand(ctx, p, args);
            return;
        }
        if (sub.equals("stop") || sub.equals("end")) { stopAll(ctx, sender); return; }
        if (sub.equals("stats")) {
            PracticeGame g = active(ctx, p);
            if (g == null) { p.sendMessage(Component.text("\u00a7cYou are not in a practice session.")); return; }
            p.sendMessage("\u00a7b" + g.mode().displayName());
            p.sendMessage("\u00a77" + g.report());
            String hud = g.hud(p.getUuid());
            if (hud != null) p.sendMessage("\u00a77" + hud);
            return;
        }
        if (sub.equals("debug")) { debug(ctx, sender); return; }
        if (sub.equals("answer")) {
            PracticeGame g = active(ctx, p);
            if (g == null) { p.sendMessage(Component.text("\u00a7cYou are not in a practice session.")); return; }
            if (g.gameSense() == null) { p.sendMessage(Component.text("\u00a7cThis is not the game sense drill.")); return; }
            int n;
            try { n = Integer.parseInt(args.length > 1 ? args[1] : ""); }
            catch (NumberFormatException e) { p.sendMessage(Component.text("\u00a7cUsage: /practice answer <1-3>")); return; }
            if (!g.gameSense().answer(p, n, g.ticks())) p.sendMessage(Component.text("\u00a7cNo question pending."));
            return;
        }
        GameModes.Mode mode = modeFor(sub);
        if (mode == null) {
            p.sendMessage(Component.text("\u00a7cUnknown drill " + args[0] + " - try fireball, fireballjump, bow, gamesense, bridge, beddefence, blockin, blockclutch"));
            return;
        }
        PracticeGame existing = active(ctx, p);
        if (existing != null) existing.leave(p.getUuid());
        PracticeGame g = start(ctx, mode, p);
        if (g == null) { p.sendMessage(Component.text("\u00a7cCould not start drill.")); return; }
        int bots = botsArg(args);
        String tech = techniqueArg(args);
        p.sendMessage(Component.text("\u00a7aPractice: " + mode.displayName() + " - started. Use /lobby to leave."));
        if (bots > 0) {
            p.sendMessage(Component.text("\u00a7ePractice bots are batch-2 scope on Minestom (drill started without bots, technique="
                    + tech + ")."));
        }
    }

    private static boolean isEditorVerb(String a) {
        if (a == null) return false;
        return switch (a.toLowerCase(java.util.Locale.ROOT)) {
            case "edit", "save", "cancel", "list", "use", "delete" -> true;
            default -> false;
        };
    }

    private static int botsArg(String[] args) {
        for (int i = 1; i + 1 < args.length; i++)
            if (args[i].equalsIgnoreCase("bots")) {
                try { return Math.max(0, Math.min(8, Integer.parseInt(args[i + 1]))); }
                catch (NumberFormatException ignored) { return 0; }
            }
        return 0;
    }

    private static String techniqueArg(String[] args) {
        for (int i = 1; i < args.length; i++) {
            String a = args[i].toLowerCase(java.util.Locale.ROOT);
            if (a.equals("bots") || a.matches("\\d+")) continue;
            if (a.matches("auto|noob|shift|speed|ninja|ninja2|moonwalk|breezily")) return a;
        }
        return "auto";
    }

    private static GameModes.Mode modeFor(String raw) {
        if (raw == null) return null;
        String sub = raw.toLowerCase(java.util.Locale.ROOT);
        String id = switch (sub) {
            case "fireball", "fireballs", "deflect" -> "practice_fireball";
            case "bow", "aim", "archery" -> "practice_bow";
            case "gamesense", "sense", "scenarios" -> "practice_gamesense";
            case "bridge", "bridging" -> "practice_bridge";
            case "beddefence", "defence", "defense" -> "practice_beddefence";
            case "bridge-diagonal", "diagonal", "diag" -> "practice_bridge_diagonal";
            case "blockin", "block-in", "seal" -> "practice_blockin";
            case "fireballjump", "fireball-jump", "fbjump" -> "practice_fireballjump";
            case "blockclutch", "block-clutch", "clutch" -> "practice_blockclutch";
            default -> sub.startsWith("practice_") ? sub : "practice_" + sub;
        };
        return GameModes.byId(id);
    }

    private static PracticeGame active(LatticeContext ctx, Player p) {
        Object g = p == null || p.getInstance() == null ? null : ctx.games().gameAt(p.getInstance());
        return g instanceof PracticeGame pg ? pg : null;
    }

    private static PracticeGame start(LatticeContext ctx, GameModes.Mode mode, Player player) {
        PracticeGame game = new PracticeGame(mode);
        ctx.games().add(game.instance(), game);
        game.start();
        if (player != null) {
            Lobby.enterGame(player);
            game.join(player);
        }
        return game;
    }

    private static void stopAll(LatticeContext ctx, CommandSender to) {
        java.util.List<PracticeGame> all = new java.util.ArrayList<PracticeGame>();
        for (Object o : ctx.games().all()) if (o instanceof PracticeGame pg) all.add(pg);
        for (PracticeGame g : all) {
            try { g.shutdown(); } catch (Throwable ignored) { }
            ctx.games().remove(g);
        }
        to.sendMessage("\u00a7aStopped " + all.size() + " practice session(s).");
    }

    private static void debug(LatticeContext ctx, CommandSender to) {
        int n = 0;
        for (Object o : ctx.games().all()) {
            if (!(o instanceof PracticeGame g)) continue;
            n++;
            to.sendMessage("\u00a77" + g.id() + " state=" + g.state() + " players=" + g.players()
                    + " ticks=" + g.ticks() + " " + g.report());
        }
        if (n == 0) to.sendMessage("\u00a77No practice sessions running.");
        to.sendMessage("\u00a77Editor sessions: " + EDITS.size() + ", defence templates: "
                + BedDefenceTemplates.count());
    }

    private static void bedDefenceCommand(LatticeContext ctx, Player p, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "list";
        if (action.equals("list")) {
            p.sendMessage("\u00a7bDefence templates \u00a78(" + BedDefenceTemplates.count() + ")");
            int i = 1;
            for (String id : BedDefenceTemplates.ids()) {
                p.sendMessage("\u00a77  " + (i++) + ". \u00a7f" + id
                        + (id.equalsIgnoreCase(BedDefenceTemplates.activeId()) ? "\u00a7a  (active)" : ""));
            }
            p.sendMessage("\u00a78  file: " + BedDefenceTemplates.path());
            return;
        }
        if (action.equals("use")) {
            if (args.length < 3) { p.sendMessage("\u00a7c/practice beddefence use <id>"); return; }
            if (!BedDefenceTemplates.has(args[2])) { p.sendMessage("\u00a7cNo template " + args[2]); return; }
            BedDefenceTemplates.active(args[2]);
            BedDefenceTemplates.save();
            p.sendMessage("\u00a7aDefence \u00a7f" + args[2] + "\u00a7a is now the drill's");
            return;
        }
        if (action.equals("delete")) {
            if (args.length < 3) { p.sendMessage("\u00a7c/practice beddefence delete <id>"); return; }
            boolean had = BedDefenceTemplates.remove(args[2]);
            if (had) BedDefenceTemplates.save();
            p.sendMessage(had ? "\u00a7aRemoved " + args[2] : "\u00a7cNo template " + args[2]);
            return;
        }
        if (action.equals("cancel")) {
            EditSession e = EDITS.remove(p.getUuid());
            if (e == null) { p.sendMessage("\u00a77You are not editing a defence."); return; }
            ctx.games().remove(e.game);
            Lobby.send(p);
            p.sendMessage("\u00a77Editing cancelled.");
            return;
        }
        if (action.equals("save")) {
            EditSession e = EDITS.get(p.getUuid());
            if (e == null) { p.sendMessage("\u00a7cNothing to save - /practice beddefence edit <id> first."); return; }
            java.util.List<String> cells = scan(e.instance);
            if (cells.isEmpty()) {
                p.sendMessage("\u00a7cNothing built around the bed - place the defence first.");
                return;
            }
            BedDefenceTemplates.put(e.id, cells);
            BedDefenceTemplates.save();
            EDITS.remove(p.getUuid());
            ctx.games().remove(e.game);
            Lobby.send(p);
            p.sendMessage("\u00a7aSaved \u00a7f" + e.id + "\u00a7a with \u00a7f" + cells.size()
                    + "\u00a7a blocks - it is now a drill level.");
            return;
        }
        if (action.equals("edit")) {
            String id = args.length > 2 ? args[2].toLowerCase(java.util.Locale.ROOT)
                    : "custom-" + (BedDefenceTemplates.count() + 1);
            EditSession old = EDITS.remove(p.getUuid());
            if (old != null) ctx.games().remove(old.game);
            PracticeGame run = active(ctx, p);
            if (run != null) run.leave(p.getUuid());
            InstanceContainer inst = MinecraftServer.getInstanceManager().createInstanceContainer();
            buildEditorArena(inst);
            EditorGame eg = new EditorGame(id, inst);
            ctx.games().add(inst, eg);
            EDITS.put(p.getUuid(), new EditSession(id, inst, eg));
            Lobby.hideSidebar(p);
            p.setGameMode(GameMode.CREATIVE);
            p.getInventory().clear();
            p.getInventory().setItemStack(0, ItemStack.of(Material.RED_WOOL, 64));
            p.getInventory().setItemStack(1, ItemStack.of(Material.END_STONE, 64));
            p.getInventory().setItemStack(2, ItemStack.of(Material.OAK_PLANKS, 64));
            p.setInstance(inst, new Pos(0.5, 65, 6.5, 180f, 0f));
            p.sendMessage("\u00a7bEditing defence \u00a7f" + id);
            p.sendMessage("\u00a77Build it around the bed, then \u00a7f/practice beddefence save\u00a77. Anything on the floor blocks is ignored.");
            return;
        }
        p.sendMessage("\u00a7c/practice beddefence edit|save|cancel|list|use|delete");
    }

    private static void buildEditorArena(InstanceContainer inst) {
        for (int y = 63; y <= 64; y++)
            for (int x = -7; x <= 7; x++)
                for (int z = -7; z <= 7; z++)
                    inst.setBlock(x, y, z, Block.fromKey("minecraft:sandstone"));
        Block foot = Block.fromKey("minecraft:red_bed").withProperty("part", "foot").withProperty("facing", "east");
        Block head = Block.fromKey("minecraft:red_bed").withProperty("part", "head").withProperty("facing", "east");
        inst.setBlock(0, 65, 0, foot);
        inst.setBlock(1, 65, 0, head);
    }

    private static java.util.List<String> scan(InstanceContainer inst) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (int dx = -6; dx <= 7; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    Block b = inst.getBlock(dx, 65 + dy, dz);
                    if (b == null || b.air()) continue;
                    String name = b.name();
                    if (name.contains("_bed") || name.contains("sandstone")) continue;
                    out.add(dx + "," + dy + "," + dz + "," + BedDefenceTemplates.encodeMaterial(name));
                }
            }
        }
        return out;
    }

}
