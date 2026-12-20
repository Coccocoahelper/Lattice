package net.h2020.minestom;

import net.h2020.minestom.LatticeContext;
import net.minestom.server.command.builder.arguments.ArgumentType;

/**
 * Shared API module hooks installed through {@link LatticeModule}: the profile stats listener and the core-wide
 * {@code /h2020} admin command. It lives in the api module because the admin surface talks to both core and the
 * shared API services.
 */
public final class CoreApiModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        StatsListener.install();
        AdminCommand.install(ctx);
        // /lattice reload - re-read config.yml, network.yml, messages.yml, sidebar.yml and menus.yml
        ctx.command().addSyntax((sender, context) -> {
            if (!ManagementCommands.isOperator(sender)) {
                sender.sendMessage("\u00a7cYou do not have permission to use this command.");
                return;
            }
            AdminCommand.reloadConfig(sender);
        }, ArgumentType.Literal("reload"));
    }
}
