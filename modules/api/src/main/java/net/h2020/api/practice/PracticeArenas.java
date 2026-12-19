package net.h2020.api.practice;

import net.minestom.server.instance.Instance;

/** Lets anything outside the practice module ask for a drill's arena again. */
public final class PracticeArenas {

    public interface Factory { Instance create(String modeId); }

    private static Factory factory;

    private PracticeArenas() { }

    public static void install(Factory f) { factory = f; }

    public static boolean available() { return factory != null; }

    public static Instance spawn(String modeId) {
        return factory == null || modeId == null ? null : factory.create(modeId);
    }
}
