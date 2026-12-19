package net.h2020.minestom;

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
    }
}
