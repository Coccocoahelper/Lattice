package net.h2020.api;

import java.io.File;

/**
 * A feature module. On the Minestom branch the server discovers modules through
 * {@link net.h2020.minestom.LatticeModule}; this remains the small API-side shape for shared services.
 */
public interface Module {
    String name();
    void enable(File dataFolder);
    void disable();
}
