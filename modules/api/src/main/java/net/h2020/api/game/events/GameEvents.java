package net.h2020.api.game.events;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The Minestom stand-in for Bukkit's plugin manager event dispatch for the shared game events.
 *
 * <p>The port has no plugin manager, so modules subscribe here and games fire through {@link #fire(Object)}.
 * Listeners are isolated: a throwing listener never prevents the rest from running.
 */
public final class GameEvents {

    private static final Map<Class<?>, List<Consumer<Object>>> LISTENERS =
            new ConcurrentHashMap<Class<?>, List<Consumer<Object>>>();

    private GameEvents() { }

    @SuppressWarnings("unchecked")
    public static <E> void register(Class<E> type, Consumer<E> listener) {
        if (type == null || listener == null) return;
        List<Consumer<Object>> list = LISTENERS.computeIfAbsent(type,
                k -> new CopyOnWriteArrayList<Consumer<Object>>());
        list.add((Consumer<Object>) listener);
    }

    public static void unregister(Class<?> type, Consumer<?> listener) {
        List<Consumer<Object>> list = LISTENERS.get(type);
        if (list != null) list.remove(listener);
    }

    @SuppressWarnings("unchecked")
    public static <E> void fire(E event) {
        if (event == null) return;
        List<Consumer<Object>> list = LISTENERS.get(event.getClass());
        if (list == null) return;
        for (Consumer<Object> listener : list) {
            try { listener.accept(event); }
            catch (Throwable ignored) { }
        }
    }

    public static int listenerCount(Class<?> type) {
        List<Consumer<Object>> list = LISTENERS.get(type);
        return list == null ? 0 : list.size();
    }
}
