package net.h2020.minestom.via;

import net.h2020.minestom.LatticeConfig;
import net.h2020.minestom.LatticeContext;
import net.h2020.minestom.LatticeModule;
import net.h2020.minestom.MapCatalog;

/**
 * Built-in 1.8 compatibility module: starts the protocol-47 endpoint (default 25566) forwarding to Minestom's
 * listener (default 25577) through our own 1.8 translation layer. Configured from config.yml's {@code via:}
 * section; feature flags are read at boot.
 */
public final class ViaModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) {
        ViaSettings settings = ViaSettings.load();
        ViaRuntime.start(settings, LatticeConfig.dataDir());
        LatticeConfig.onReload(() -> {
            ViaSettings next = ViaSettings.load();
            ViaSettings current = ViaRuntime.activeSettings();
            if (current == null) return;
            if (next.enabled != current.enabled || !next.bind.equals(current.bind)
                    || !next.backend.equals(current.backend)) {
                System.out.println("[lattice] via: config changed; restart the server to apply via bind/backend/enabled changes");
            }
        });
    }

    @Override
    public void selfTest(MapCatalog catalog) {
        String selftest = System.getProperty("lattice.selftest");
        if (selftest == null || selftest.isBlank()) return;
        ViaSettings active = ViaRuntime.activeSettings();
        System.out.println("[selftest] via: loaded=" + ViaRuntime.isRunning()
                + " bind=" + (active == null ? "?" : active.bind)
                + " backend=" + (active == null ? "?" : active.backend)
                + " error=" + (ViaRuntime.lastError() == null || ViaRuntime.lastError().isBlank()
                        ? "none" : ViaRuntime.lastError()));
        if (!ViaRuntime.isRunning() || active == null) return;
        ViaClientProbe.run(active);
        ViaClientProbe.runAuthSelfTest(active);
    }
}
