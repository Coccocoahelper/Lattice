package net.h2020.replay;

import net.h2020.api.H2020;
import net.h2020.api.core.AdminHooks;
import net.h2020.api.core.Messages;
import net.h2020.api.core.Sidebars;
import net.h2020.api.game.Families;
import net.h2020.api.game.GameModes;
import net.h2020.api.game.GameRules;
import net.h2020.api.practice.PracticeArenas;
import net.h2020.minestom.LatticeConfig;
import net.h2020.minestom.LatticeContext;
import net.h2020.minestom.LatticeModule;
import net.h2020.minestom.MapCatalog;
import net.h2020.minestom.PracticeGame;
import net.h2020.minestom.ai.api.core.TrainSignals;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.timer.TaskSchedule;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Replay and training module hook: installs the recorder, viewer, self-play arena, trainers and the replay/train
 * commands, and registers the shared API services (ReplayService, ScoreboardService, practice arena factory).
 */
public final class ReplayModule implements LatticeModule {

    private static LatticeContext context;
    private static File dataDir;

    @Override
    public void install(LatticeContext ctx) {
        context = ctx;
        dataDir = new File(System.getProperty("lattice.replayDir", "run/plugins/lattice-replay"));
        if (!dataDir.isDirectory()) dataDir.mkdirs();
        H2020.init(dataDir);
        File configDir = LatticeConfig.dataDir().toFile();
        File messagesFile = new File(configDir, "messages.yml");
        Messages.load(messagesFile, null);
        Sidebars.init(configDir);
        Families.load(configDir);
        GameRules.load(configDir);
        GameModes.loadMenus(configDir);
        LatticeConfig.onReload(() -> {
            File dir = LatticeConfig.dataDir().toFile();
            Messages.reload(new File(dir, "messages.yml"));
            Sidebars.init(dir);
            Families.load(dir);
            GameRules.load(dir);
            GameModes.loadMenus(dir);
        });

        PracticeArenas.install(modeId -> {
            net.h2020.minestom.GameModes.Mode mode = net.h2020.minestom.GameModes.byId(modeId);
            return mode == null ? null : new PracticeGame(mode).instance();
        });

        ctx.events().addListener(net.minestom.server.event.inventory.InventoryPreClickEvent.class,
                net.h2020.api.gui.MenuListener::onClick);

        Replay.install(dataDir);
        Ledger.install(dataDir);
        League.install(dataDir);
        Recorder.install(ctx, dataDir);
        ctx.games().onClosed((world, game) -> ReplayGames.forget(game));
        ReplayViewer.install(ctx);
        Arena.install(ctx);
        Trainer.install(ctx);
        Hindsight.install();

        // the bot runtime reports kills/deaths through its own API copy; bridge both to the arena listener
        net.h2020.api.core.TrainSignals.onDeath = Arena::noteDeath;
        net.h2020.api.core.TrainSignals.onKill = Arena::noteKill;
        TrainSignals.onDeath = Arena::noteDeath;
        TrainSignals.onKill = Arena::noteKill;

        MinecraftServer.getSchedulerManager().buildTask(League::saveAll)
                .delay(TaskSchedule.tick(600)).repeat(TaskSchedule.tick(600)).schedule();

        AdminHooks.register("train", (sender, args) -> TrainCommand.run(sender, args));
        AdminHooks.register("replay", (sender, args) -> { ReplayViewer.command(sender, args); return true; });

        // /lattice replay ... - start, stop, list, verify, menu, chatdump, menudump, board
        ctx.command().addSyntax((sender, c) -> ReplayViewer.command(sender, new String[]{"replay"}),
                ArgumentType.Literal("replay"));
        ctx.command().addSyntax((sender, c) -> {
            String[] rest = c.get("args");
            String[] args = new String[rest.length + 1];
            args[0] = "replay";
            System.arraycopy(rest, 0, args, 1, rest.length);
            ReplayViewer.command(sender, args);
        }, ArgumentType.Literal("replay"), ArgumentType.StringArray("args"));

        // /lattice train ... - self-play arena, sprint and duel trainers, promote/discard/hindsight/human
        ctx.command().addSyntax((sender, c) -> TrainCommand.run(sender, new String[]{"train", "report"}),
                ArgumentType.Literal("train"));
        ctx.command().addSyntax((sender, c) -> {
            String[] rest = c.get("args");
            String[] args = new String[rest.length + 1];
            args[0] = "train";
            System.arraycopy(rest, 0, args, 1, rest.length);
            TrainCommand.run(sender, args);
        }, ArgumentType.Literal("train"), ArgumentType.StringArray("args"));

        MinecraftServer.getSchedulerManager().buildTask(Recorder::tick)
                .delay(TaskSchedule.tick(20)).repeat(TaskSchedule.tick(Recorder.HZ_TICKS)).schedule();

        System.out.println("[replay] module installed: data=" + dataDir.getPath());
    }

    @Override
    public void selfTest(MapCatalog catalog) { }

    public static File dataDir() { return dataDir; }
    public static LatticeContext context() { return context; }
}
