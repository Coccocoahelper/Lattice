package net.h2020.api;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Tiny service locator shared by every module. Modules register their services during install. */
public final class H2020 {
    private static final Map<Class<?>, Object> SERVICES = new ConcurrentHashMap<>();
    private static volatile File dataFolder = new File("run/plugins/lattice-replay");

    private H2020() {}

    public static void init(File folder) {
        if (folder != null) {
            dataFolder = folder;
            if (!folder.isDirectory()) folder.mkdirs();
        }
    }
    public static File dataFolder() { return dataFolder; }

    public static <T> void register(Class<T> type, T impl) { SERVICES.put(type, impl); }

    /** @throws IllegalStateException if no module registered the service */
    public static <T> T get(Class<T> type) {
        Object o = SERVICES.get(type);
        if (o == null) throw new IllegalStateException("Service not registered: " + type.getName());
        return type.cast(o);
    }

    public static <T> T find(Class<T> type) { return type.cast(SERVICES.get(type)); }
}
