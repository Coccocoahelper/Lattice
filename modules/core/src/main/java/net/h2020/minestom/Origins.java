package net.h2020.minestom;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where connections made by the 1.8 layer really come from. That layer talks to the server from this machine, so
 * without this everybody behind it would look like a local player.
 */
public final class Origins {

    /** By the local port of the layer's own connection to the server. */
    private static final Map<Integer, SocketAddress> BEHIND = new ConcurrentHashMap<>();

    private Origins() { }

    public static void put(int port, SocketAddress real) { BEHIND.put(port, real); }

    public static void remove(int port) { BEHIND.remove(port); }

    /** The address of the client itself. */
    public static SocketAddress of(SocketAddress seen) {
        if (!ManagementCommands.isLoopback(seen)) return seen;
        SocketAddress real = BEHIND.get(((InetSocketAddress) seen).getPort());
        return real == null ? seen : real;
    }
}
