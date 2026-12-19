package net.h2020.minestom.ai.api;

import java.util.HashMap;
import java.util.Map;

/** Tiny service locator mirroring the Bukkit core's H2020.find. */
public final class H2020 {
    private static final Map<Class<?>, Object> SERVICES = new HashMap<>();
    private H2020() {}
    public static <T> void register(Class<T> type, T impl) { SERVICES.put(type, impl); }
    @SuppressWarnings("unchecked")
    public static <T> T find(Class<T> type) { return (T) SERVICES.get(type); }
}
