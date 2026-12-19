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

        // /lattice bot spawn [count] - spawn randomly named bot(s) where you stand
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            Bot b = BotRegistry.spawn(player.getInstance(), player.getPosition());
            sender.sendMessage("Spawned bot " + b.name() + " (" + BotRegistry.count() + " on the roster)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"));
        ctx.command().addSyntax((sender, context) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this in game."); return; }
            int n = Math.max(1, Math.min(20, context.get("count")));
            for (int i = 0; i < n; i++) BotRegistry.spawn(player.getInstance(), player.getPosition());
            sender.sendMessage("Spawned " + n + " bot(s) (" + BotRegistry.count() + " on the roster)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("spawn"), ArgumentType.Integer("count"));

        // /lattice bot remove <name> - remove one bot by name
        ctx.command().addSyntax((sender, context) -> {
            String name = context.get("name");
            Bot target = null;
            for (Bot b : BotRegistry.all()) if (b.name().equalsIgnoreCase(name)) { target = b; break; }
            if (target == null) { sender.sendMessage("No bot named " + name + "."); return; }
            BotRegistry.remove(target);
            sender.sendMessage("Removed bot " + target.name() + " (" + BotRegistry.count() + " left)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("remove"), ArgumentType.Word("name"));

        // /lattice bot list - names on the roster
        ctx.command().addSyntax((sender, context) -> {
            if (BotRegistry.count() == 0) { sender.sendMessage("No bots on the roster."); return; }
            StringBuilder sb = new StringBuilder("Bots (" + BotRegistry.count() + "):");
            for (Bot b : BotRegistry.all()) sb.append(' ').append(b.name());
            sender.sendMessage(sb.toString());
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("list"));

        // /lattice bot clear - remove every bot on the roster
        ctx.command().addSyntax((sender, context) -> {
            int n = BotRegistry.count();
            BotRegistry.clear();
            sender.sendMessage("Cleared " + n + " bot(s)");
        }, ArgumentType.Literal("bot"), ArgumentType.Literal("clear"));
    }
}
