package net.h2020.minestom;

/** Selftest module: hooks the headless SelfTest into the server boot. */
public final class SelfTestModule implements LatticeModule {

    @Override
    public void install(LatticeContext ctx) { }

    @Override
    public void selfTest(MapCatalog catalog) {
        SelfTest.run(catalog);
    }
}
