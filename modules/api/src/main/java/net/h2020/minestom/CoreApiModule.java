package net.h2020.minestom;

import net.h2020.api.H2020;
import net.h2020.api.core.AdminHooks;
import net.h2020.api.core.DemoFlags;
import net.h2020.api.game.BedwarsTools;
import net.h2020.minestom.LatticeContext;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.entity.Player;

/**
 * Shared API module hooks installed through {@link LatticeModule}: the profile stats listener and the core-wide
 * {@code /h2020} admin command. It lives in the api module because the admin surface talks to both core and the
 * shared API services.
 */
public final class CoreApiModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        StatsListener.install();
        ctx.games().onClosed((world, game) -> {
            net.h2020.api.game.PlacedRegistry.unregister(world);
            net.h2020.api.game.GeneratorRegistry.clear(world);
        });
        net.h2020.api.core.PlayAgainFlow.install(ctx.catalog(), ctx.games());
        AdminCommand.install(ctx);
        ctx.command().setFallback(AdminCommand::dispatch);
        // /lattice reload - re-read config.yml, network.yml, messages.yml, sidebar.yml and menus.yml
        ctx.command().addSyntax((sender, context) -> {
            if (!ManagementCommands.isOperator(sender)) {
                sender.sendMessage("\u00a7cYou do not have permission to use this command.");
                return;
            }
            AdminCommand.reloadConfig(sender);
        }, ArgumentType.Literal("reload"));

        // /lattice gens and /lattice teamchest - Bed Wars admin tools (same output as /h2020)
        ctx.command().addSyntax((sender, context) -> {
            if (requireOp(sender)) gens(sender);
        }, ArgumentType.Literal("gens"));
        ctx.command().addSyntax((sender, context) -> {
            if (requireOp(sender)) teamChest(sender);
        }, ArgumentType.Literal("teamchest"));

        // /lattice fill <type> [count] - bots into a waiting game (owned by the bots module)
        ctx.command().addSyntax((sender, context) -> {
            if (!requireOp(sender)) return;
            AdminHooks.Hook h = AdminHooks.get("h2020.fill");
            if (h == null) { sender.sendMessage("\u00a7cBots module not loaded."); return; }
            String[] rest = context.get("args");
            String[] args = new String[rest.length + 1];
            args[0] = "fill";
            System.arraycopy(rest, 0, args, 1, rest.length);
            h.run(sender, args);
        }, ArgumentType.Literal("fill"), ArgumentType.StringArray("args"));
        ctx.command().addSyntax((sender, context) -> {
            if (!requireOp(sender)) return;
            sender.sendMessage("\u00a7c/h2020 fill <type> [count]");
        }, ArgumentType.Literal("fill"));

        // /lattice arena [join|bot <name>|fill [n]|status|probe <name>|die <name>|reset]
        ctx.command().addSyntax((sender, context) -> {
            if (requireOp(sender)) PvpArena.command(sender, context.get("args"));
        }, ArgumentType.Literal("arena"), ArgumentType.StringArray("args"));
        ctx.command().addSyntax((sender, context) -> {
            if (requireOp(sender)) PvpArena.command(sender, new String[0]);
        }, ArgumentType.Literal("arena"));

        // /lattice spar [off] - demo mode: no retreats, topped up, resistance
        ctx.command().addSyntax((sender, context) -> {
            if (requireOp(sender)) spar(sender, context.get("args"));
        }, ArgumentType.Literal("spar"), ArgumentType.StringArray("args"));
        ctx.command().addSyntax((sender, context) -> {
            if (requireOp(sender)) spar(sender, new String[0]);
        }, ArgumentType.Literal("spar"));
    }

    private static boolean requireOp(CommandSender sender) {
        if (ManagementCommands.isOperator(sender)) return true;
        sender.sendMessage("\u00a7cYou do not have permission to use this command.");
        return false;
    }

    private static void gens(CommandSender sender) {
        BedwarsTools bt = H2020.find(BedwarsTools.class);
        if (bt == null) { sender.sendMessage("\u00a7cThe Bed Wars module is not loaded."); return; }
        bt.generators(sender, sender instanceof Player p ? p : null);
    }

    private static void teamChest(CommandSender sender) {
        BedwarsTools bt = H2020.find(BedwarsTools.class);
        if (bt == null) { sender.sendMessage("\u00a7cThe Bed Wars module is not loaded."); return; }
        bt.teamChest(sender, sender instanceof Player p ? p : null);
    }

    static void spar(CommandSender sender, String[] rest) {
        boolean on = rest.length == 0 || !rest[0].equalsIgnoreCase("off");
        DemoFlags.sparMode = on;
        DemoFlags.resistanceOn = on;
        if (on) DemoFlags.resistanceAmp = Math.max(2, DemoFlags.resistanceAmp);
        AdminHooks.Hook hook = AdminHooks.get("spar");
        if (hook != null) {
            hook.run(sender, new String[]{"spar", on ? "on" : "off"});
            return;
        }
        sender.sendMessage("\u00a7aspar " + (on ? "on (no retreats, resistance " + DemoFlags.resistanceAmp + ")" : "off"));
    }
}
