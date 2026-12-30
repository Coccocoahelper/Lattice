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
                || LoadTest.run(catalog)
                || PlayTest.run(catalog)) {
            System.exit(0);
        }
        MenuStyleTest.run();
        MapImportTest.run(catalog);
        SelfTest.run(catalog);
    }

    /**
     * Keeps the server between two ticks until the returned action runs. What is measured tick by tick from the test's
     * own thread must not have a server tick fall in the middle, which happens on a busy machine.
     */
    static Runnable holdTicks() {
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1), go = new java.util.concurrent.CountDownLatch(1);
        net.minestom.server.MinecraftServer.getSchedulerManager().scheduleNextTick(() -> {
            held.countDown();
            try { go.await(60, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        try { held.await(10, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return go::countDown;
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
