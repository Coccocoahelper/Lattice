package net.h2020.minestom.via;

import java.lang.instrument.Instrumentation;

/**
 * Agent bridge for the Via module. The fat jar declares this class as its
 * {@code Launcher-Agent-Class}, so {@code java -jar LatticeMinestom.jar} hands it the JVM instrumentation before
 * {@code main} runs. Under {@code :core:runServer} the module attaches this same class as a tiny runtime agent
 * (needs {@code -Djdk.attach.allowAttachSelf=true}) so ViaProxy's mixin transformers are installed before ViaVersion
 * classes load.
 */
public final class ViaAgent {

    private static volatile Instrumentation instrumentation;

    private ViaAgent() { }

    public static void premain(String args, Instrumentation inst) {
        instrumentation = inst;
    }

    public static void agentmain(String args, Instrumentation inst) {
        instrumentation = inst;
    }

    public static Instrumentation instrumentation() {
        return instrumentation;
    }
}
