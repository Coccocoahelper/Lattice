package net.h2020.minestom;

/**
 * A feature module the core server discovers with {@link java.util.ServiceLoader} at boot.
 *
 * <p>Game modules implement this to register their launcher, event listeners and commands. The core itself
 * compiles against nothing but Minestom; each module's META-INF/services file names its implementation.
 */
public interface LatticeModule {

    /** Called once during boot, before the listener accepts connections. */
    void install(LatticeContext ctx);

    /** Optional headless check, run after the server starts when -Dlattice.selftest is set. */
    default void selfTest(MapCatalog catalog) { }
}
