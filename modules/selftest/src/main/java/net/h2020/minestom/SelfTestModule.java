package net.h2020.minestom;

/** Selftest module: hooks the headless SelfTest into the server boot. */
public final class SelfTestModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) { }

    @Override
    public void selfTest(MapCatalog catalog) {
        if (BridgeTrace.run() || BotFillTest.run(catalog) || BotGameTrace.run(catalog) || ReplayWatchTest.run(catalog)
                || MapImportTest.audit(catalog) || MapCheck.run(catalog)
                || ProjectileTest.run(catalog)
                || EatTest.run(catalog)
                || LoadTest.run(catalog)) {
            System.exit(0);
        }
        MenuStyleTest.run();
        MapImportTest.run(catalog);
        SelfTest.run(catalog);
    }

    /** Fills a game on the server's own tick, as the queue does: two threads showing players to each other can lock up. */
    static java.util.List<Bot> fill(LatticeGame game, int count) {
        java.util.concurrent.CompletableFuture<java.util.List<Bot>> out = new java.util.concurrent.CompletableFuture<>();
        net.minestom.server.MinecraftServer.getSchedulerManager().scheduleNextTick(() -> {
            try { out.complete(BotQueueFiller.fillNow(game, count)); } catch (Throwable t) { out.completeExceptionally(t); }
        });
        return out.join();
    }
}
