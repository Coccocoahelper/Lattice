package net.h2020.minestom;

import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;
import net.minestom.server.timer.TaskSchedule;

/** Bots: installs the ported AI stack, its tick task and the /lattice bot commands. */
public final class BotsModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        BotRegistry.installService();
        net.h2020.minestom.ai.BotAI.install(new net.h2020.minestom.ai.compat.plugin.java.JavaPlugin());
        net.h2020.minestom.ai.BotEvents.install(ctx.events());
        MinecraftServer.getSchedulerManager().buildTask(() -> {
            net.h2020.minestom.ai.compat.scheduler.BukkitScheduler.tick();
            BotRegistry.tickAll();
        }).repeat(TaskSchedule.tick(1)).schedule();
        AiGames.install(ctx.games());

        // /lattice bot spawn - spawn a randomly named bot where you stand
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Bot b = BotRegistry.spawn(player.getInstance(), player.getPosition());
            sender.sendMessage("Spawned bot " + b.name() + " (" + BotRegistry.count() + " on the roster)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"));

        // /lattice bot clear - remove every bot on the roster
        ctx.command().addSyntax((sender, context) -> {
            int n = BotRegistry.count();
            BotRegistry.clear();
            sender.sendMessage("Cleared " + n + " bot(s)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("clear"));
    }
}
